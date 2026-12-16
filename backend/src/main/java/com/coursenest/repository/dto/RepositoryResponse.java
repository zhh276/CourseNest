package com.coursenest.repository.dto;

import java.time.LocalDateTime;

public record RepositoryResponse(
        Long id,
        Long ownerId,
        String ownerUsername,
        String courseCode,
        String name,
        String description,
        String visibility,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
