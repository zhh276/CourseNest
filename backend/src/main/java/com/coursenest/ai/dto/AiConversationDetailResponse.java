package com.coursenest.ai.dto;

import java.time.LocalDateTime;
import java.util.List;

public record AiConversationDetailResponse(
        Long id,
        Long repositoryId,
        Long userId,
        String title,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<AiMessageResponse> messages
) {
}
