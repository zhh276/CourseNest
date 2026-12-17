package com.coursenest.ai.dto;

public record AiAuthorizationResponse(
        Long repositoryId,
        String visibility,
        String retrievalScope
) {
}
