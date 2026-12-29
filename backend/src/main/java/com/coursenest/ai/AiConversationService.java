package com.coursenest.ai;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.ai.dto.AiCitationResponse;
import com.coursenest.ai.dto.AiConversationDetailResponse;
import com.coursenest.ai.dto.AiConversationResponse;
import com.coursenest.ai.dto.AiMessageResponse;
import com.coursenest.ai.dto.CreateAiConversationRequest;
import com.coursenest.ai.entity.AiCitation;
import com.coursenest.ai.entity.AiConversation;
import com.coursenest.ai.entity.AiMessage;
import com.coursenest.ai.entity.DocumentChunk;
import com.coursenest.ai.mapper.AiCitationMapper;
import com.coursenest.ai.mapper.AiConversationMapper;
import com.coursenest.ai.mapper.AiMessageMapper;
import com.coursenest.ai.mapper.DocumentChunkMapper;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.document.DocumentLocationFormatter;
import com.coursenest.repository.entity.CourseRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * AI 会话与消息服务。
 *
 * <p>会话始终绑定创建者和一个内部仓库 ID。所有读写都会再次校验仓库当前访问权，
 * 因此仓库转私密或删除后，旧会话不会继续暴露消息和引用。</p>
 *
 * <p>消息写入方法供 B 侧 AI 调用链使用；引用片段必须经过
 * {@link AiAuthorizationService} 校验后才能落库。</p>
 */
@Service
public class AiConversationService {

    private static final String ROLE_USER = "USER";
    private static final String ROLE_ASSISTANT = "ASSISTANT";
    private static final int MAX_MESSAGE_LENGTH = 100000;

    private final AiAuthorizationService authorizationService;
    private final AiConversationMapper conversationMapper;
    private final AiMessageMapper messageMapper;
    private final AiCitationMapper citationMapper;
    private final DocumentChunkMapper chunkMapper;

    public AiConversationService(
            AiAuthorizationService authorizationService,
            AiConversationMapper conversationMapper,
            AiMessageMapper messageMapper,
            AiCitationMapper citationMapper,
            DocumentChunkMapper chunkMapper
    ) {
        this.authorizationService = authorizationService;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.citationMapper = citationMapper;
        this.chunkMapper = chunkMapper;
    }

    /**
     * 创建会话。仓库行锁保证创建操作不会与公开转私密并发越权。
     */
    @Transactional
    public AiConversationResponse createConversation(
            Long repositoryId,
            CreateAiConversationRequest request,
            AuthenticatedUser currentUser
    ) {
        CourseRepository repository = authorizationService.authorizeRepositoryForUpdate(
                repositoryId,
                currentUser
        );
        String title = normalizeTitle(request == null ? null : request.title());
        LocalDateTime now = LocalDateTime.now();
        AiConversation conversation = new AiConversation();
        conversation.setRepositoryId(repository.getId());
        conversation.setUserId(currentUser.getId());
        conversation.setTitle(title);
        conversation.setCreatedAt(now);
        conversation.setUpdatedAt(now);
        conversationMapper.insert(conversation);
        return toConversationResponse(conversation);
    }

    /**
     * 查询当前用户在该仓库的会话。
     *
     * <p>查询条件同时包含仓库 ID 和用户 ID，所有者及管理员也不能查看他人的会话。</p>
     */
    public List<AiConversationResponse> listMyConversations(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        authorizationService.authorizeRepositoryCall(repositoryId, currentUser);
        List<AiConversation> conversations = conversationMapper.selectList(
                Wrappers.<AiConversation>lambdaQuery()
                        .eq(AiConversation::getRepositoryId, repositoryId)
                        .eq(AiConversation::getUserId, currentUser.getId())
                        .orderByDesc(AiConversation::getUpdatedAt)
                        .orderByDesc(AiConversation::getId)
        );
        return conversations.stream()
                .map(this::toConversationResponse)
                .toList();
    }

    /**
     * 读取会话详情、消息及引用来源。
     */
    public AiConversationDetailResponse getConversationDetail(
            Long conversationId,
            AuthenticatedUser currentUser
    ) {
        AiAuthorizationService.AuthorizedConversation authorized =
                authorizationService.authorizeConversationCall(
                        conversationId,
                        currentUser
                );
        AiConversation conversation = authorized.conversation();

        List<AiMessage> messages = messageMapper.selectList(
                Wrappers.<AiMessage>lambdaQuery()
                        .eq(AiMessage::getConversationId, conversationId)
                        .orderByAsc(AiMessage::getId)
        );
        List<Long> messageIds = messages.stream()
                .map(AiMessage::getId)
                .toList();

        List<AiCitation> citations = messageIds.isEmpty()
                ? List.of()
                : citationMapper.selectList(
                        Wrappers.<AiCitation>lambdaQuery()
                                .in(AiCitation::getMessageId, messageIds)
                                .orderByAsc(AiCitation::getId)
                );
        List<Long> chunkIds = citations.stream()
                .map(AiCitation::getChunkId)
                .distinct()
                .toList();
        Map<Long, DocumentChunk> chunks = chunkIds.isEmpty()
                ? Map.of()
                : chunkMapper.selectByIds(chunkIds).stream()
                        .collect(Collectors.toMap(DocumentChunk::getId, Function.identity()));
        // 按消息分组引用，并按引用记录 ID 保持原文片段顺序稳定。
        Map<Long, List<AiCitationResponse>> citationsByMessage = new HashMap<>();
        for (AiCitation citation : citations) {
            DocumentChunk chunk = chunks.get(citation.getChunkId());
            if (chunk == null) {
                continue;
            }
            citationsByMessage
                    .computeIfAbsent(citation.getMessageId(), ignored -> new ArrayList<>())
                    .add(toCitationResponse(chunk));
        }

        List<AiMessageResponse> messageResponses = messages.stream()
                .map(message -> new AiMessageResponse(
                        message.getId(),
                        message.getRole(),
                        message.getContent(),
                        message.getCreatedAt(),
                        citationsByMessage.getOrDefault(message.getId(), List.of())
                ))
                .toList();
        return new AiConversationDetailResponse(
                conversation.getId(),
                conversation.getRepositoryId(),
                conversation.getUserId(),
                conversation.getTitle(),
                conversation.getCreatedAt(),
                conversation.getUpdatedAt(),
                messageResponses
        );
    }

