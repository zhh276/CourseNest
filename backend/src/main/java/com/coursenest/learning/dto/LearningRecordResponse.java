package com.coursenest.learning.dto;

import java.time.LocalDateTime;

public record LearningRecordResponse(
        Long id,
        Long userId,
        Long repositoryId,
        String repositoryName,
        String knowledgePoint,
        String question,
        String reason,
        Boolean reviewed,
        LocalDateTime reviewedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
