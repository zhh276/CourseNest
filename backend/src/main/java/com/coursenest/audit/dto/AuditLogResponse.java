package com.coursenest.audit.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;

public record AuditLogResponse(
        Long id,
        Long repositoryId,
        Long actorId,
        String action,
        String targetType,
        Long targetId,
        String targetName,
        String targetCourseCode,
        JsonNode beforeData,
        JsonNode afterData,
        String result,
        LocalDateTime createdAt
) {
}
