package com.coursenest.ai;

import com.coursenest.ai.dto.AiMessageResponse;
import com.coursenest.ai.dto.AnswerResponse;
import com.coursenest.ai.dto.CitationResponse;
import com.coursenest.ai.entity.AiMessage;
import com.coursenest.ai.entity.DocumentChunk;
import com.coursenest.ai.mapper.AiMessageMapper;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * AI 问答编排。
 *
 * <p>检索、回答和引用结构沿用成员 B 的抽取式实现；会话归属校验、授权片段加载、
 * 消息写入和引用落库统一复用当前 dev 的 AI 服务。</p>
 */
@Service
public class AiQuestionService {

    public static final String NOT_COVERED = "当前资料未涉及";

    private final AiAuthorizationService authorizationService;
    private final AiConversationService conversationService;
    private final RepositoryRetriever retriever;
    private final AiMessageMapper messageMapper;

    public AiQuestionService(
            AiAuthorizationService authorizationService,
            AiConversationService conversationService,
            RepositoryRetriever retriever,
            AiMessageMapper messageMapper
    ) {
        this.authorizationService = authorizationService;
        this.conversationService = conversationService;
        this.retriever = retriever;
        this.messageMapper = messageMapper;
    }

    public AnswerResponse ask(
            Long repositoryId,
            Long conversationId,
            String question,
            AuthenticatedUser currentUser
    ) {
        AiAuthorizationService.AuthorizedConversation authorized =
                authorizationService.authorizeConversationCall(
                        conversationId,
                        currentUser
                );
        requireRepository(repositoryId, authorized);

        conversationService.appendUserMessage(
                conversationId,
                question.trim(),
                currentUser
        );
        List<DocumentChunk> authorizedChunks =
                authorizationService.loadAuthorizedChunks(
                        repositoryId,
                        currentUser
                );
        List<RepositoryRetriever.Hit> hits = retriever.retrieve(
                repositoryId,
                question,
                authorizedChunks
        );
        boolean covered = !hits.isEmpty()
                && hits.getFirst().score() >= RepositoryRetriever.COVERAGE_THRESHOLD;
        String answer = covered ? buildAnswer(hits) : NOT_COVERED;
        List<Long> chunkIds = covered
                ? hits.stream().map(RepositoryRetriever.Hit::chunkId).toList()
                : List.of();
        AiMessageResponse assistant = conversationService.appendAssistantMessage(
                conversationId,
                answer,
                chunkIds,
                currentUser
        );
        List<CitationResponse> citations = covered
                ? buildCitations(hits)
                : List.of();
        return new AnswerResponse(
                conversationId,
                assistant.id(),
                covered,
                answer,
                citations
        );
    }

    public List<AiMessageResponse> messages(
            Long repositoryId,
            Long conversationId,
            AuthenticatedUser currentUser
    ) {
        AiAuthorizationService.AuthorizedConversation authorized =
                authorizationService.authorizeConversationCall(
                        conversationId,
                        currentUser
                );
        requireRepository(repositoryId, authorized);
        return conversationService
                .getConversationDetail(conversationId, currentUser)
                .messages();
    }

    public List<CitationResponse> citations(
            Long repositoryId,
            Long messageId,
            AuthenticatedUser currentUser
    ) {
        AiMessage message = messageMapper.selectById(messageId);
        if (message == null) {
            throw messageNotFound();
        }
        AiAuthorizationService.AuthorizedConversation authorized =
                authorizationService.authorizeConversationCall(
                        message.getConversationId(),
                        currentUser
                );
        if (!Objects.equals(authorized.repository().getId(), repositoryId)) {
            throw messageNotFound();
        }
        return retriever.citationsOf(messageId);
    }

    private void requireRepository(
            Long repositoryId,
            AiAuthorizationService.AuthorizedConversation authorized
    ) {
        if (!Objects.equals(authorized.repository().getId(), repositoryId)) {
            throw new ApiException(
                    HttpStatus.NOT_FOUND,
                    "CONVERSATION_NOT_FOUND",
                    "对话不存在"
            );
        }
    }

    private String buildAnswer(List<RepositoryRetriever.Hit> hits) {
        StringBuilder answer = new StringBuilder("根据当前仓库资料：\n");
        for (int index = 0; index < hits.size(); index++) {
            RepositoryRetriever.Hit hit = hits.get(index);
            answer.append("\n[").append(index + 1).append("] ")
                    .append(abbreviate(hit.text(), 300));
            if (hit.position() != null && !hit.position().isBlank()) {
                answer.append("\n（来源位置：").append(hit.position()).append("）");
            }
        }
        return answer.toString();
    }

    private List<CitationResponse> buildCitations(
            List<RepositoryRetriever.Hit> hits
    ) {
        List<CitationResponse> responses = new ArrayList<>(hits.size());
        for (RepositoryRetriever.Hit hit : hits) {
            String quote = hit.text() == null
                    ? ""
                    : abbreviate(hit.text().replace('\n', ' '), 120);
            responses.add(new CitationResponse(
                    hit.chunkId(),
                    hit.fileName(),
                    hit.uploader(),
                    hit.position(),
                    quote
            ));
        }
        return responses;
    }

    private static String abbreviate(String text, int max) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replace('\n', ' ').trim();
        return oneLine.length() <= max
                ? oneLine
                : oneLine.substring(0, max) + "…";
    }

    private ApiException messageNotFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "MESSAGE_NOT_FOUND",
                "消息不存在"
        );
    }
}
