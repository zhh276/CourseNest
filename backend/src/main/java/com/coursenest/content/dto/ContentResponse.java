package com.coursenest.content.dto;

import java.time.LocalDateTime;

public record ContentResponse(
        Long id,
        Long repositoryId,
        Long authorId,
        String authorUsername,
        String contentType,
        String title,
        String bodyText,
        String parseStatus,
        String originalName,
        Long fileSize,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
