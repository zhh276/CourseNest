package com.coursenest.ai.dto;

import java.time.LocalDateTime;

public record ConversationResponse(
        Long id,
        Long repositoryId,
        String title,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
