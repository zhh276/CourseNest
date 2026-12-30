package com.coursenest.ai;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.ai.entity.AiCitation;
import com.coursenest.ai.mapper.AiCitationMapper;
import com.coursenest.content.entity.RepositoryContent;
import com.coursenest.content.mapper.RepositoryContentMapper;
import com.coursenest.ai.entity.DocumentChunk;
import com.coursenest.ai.mapper.DocumentChunkMapper;
import com.coursenest.document.DocumentLocationFormatter;
import com.coursenest.user.entity.User;
import com.coursenest.user.mapper.UserMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 仓库内检索（成员B）。
 *
 * <p>硬性约束：只从当前 repositoryId 的未删除、解析成功的内容中取块，绝不跨仓库。
 * 当前用关键词命中打分（可离线运行、可测试）；第一阶段约定的 topK=5、阈值 0.35
 * 由常量保留，成员A 接入 Embedding 后只需替换 score 计算方式，无需改接口。</p>
 *
 * <p>检索质量为「精化」重点：过滤疑问虚词减少假覆盖、限制单一文件命块数量保证多来源、
 * 引用摘录围绕命中词并按句边界收尾，避免截断半句或答非所问。</p>
 */
@Component
public class RepositoryRetriever {

    /** 第一阶段 AiContract 冻结的检索参数。 */
    public static final int TOP_K = 5;
    public static final double COVERAGE_THRESHOLD = 0.35;
    /** 多文件可选时，同一来源文件最多进入 topK 的块数，保证「多来源展示」。 */
    public static final int MAX_HITS_PER_FILE = 2;

    /** 疑问词、虚词等不携带课程知识语义，不能作为命中依据。 */
    private static final Set<String> STOP_TERMS = Set.of(
            "什么", "怎么", "如何", "哪些", "哪个", "是否", "可以", "能否", "请问",
            "一下", "这个", "那个", "这些", "那些", "的是", "是什", "是怎", "为什",
            "什么地", "怎样", "多少", "哪里", "为什么", "吗", "呢", "啊", "吧",
            "关于", "对于", "有关", "列出", "列举", "说明", "介绍", "有哪", "以及",
            "what", "how", "why", "when", "where", "which", "who", "whom", "whose",
            "the", "is", "are", "am", "be", "of", "to", "for", "in", "on", "at", "by",
            "a", "an", "do", "does", "did", "can", "could", "would", "should", "will",
            "you", "your", "i", "my", "we", "our", "they", "their", "it", "its",
            "this", "that", "these", "those", "with", "about", "from", "please",
            "tell", "me", "explain", "list", "describe", "regarding"
    );

    /** 只出现在疑问/虚词中的汉字：由这些字两两拼出的二元词同样不携带课程语义。 */
    private static final Set<Character> STOP_CHARS = new java.util.HashSet<>(
            "什么怎么如何哪些哪个是否可以能否请问一下这那的为吗呢啊吧多少哪里怎样着了关于对于请列出举说明介绍"
                    .chars().mapToObj(c -> (char) c).collect(Collectors.toSet())
    );

    /** 纯功能字：与相邻实词拼出的二元词多为跨边界噪声（如「的三」「素有」），不进检索分母。 */
    private static final Set<Character> FUNCTION_CHARS = new java.util.HashSet<>(
            "的了着有过在和与及或被把将让给从对于为以"
                    .chars().mapToObj(c -> (char) c).collect(Collectors.toSet())
    );

    /** 课程语境下的等价术语：用户问法与资料措辞不同也能命中，如「三要素」↔「三元素」。 */
    private static final Map<String, List<String>> SYNONYMS = Map.of(
            "要素", List.of("元素"),
            "元素", List.of("要素"),
            "日程", List.of("进度"),
            "进度", List.of("日程")
    );

    /** 问题里用书名号/引号引用的文件名，只起指向作用，不参与正文语义打分。 */
    private static final Pattern QUOTED_FILE_REFERENCE =
            Pattern.compile("[「『《“\"][^」』》”\"]{1,200}[」』》”\"]");
    private static final Pattern CHINESE_RUN = Pattern.compile("[\\u4e00-\\u9fa5]{3,}");
    private static final Pattern SECTION_NUMBER = Pattern.compile("\\b\\d+\\.\\d+(?:\\.\\d+)?\\b");
    private static final double TOC_PENALTY = 0.55;

