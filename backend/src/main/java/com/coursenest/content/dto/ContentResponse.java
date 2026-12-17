package com.coursenest.content.dto;

import java.time.LocalDateTime;

/** 内容列表 / 详情响应。authorUsername 由 Service 批量补全，避免 N+1。 */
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
