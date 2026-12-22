package com.coursenest.audit.dto;

import java.util.List;

public record AuditLogPageResponse(
        List<AuditLogResponse> records,
        long total,
        int page,
        int size,
        long totalPages
) {

    public static AuditLogPageResponse of(
            List<AuditLogResponse> records,
            long total,
            int page,
            int size
    ) {
        long totalPages = total == 0 ? 0 : (total + size - 1) / size;
        return new AuditLogPageResponse(records, total, page, size, totalPages);
    }
}
