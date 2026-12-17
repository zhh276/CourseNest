package com.coursenest.ai;

import com.coursenest.ai.dto.AskRequest;
import com.coursenest.ai.dto.AnswerResponse;
import com.coursenest.ai.dto.CitationResponse;
import com.coursenest.ai.dto.ConversationResponse;
import com.coursenest.ai.dto.MessageResponse;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * AI 问答接口（成员B）。
 *
 * <p>所有接口都带 repositoryId 并先做仓库鉴权；AI 检索严格限定当前仓库，
 * 不跨仓库读取，私密仓库越权统一 404。对话默认个人可见。</p>
 */
@Tag(name = "AI 问答")
@RestController
@RequestMapping("/api/repositories/{repositoryId}/ai")
public class AiController {

    private final AiService aiService;

    public AiController(AiService aiService) {
        this.aiService = aiService;
    }

    @Operation(summary = "新建对话")
    @PostMapping("/conversations")
    public ApiResponse<ConversationResponse> createConversation(
            @PathVariable Long repositoryId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(aiService.createConversation(repositoryId, currentUser));
    }

    @Operation(summary = "查询本人在当前仓库的对话列表")
    @GetMapping("/conversations")
    public ApiResponse<List<ConversationResponse>> listConversations(
            @PathVariable Long repositoryId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(aiService.listConversations(repositoryId, currentUser));
    }

    @Operation(summary = "提问（携带出处，未覆盖明确提示）")
    @PostMapping("/conversations/{conversationId}/ask")
    public ApiResponse<AnswerResponse> ask(
            @PathVariable Long repositoryId,
            @PathVariable Long conversationId,
            @Valid @RequestBody AskRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                aiService.ask(repositoryId, conversationId, request.question(), currentUser)
        );
    }

    @Operation(summary = "查询对话历史消息")
    @GetMapping("/conversations/{conversationId}/messages")
    public ApiResponse<List<MessageResponse>> messages(
            @PathVariable Long repositoryId,
            @PathVariable Long conversationId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(aiService.messages(repositoryId, conversationId, currentUser));
    }

    @Operation(summary = "查询回答的引用出处")
    @GetMapping("/messages/{messageId}/citations")
    public ApiResponse<List<CitationResponse>> citations(
            @PathVariable Long repositoryId,
            @PathVariable Long messageId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(aiService.citations(repositoryId, messageId, currentUser));
    }
}
