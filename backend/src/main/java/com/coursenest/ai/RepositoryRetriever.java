package com.coursenest.ai;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.ai.entity.AiCitation;
import com.coursenest.ai.mapper.AiCitationMapper;
import com.coursenest.content.entity.RepositoryContent;
import com.coursenest.content.mapper.RepositoryContentMapper;
import com.coursenest.ai.entity.DocumentChunk;
import com.coursenest.ai.mapper.DocumentChunkMapper;
import com.coursenest.user.entity.User;
import com.coursenest.user.mapper.UserMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 仓库内检索（成员B）。
 *
 * <p>硬性约束：只从当前 repositoryId 的未删除、解析成功的内容中取块，绝不跨仓库。
 * 当前用关键词命中打分（可离线运行、可测试）；第一阶段约定的 topK=5、阈值 0.35
 * 由常量保留，成员A 接入 Embedding 后只需替换 score 计算方式，无需改接口。</p>
 */
@Component
public class RepositoryRetriever {

    /** 第一阶段 AiContract 冻结的检索参数。 */
    public static final int TOP_K = 5;
    public static final double COVERAGE_THRESHOLD = 0.35;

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

    public record Hit(Long chunkId, String text, String position, String fileName,
                      String uploader, double score) {}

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

        List<Hit> hits = new ArrayList<>();
        for (DocumentChunk chunk : chunks) {
            double score = score(chunk.getTextContent(), terms);
            if (score <= 0) continue;
            RepositoryContent content = contentById.get(chunk.getContentId());
            User author = users.get(content.getAuthorId());
            hits.add(new Hit(
                    chunk.getId(), chunk.getTextContent(), chunk.getLocationLabel(),
                    content.getTitle(), author == null ? null : author.getUsername(), score
            ));
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed());
        if (hits.size() > TOP_K) return hits.subList(0, TOP_K);
        return hits;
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
                    chunk.getId(), content.getTitle(),
                    author == null ? null : author.getUsername(),
                    chunk.getLocationLabel(), abbreviate(chunk.getTextContent(), 120)
            ));
        }
        return responses;
    }

    private Map<Long, User> loadUsers(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return userMapper.selectByIds(ids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
    }

    /**
     * 关键词命中率打分：命中词数 / 问题词数，再叠加长度归一。
     * 保留 0..1 区间，便于与 Embedding 余弦相似度共用 0.35 阈值。
     */
    private double score(String text, List<String> terms) {
        if (text == null || text.isBlank()) return 0;
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        int matched = 0;
        for (String term : terms) {
            if (lower.contains(term)) matched++;
        }
        if (matched == 0) return 0;
        double coverage = (double) matched / terms.size();
        double density = Math.min(1.0, (double) matched / Math.max(1, lower.length() / 40));
        return Math.min(1.0, coverage * 0.75 + density * 0.25);
    }

    /** 中英文混合分词：中文按 2-gram，英文 / 数字按连续串。 */
    private List<String> tokenize(String question) {
        List<String> terms = new ArrayList<>();
        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile("[a-zA-Z0-9]{2,}|[\\u4e00-\\u9fa5]+")
                        .matcher(question.toLowerCase(java.util.Locale.ROOT));
        while (matcher.find()) {
            String token = matcher.group();
            if (token.matches("[a-zA-Z0-9]{2,}")) {
                terms.add(token);
            } else {
                for (int i = 0; i + 2 <= token.length(); i++) {
                    terms.add(token.substring(i, i + 2));
                }
                if (token.length() == 1) terms.add(token);
            }
        }
        return new ArrayList<>(new LinkedHashSet<>(terms));
    }

    private static String abbreviate(String text, int max) {
        if (text == null) return null;
        String oneLine = text.replace('\n', ' ').trim();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "…";
    }
}
