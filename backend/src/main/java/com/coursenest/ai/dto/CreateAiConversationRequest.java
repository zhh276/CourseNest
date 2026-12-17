package com.coursenest.ai.dto;

import jakarta.validation.constraints.Size;

public record CreateAiConversationRequest(
        @Size(max = 255, message = "对话标题不能超过 255 个字符")
        String title
) {
}