    private static final Pattern TOKEN_PATTERN =
            Pattern.compile("[a-zA-Z0-9]{2,}|[\\u4e00-\\u9fa5]+");
    private static final Pattern SENTENCE_END =
            Pattern.compile("[。！？；.!?;]");

    private final DocumentChunkMapper chunkMapper;
    private final RepositoryContentMapper contentMapper;
    private final UserMapper userMapper;
    private final AiCitationMapper citationMapper;

    public RepositoryRetriever(
            DocumentChunkMapper chunkMapper,
            RepositoryContentMapper contentMapper,
            UserMapper userMapper,
            AiCitationMapper citationMapper
    ) {
        this.chunkMapper = chunkMapper;
        this.contentMapper = contentMapper;
        this.userMapper = userMapper;
        this.citationMapper = citationMapper;
    }

    public record Hit(Long chunkId, Long contentId, String text, String position,
                      String fileName, String uploader, double score,
                      List<String> matchedTerms) {}

    /**
     * 在当前仓库内检索与问题相关的块。
     *
     * @param repositoryId 内部仓库 ID，不得用 courseCode 代替
     */
    public List<Hit> retrieve(
            Long repositoryId,
            String question,
            List<DocumentChunk> authorizedChunks
    ) {
        // 1) 先取当前仓库可检索的内容元数据（未删除 + 解析成功）。
        List<RepositoryContent> contents = contentMapper.selectList(
                Wrappers.<RepositoryContent>lambdaQuery()
                        .eq(RepositoryContent::getRepositoryId, repositoryId)
                        .isNull(RepositoryContent::getDeletedAt)
                        .eq(RepositoryContent::getParseStatus, "SUCCESS")
        );
        if (contents.isEmpty()) return List.of();

        Map<Long, RepositoryContent> contentById = contents.stream()
                .collect(Collectors.toMap(RepositoryContent::getId, Function.identity(), (a, b) -> a));
        Map<Long, User> users = loadUsers(contents.stream().map(RepositoryContent::getAuthorId).distinct().toList());

        List<Long> contentIds = new ArrayList<>(contentById.keySet());
        // 2) 只使用 A 侧授权服务返回的片段，再按当前仓库内容集合收敛一次。
        List<DocumentChunk> chunks = authorizedChunks.stream()
                .filter(chunk -> contentIds.contains(chunk.getContentId()))
                .toList();

        List<String> terms = tokenize(question);
        if (terms.isEmpty()) return List.of();
        List<String> phrases = keyPhrases(question);

        List<Hit> hits = new ArrayList<>();
        for (DocumentChunk chunk : chunks) {
            String text = chunk.getTextContent();
            List<String> matched = matchedTerms(text, terms);
            if (matched.isEmpty()) continue;
            double score = score(text, terms, matched, phrases);
            if (score <= 0) continue;
            List<String> excerptTerms = matchedTermsWithPhrases(text, terms, phrases);
            RepositoryContent content = contentById.get(chunk.getContentId());
            User author = users.get(content.getAuthorId());
            hits.add(new Hit(
                    chunk.getId(), chunk.getContentId(), text, chunk.getLocationLabel(),
                    content.getTitle(), author == null ? null : author.getUsername(), score, excerptTerms
            ));
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed());
        return diversify(hits);
    }

    /** 把命中块与回答消息关联写入 ai_citations，供前端展示出处。 */
    public void saveCitations(Long messageId, List<Hit> hits) {
        for (Hit hit : hits) {
            AiCitation citation = new AiCitation();
            citation.setMessageId(messageId);
            citation.setChunkId(hit.chunkId());
            citationMapper.insert(citation);
        }
    }