    /**
     * 追加用户问题。
     *
     * <p>独立事务保存问题，使模型调用超时或失败时仍保留问题，便于后续重试。</p>
     */
    @Transactional
    public AiMessageResponse appendUserMessage(
            Long conversationId,
            String content,
            AuthenticatedUser currentUser
    ) {
        String normalizedContent = validateMessageContent(content);
        AiAuthorizationService.AuthorizedConversation authorized =
                authorizationService.authorizeConversationForUpdate(
                        conversationId,
                        currentUser
                );
        LocalDateTime now = LocalDateTime.now();
        AiMessage message = new AiMessage();
        message.setConversationId(authorized.conversation().getId());
        message.setRole(ROLE_USER);
        message.setContent(normalizedContent);
        message.setCreatedAt(now);
        messageMapper.insert(message);
        touchConversation(authorized.conversation().getId(), now);
        return toMessageResponse(message, List.of());
    }

    /**
     * 追加 AI 回答及其引用。
     *
     * <p>落库前会重新校验仓库访问权和全部 {@code chunkIds}。任一引用片段不属于当前仓库
     * 有效文件时抛出异常，消息和引用在同一事务中整体回滚。资料未覆盖时允许不传引用。</p>
     */
    @Transactional
    public AiMessageResponse appendAssistantMessage(
            Long conversationId,
            String content,
            List<Long> chunkIds,
            AuthenticatedUser currentUser
    ) {
        String normalizedContent = validateMessageContent(content);
        AiAuthorizationService.AuthorizedConversation authorized =
                authorizationService.authorizeConversationForUpdate(
                        conversationId,
                        currentUser
                );
        // 不信任 B 侧传入的检索结果，引用写入前按服务端当前数据状态再次收敛范围。
        List<DocumentChunk> authorizedChunks =
                authorizationService.requireAuthorizedChunks(
                        authorized.repository().getId(),
                        chunkIds,
                        currentUser
                );

        LocalDateTime now = LocalDateTime.now();
        AiMessage message = new AiMessage();
        message.setConversationId(authorized.conversation().getId());
        message.setRole(ROLE_ASSISTANT);
        message.setContent(normalizedContent);
        message.setCreatedAt(now);
        messageMapper.insert(message);

        List<AiCitationResponse> citationResponses = new ArrayList<>(authorizedChunks.size());
        for (DocumentChunk chunk : authorizedChunks) {
            AiCitation citation = new AiCitation();
            citation.setMessageId(message.getId());
            citation.setChunkId(chunk.getId());
            citationMapper.insert(citation);
            citationResponses.add(toCitationResponse(chunk));
        }
        touchConversation(authorized.conversation().getId(), now);
        return toMessageResponse(message, citationResponses);
    }

    private void touchConversation(Long conversationId, LocalDateTime now) {
        conversationMapper.update(
                null,
                Wrappers.<AiConversation>lambdaUpdate()
                        .eq(AiConversation::getId, conversationId)
                        .set(AiConversation::getUpdatedAt, now)
        );
    }

    private String normalizeTitle(String title) {
        if (title == null || title.isBlank()) {
            return null;
        }
        String normalized = title.trim();
        if (normalized.length() > 255) {
            throw validationError("对话标题不能超过 255 个字符");
        }
        return normalized;
    }

    private String validateMessageContent(String content) {
        if (content == null || content.isBlank()) {
            throw validationError("消息内容不能为空");
        }
        if (content.length() > MAX_MESSAGE_LENGTH) {
            throw validationError("消息内容不能超过 100000 个字符");
        }
        return content;
    }

    private ApiException validationError(String message) {
        return new ApiException(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_ERROR",
                message
        );
    }

    private AiConversationResponse toConversationResponse(AiConversation conversation) {
        return new AiConversationResponse(
                conversation.getId(),
                conversation.getRepositoryId(),
                conversation.getUserId(),
                conversation.getTitle(),
                conversation.getCreatedAt(),
                conversation.getUpdatedAt()
        );
    }

    private AiMessageResponse toMessageResponse(
            AiMessage message,
            List<AiCitationResponse> citations
    ) {
        return new AiMessageResponse(
                message.getId(),
                message.getRole(),
                message.getContent(),
                message.getCreatedAt(),
                citations
        );
    }

    private AiCitationResponse toCitationResponse(DocumentChunk chunk) {
        return new AiCitationResponse(
                chunk.getId(),
                chunk.getContentId(),
                DocumentLocationFormatter.compact(chunk.getLocationLabel()),
                chunk.getTextContent()
        );
    }
}
