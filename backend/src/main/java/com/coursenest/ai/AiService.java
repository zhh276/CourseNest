package com.coursenest.ai;

import com.coursenest.audit.AuditAction;
import com.coursenest.audit.AuditService;
import com.coursenest.audit.AuditTargetType;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.ai.dto.AnswerResponse;
import com.coursenest.ai.dto.CitationResponse;
import com.coursenest.ai.dto.ConversationResponse;
import com.coursenest.ai.dto.MessageResponse;
import com.coursenest.ai.entity.AiConversation;
import com.coursenest.ai.entity.AiMessage;
import com.coursenest.ai.mapper.AiConversationMapper;
import com.coursenest.ai.mapper.AiMessageMapper;
import com.coursenest.common.exception.ApiException;
import com.coursenest.content.ContentAccessService;
import com.coursenest.repository.entity.CourseRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 问答编排（成员B）。
 *
 * <p>回答生成用「抽取式」策略：把命中块的原文片段拼接为回答，保证每句话都能回溯到
 * 当前仓库原文，从结构上杜绝编造。未命中或低于阈值时 covered=false，文案固定。
 * 成员A 接入大模型后，只需替换 buildAnswer 的实现，鉴权与引用链路保持不变。</p>
 */
@Service
public class AiService {

    /** 未覆盖时的固定文案，与第一阶段 AiContract 约定一致。 */
    public static final String NOT_COVERED = "当前资料未涉及";

    private final AiConversationMapper conversationMapper;
    private final AiMessageMapper messageMapper;
    private final ContentAccessService access;
    private final RepositoryRetriever retriever;
    private final AuditService auditService;