    /** 读取某条回答的引用，JOIN 出文件名、上传者、位置、摘录。 */
    public List<com.coursenest.ai.dto.CitationResponse> citationsOf(Long messageId) {
        List<AiCitation> citations = citationMapper.selectList(
                Wrappers.<AiCitation>lambdaQuery().eq(AiCitation::getMessageId, messageId)
        );
        if (citations.isEmpty()) return List.of();
        List<Long> chunkIds = citations.stream().map(AiCitation::getChunkId).toList();
        Map<Long, DocumentChunk> chunkMap = chunkMapper.selectByIds(chunkIds).stream()
                .collect(Collectors.toMap(DocumentChunk::getId, Function.identity(), (a, b) -> a));
        List<Long> contentIds = chunkMap.values().stream().map(DocumentChunk::getContentId).distinct().toList();
        Map<Long, RepositoryContent> contentMap = contentMapper.selectByIds(contentIds).stream()
                .collect(Collectors.toMap(RepositoryContent::getId, Function.identity(), (a, b) -> a));
        List<Long> authorIds = contentMap.values().stream().map(RepositoryContent::getAuthorId).distinct().toList();
        Map<Long, User> users = loadUsers(authorIds);

        List<com.coursenest.ai.dto.CitationResponse> responses = new ArrayList<>();
        for (AiCitation citation : citations) {
            DocumentChunk chunk = chunkMap.get(citation.getChunkId());
            if (chunk == null) continue;
            RepositoryContent content = contentMap.get(chunk.getContentId());
            if (content == null) continue;
            User author = users.get(content.getAuthorId());
            responses.add(new com.coursenest.ai.dto.CitationResponse(
                    chunk.getId(), content.getId(), content.getTitle(),
                    author == null ? null : author.getUsername(),
                    DocumentLocationFormatter.compact(chunk.getLocationLabel()),
                    excerpt(chunk.getTextContent(), 120, List.of())
            ));
        }
        return responses;
    }

    /**
     * 生成引用摘录：优先围绕命中词开窗口，并在句末标点收尾，避免硬截半个词或半句话。
     */
    public static String excerpt(String text, int maxChars, List<String> terms) {
        if (text == null || text.isBlank()) return "";
        String oneLine = text.replace('\n', ' ').replaceAll("\\s+", " ").trim();
        if (oneLine.length() <= maxChars) return oneLine;

        String lower = oneLine.toLowerCase(Locale.ROOT);
        int start = bestWindowStart(oneLine, lower, maxChars, terms);
        int end = Math.min(oneLine.length(), start + maxChars);
        if (end < oneLine.length()) {
            Matcher matcher = SENTENCE_END.matcher(oneLine);
            int cut = -1;
            while (matcher.find()) {
                int pos = matcher.end();
                if (pos > start + maxChars / 2 && pos <= end) cut = pos;
                else if (pos > end) break;
            }
            if (cut > 0) end = cut;
        }
        String body = oneLine.substring(start, end).trim();
        return (start > 0 ? "…" : "") + body + (end < oneLine.length() ? "…" : "");
    }

    private static int bestWindowStart(
            String text,
            String lowerText,
            int maxChars,
            List<String> terms
    ) {
        if (terms == null || terms.isEmpty()) {
            return 0;
        }
        int bestStart = 0;
        int bestScore = -1;
        for (String term : terms) {
            if (term == null || term.isBlank()) {
                continue;
            }
            String lowerTerm = term.toLowerCase(Locale.ROOT);
            int fromIndex = 0;
            while (fromIndex < lowerText.length()) {
                int hit = lowerText.indexOf(lowerTerm, fromIndex);
                if (hit < 0) {
                    break;
                }
                int candidate = Math.max(
                        0,
                        Math.min(hit - maxChars / 4, text.length() - maxChars)
                );
                int end = Math.min(text.length(), candidate + maxChars);
                String window = lowerText.substring(candidate, end);
                int score = 0;
                for (String candidateTerm : terms) {
                    if (candidateTerm != null
                            && !candidateTerm.isBlank()
                            && window.contains(candidateTerm.toLowerCase(Locale.ROOT))) {
                        // 长短语更能定位「答案句」，比零散二元词优先。
                        score += candidateTerm.length() >= 3 ? 3 : 1;
                    }
                }
                if (score > bestScore) {
                    bestScore = score;
                    bestStart = candidate;
                }
                fromIndex = hit + Math.max(1, lowerTerm.length());
            }
        }
        return bestStart;
    }

