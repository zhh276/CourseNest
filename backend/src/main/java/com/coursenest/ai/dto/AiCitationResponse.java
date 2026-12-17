package com.coursenest.ai.dto;

public record AiCitationResponse(
        Long chunkId,
        Long contentId,
        String locationLabel,
        String textContent
) {
}
