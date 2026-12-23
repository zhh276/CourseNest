package com.coursenest.repository.dto;

import java.util.List;

public record AdminRepositoryPageResponse(
        List<AdminRepositoryResponse> records,
        long total,
        int page,
        int size,
        long totalPages
) {

    public static AdminRepositoryPageResponse of(
            List<AdminRepositoryResponse> records,
            long total,
            int page,
            int size
    ) {
        long totalPages = total == 0 ? 0 : (total + size - 1) / size;
        return new AdminRepositoryPageResponse(
                records,
                total,
                page,
                size,
                totalPages
        );
    }
}