    /** 去掉问题中「文件名」这类指向性引用，只保留真正描述知识点的问句主体。 */
    static String questionSubject(String question) {
        if (question == null || question.isBlank()) return "";
        String stripped = QUOTED_FILE_REFERENCE.matcher(question).replaceAll(" ").trim();
        return stripped.isBlank() ? question.trim() : stripped;
    }

    /** 中英文混合分词并过滤疑问虚词；无实词时返回空列表，避免虚词制造假覆盖。 */
    public static List<String> tokenize(String question) {
        String subject = questionSubject(question);
        if (subject.isBlank()) return List.of();
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        Matcher matcher = TOKEN_PATTERN.matcher(subject.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String token = matcher.group();
            if (token.matches("[a-zA-Z0-9]{2,}")) {
                if (!STOP_TERMS.contains(token)) terms.add(token);
            } else {
                for (int i = 0; i + 2 <= token.length(); i++) {
                    String bigram = token.substring(i, i + 2);
                    if (isStopBigram(bigram)) continue;
                    addWithSynonyms(terms, bigram);
                }
                if (token.length() == 1 && !STOP_TERMS.contains(token)) {
                    addWithSynonyms(terms, token);
                }
            }
        }
        return new ArrayList<>(terms);
    }

    private static void addWithSynonyms(Set<String> target, String term) {
        target.add(term);
        for (String synonym : SYNONYMS.getOrDefault(term, List.of())) {
            target.add(synonym);
        }
    }

    /**
     * 提取问句主体中的 3~8 字核心短语（如「传统软件过程模型」→「软件过程」「过程模型」），
     * 并生成等价术语变体（如「三要素」→「三元素」），
     * 用于把完整正文答案排在只命中零散二元词的目录块之前。
     */
    static List<String> keyPhrases(String question) {
        String subject = questionSubject(question);
        if (subject.isBlank()) return List.of();
        LinkedHashSet<String> phrases = new LinkedHashSet<>();
        Matcher matcher = CHINESE_RUN.matcher(subject.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String run = matcher.group();
            int maxLen = Math.min(8, run.length());
            for (int len = 3; len <= maxLen; len++) {
                for (int i = 0; i + len <= run.length(); i++) {
                    String phrase = run.substring(i, i + len);
                    if (!isNoisePhrase(phrase)) addPhraseWithSynonyms(phrases, phrase);
                }
            }
        }
        return new ArrayList<>(phrases);
    }

    private static void addPhraseWithSynonyms(Set<String> target, String phrase) {
        if (!isNoisePhrase(phrase)) target.add(phrase);
        for (Map.Entry<String, List<String>> entry : SYNONYMS.entrySet()) {
            if (!phrase.contains(entry.getKey())) continue;
            for (String synonym : entry.getValue()) {
                String variant = phrase.replace(entry.getKey(), synonym);
                if (!isNoisePhrase(variant)) target.add(variant);
            }
        }
    }

    private static boolean isNoisePhrase(String phrase) {
        return STOP_CHARS.contains(phrase.charAt(0))
                || STOP_CHARS.contains(phrase.charAt(phrase.length() - 1));
    }

    private static boolean isStopBigram(String bigram) {
        if (STOP_TERMS.contains(bigram)) return true;
        if (STOP_CHARS.contains(bigram.charAt(0)) && STOP_CHARS.contains(bigram.charAt(1))) return true;
        return FUNCTION_CHARS.contains(bigram.charAt(0)) || FUNCTION_CHARS.contains(bigram.charAt(1));
    }

