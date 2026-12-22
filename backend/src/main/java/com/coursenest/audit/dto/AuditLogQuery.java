package com.coursenest.audit.dto;

import java.time.LocalDateTime;

public record AuditLogQuery(
        Long repositoryId,
        String action,
        Long operatorId,
        LocalDateTime startTime,
        LocalDateTime endTime,
        Integer page,
        Integer size
) {
}