    public AiService(
            AiConversationMapper conversationMapper,
            AiMessageMapper messageMapper,
            ContentAccessService access,
            RepositoryRetriever retriever,
            AuditService auditService
    ) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.access = access;
        this.retriever = retriever;
        this.auditService = auditService;
    }

    /** 新建对话；对话归当前用户私有，不共享给其他账号。 */
    public ConversationResponse createConversation(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        access.requireReadable(repositoryId, currentUser);
        AiConversation conversation = new AiConversation();
        conversation.setRepositoryId(repositoryId);
        conversation.setUserId(currentUser.getId());
        conversation.setTitle("新对话");
        conversationMapper.insert(conversation);
        return toConversationResponse(conversation);
    }

    /**
     * 提问：严格校验仓库权限后才加载知识库；命中块生成带引用的回答，未命中返回固定文案。
     */
    @Transactional
    public AnswerResponse ask(
            Long repositoryId,
            Long conversationId,
            String question,
            AuthenticatedUser currentUser
    ) {
        CourseRepository repository = access.requireReadable(repositoryId, currentUser);
        AiConversation conversation = requireOwnConversation(repositoryId, conversationId, currentUser);

        AiMessage userMessage = new AiMessage();
        userMessage.setConversationId(conversationId);
        userMessage.setRole("USER");
        userMessage.setContent(question.trim());
        messageMapper.insert(userMessage);

        List<RepositoryRetriever.Hit> hits = retriever.retrieve(repositoryId, question);
        boolean covered = !hits.isEmpty() && hits.get(0).score() >= RepositoryRetriever.COVERAGE_THRESHOLD;
        String answer = covered ? buildAnswer(hits) : NOT_COVERED;
        List<CitationResponse> citations = covered ? buildCitations(hits) : List.of();

        AiMessage assistantMessage = new AiMessage();
        assistantMessage.setConversationId(conversationId);
        assistantMessage.setRole("ASSISTANT");
        assistantMessage.setContent(answer);
        messageMapper.insert(assistantMessage);
        if (covered) retriever.saveCitations(assistantMessage.getId(), hits);

        auditService.recordContentAction(
                repositoryId, repository.getName(), repository.getCourseCode(),
                currentUser.getId(), AuditAction.ASK_QUESTION, AuditTargetType.CONVERSATION,
                conversationId, conversation.getTitle(), null,
                auditData("question", abbreviate(question, 200), "covered", covered)
        );
        return new AnswerResponse(conversationId, assistantMessage.getId(), covered, answer, citations);
    }

    /**
     * 读取历史消息：同时校验仓库权限与对话归属，避免通过对话 ID 读到他人对话。
     */
    public List<MessageResponse> messages(
            Long repositoryId,
            Long conversationId,
            AuthenticatedUser currentUser
    ) {
        access.requireReadable(repositoryId, currentUser);
        requireOwnConversation(repositoryId, conversationId, currentUser);
        return messageMapper.selectList(
                com.baomidou.mybatisplus.core.toolkit.Wrappers.<AiMessage>lambdaQuery()
                        .eq(AiMessage::getConversationId, conversationId)
                        .orderByAsc(AiMessage::getId)
        ).stream()
                .map(m -> new MessageResponse(m.getId(), m.getRole(), m.getContent(), m.getCreatedAt()))
                .toList();
    }

    /** 当前用户在本仓库的对话列表：强制 user_id = 当前用户。 */
    public List<ConversationResponse> listConversations(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        access.requireReadable(repositoryId, currentUser);
        return conversationMapper.selectList(
                com.baomidou.mybatisplus.core.toolkit.Wrappers.<AiConversation>lambdaQuery()
                        .eq(AiConversation::getRepositoryId, repositoryId)
                        .eq(AiConversation::getUserId, currentUser.getId())
                        .orderByDesc(AiConversation::getUpdatedAt)
                        .orderByDesc(AiConversation::getId)
        ).stream().map(this::toConversationResponse).toList();
    }

    /** 单条回答的引用（前端可单独刷新引用区）。 */
    public List<CitationResponse> citations(
            Long repositoryId,
            Long messageId,
            AuthenticatedUser currentUser
    ) {
        access.requireReadable(repositoryId, currentUser);
        AiMessage message = messageMapper.selectById(messageId);
        if (message == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND", "消息不存在");
        }
        AiConversation conversation = conversationMapper.selectById(message.getConversationId());
        if (conversation == null || !conversation.getRepositoryId().equals(repositoryId)
                || !conversation.getUserId().equals(currentUser.getId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND", "消息不存在");
        }
        return retriever.citationsOf(messageId);
    }

    private AiConversation requireOwnConversation(
            Long repositoryId,
            Long conversationId,
            AuthenticatedUser currentUser
    ) {
        AiConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null
                || !conversation.getRepositoryId().equals(repositoryId)
                || !conversation.getUserId().equals(currentUser.getId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "对话不存在");
        }
        return conversation;
    }

    /** 抽取式回答：逐条列出命中原文片段，并标注序号，便于与 citations 对应。 */
    private String buildAnswer(List<RepositoryRetriever.Hit> hits) {
        StringBuilder answer = new StringBuilder("根据当前仓库资料：\n");
        for (int i = 0; i < hits.size(); i++) {
            RepositoryRetriever.Hit hit = hits.get(i);
            answer.append("\n[").append(i + 1).append("] ")
                    .append(abbreviate(hit.text(), 300));
            if (hit.position() != null && !hit.position().isBlank()) {
                answer.append("\n（来源位置：").append(hit.position()).append("）");
            }
        }
        return answer.toString();
    }

    private List<CitationResponse> buildCitations(List<RepositoryRetriever.Hit> hits) {
        List<CitationResponse> responses = new ArrayList<>();
        for (RepositoryRetriever.Hit hit : hits) {
            String quote = hit.text() == null ? "" :
                    (hit.text().length() <= 120 ? hit.text().replace('\n', ' ')
                            : hit.text().substring(0, 120).replace('\n', ' ') + "…");
            responses.add(new CitationResponse(
                    hit.chunkId(), hit.fileName(), hit.uploader(), hit.position(), quote
            ));
        }
        return responses;
    }

    private ConversationResponse toConversationResponse(AiConversation conversation) {
        return new ConversationResponse(
                conversation.getId(), conversation.getRepositoryId(), conversation.getTitle(),
                conversation.getCreatedAt(), conversation.getUpdatedAt()
        );
    }

    private Map<String, Object> auditData(Object... keysAndValues) {
        Map<String, Object> data = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            data.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return data;
    }

    private static String abbreviate(String text, int max) {
        if (text == null) return "";
        String oneLine = text.replace('\n', ' ').trim();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "…";
    }
}