    /**
     * 识别目录/提纲块：含多个「1.2.3」式小节编号，但几乎没有完整句或定义冒号。
     * 这类块信息密度低，容易因重复章节标题霸占 topK 首位。
     */
    static boolean looksLikeTableOfContents(String text) {
        if (text == null || text.isBlank()) return false;
        Matcher matcher = SECTION_NUMBER.matcher(text);
        int sectionNumbers = 0;
        while (matcher.find()) sectionNumbers++;
        if (sectionNumbers < 4) return false;
        int sentenceMarks = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '。' || c == '：' || c == ':' || c == '！' || c == '？') sentenceMarks++;
        }
        return sentenceMarks < sectionNumbers / 2;
    }

    /** 摘录开窗用词：长核心短语在前，二元命中词在后。 */
    private static List<String> matchedTermsWithPhrases(
            String text,
            List<String> terms,
            List<String> phrases
    ) {
        if (text == null || text.isBlank()) return List.of();
        String lower = text.toLowerCase(Locale.ROOT);
        LinkedHashSet<String> combined = new LinkedHashSet<>();
        for (String phrase : phrases) {
            if (lower.contains(phrase.toLowerCase(Locale.ROOT))) combined.add(phrase);
        }
        combined.addAll(matchedTerms(text, terms));
        return new ArrayList<>(combined);
    }

    /**
     * 多来源收敛：按分数从高到低选取，但同一文件最多 MAX_HITS_PER_FILE 条；
     * 若因限额不足 TOP_K，再按分数补齐剩余候选（单文件仓库行为不变）。
     */
    private static List<Hit> diversify(List<Hit> sorted) {
        Map<Long, Integer> perContent = new HashMap<>();
        List<Hit> selected = new ArrayList<>();
        for (Hit hit : sorted) {
            int used = perContent.getOrDefault(hit.contentId(), 0);
            if (used < MAX_HITS_PER_FILE) {
                selected.add(hit);
                perContent.put(hit.contentId(), used + 1);
                if (selected.size() >= TOP_K) return selected;
            }
        }
        if (selected.size() >= TOP_K) return selected;
        Set<Long> chosen = new HashSet<>();
        for (Hit hit : selected) chosen.add(hit.chunkId());
        for (Hit hit : sorted) {
            if (chosen.add(hit.chunkId())) {
                selected.add(hit);
                if (selected.size() >= TOP_K) break;
            }
        }
        return selected;
    }

    private static List<String> matchedTerms(String text, List<String> terms) {
        if (text == null || text.isBlank()) return List.of();
        String lower = text.toLowerCase(Locale.ROOT);
        List<String> matched = new ArrayList<>();
        for (String term : terms) {
            if (lower.contains(term)) matched.add(term);
        }
        return matched;
    }

    /**
     * 关键词命中率 + 核心短语覆盖 + 目录块降权，结果保持 0..1 以共用 0.35 阈值。
     * 长问题只命中零星虚词时不给高分，目录/提纲块不再压过给出定义与列举的正文块。
     */
    static double score(String text, List<String> terms, List<String> matched, List<String> phrases) {
        if (text == null || text.isBlank() || matched.isEmpty()) return 0;
        String lower = text.toLowerCase(Locale.ROOT);
        double coverage = (double) matched.size() / terms.size();
        double density = Math.min(1.0, (double) matched.size() / Math.max(1, lower.length() / 40));
        double base = Math.min(1.0, coverage * 0.75 + density * 0.25);
        if (terms.size() >= 3 && matched.size() < 2) {
            base *= 0.4;
        }
        double result = base;
        if (phrases != null && !phrases.isEmpty()) {
            long phraseHits = phrases.stream()
                    .filter(phrase -> lower.contains(phrase.toLowerCase(Locale.ROOT)))
                    .count();
            // 用饱和命中数而非「命中/全部候选短语」：候选含大量不可能全命中的子串，
            // 直接相除会把本来覆盖达标的正文块误压到阈值以下。
            double phraseBoost = Math.min(1.0, phraseHits / 2.0);
            result = Math.min(1.0, base * 0.7 + phraseBoost * 0.3);
        }
        if (looksLikeTableOfContents(text)) {
            result *= TOC_PENALTY;
        }
        return result;
    }

    /** 按原始问题计算单块文本的相关性得分，便于检索质量回归验证。 */
    static double score(String text, String question) {
        List<String> terms = tokenize(question);
        return score(text, terms, matchedTerms(text, terms), keyPhrases(question));
    }

    private Map<Long, User> loadUsers(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return userMapper.selectByIds(ids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
    }
}
