package com.coursenest.repository.dto;

import java.time.LocalDateTime;

public record AdminRepositoryResponse(
        Long id,
        Long ownerId,
        String ownerUsername,
        String courseCode,
        String name,
        String description,
        String visibility,
        long contentCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
