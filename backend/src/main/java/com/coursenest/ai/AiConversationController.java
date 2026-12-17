package com.coursenest.ai;

import com.coursenest.ai.dto.AiConversationResponse;
import com.coursenest.ai.dto.CreateAiConversationRequest;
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

@Tag(name = "AI 会话")
@RestController
@RequestMapping("/api/repositories/{repositoryId}/ai/conversations")
public class AiConversationController {

    private final AiConversationService conversationService;

    public AiConversationController(AiConversationService conversationService) {
        this.conversationService = conversationService;
    }

    @Operation(summary = "创建本人 AI 会话")
    @PostMapping
    public ApiResponse<AiConversationResponse> create(
            @PathVariable Long repositoryId,
            @Valid @RequestBody CreateAiConversationRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                conversationService.createConversation(
                        repositoryId,
                        request,
                        currentUser
                )
        );
    }

    @Operation(summary = "查询本人在仓库中的 AI 会话")
    @GetMapping
    public ApiResponse<List<AiConversationResponse>> list(
            @PathVariable Long repositoryId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                conversationService.listMyConversations(repositoryId, currentUser)
        );
    }
}
