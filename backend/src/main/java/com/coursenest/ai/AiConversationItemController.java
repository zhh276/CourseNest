package com.coursenest.ai;

import com.coursenest.ai.dto.AiConversationDetailResponse;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "AI 会话")
@RestController
@RequestMapping("/api/ai/conversations")
public class AiConversationItemController {

    private final AiConversationService conversationService;

    public AiConversationItemController(AiConversationService conversationService) {
        this.conversationService = conversationService;
    }

    @Operation(summary = "查询本人 AI 会话详情")
    @GetMapping("/{conversationId}")
    public ApiResponse<AiConversationDetailResponse> detail(
            @PathVariable Long conversationId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                conversationService.getConversationDetail(
                        conversationId,
                        currentUser
                )
        );
    }
}
