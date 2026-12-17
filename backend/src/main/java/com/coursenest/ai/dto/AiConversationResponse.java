package com.coursenest.ai.dto;

import java.time.LocalDateTime;

public record AiConversationResponse(
        Long id,
        Long repositoryId,
        Long userId,
        String title,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
