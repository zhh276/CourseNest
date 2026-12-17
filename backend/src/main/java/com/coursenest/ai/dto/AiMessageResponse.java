package com.coursenest.ai.dto;

import java.time.LocalDateTime;
import java.util.List;

public record AiMessageResponse(
        Long id,
        String role,
        String content,
        LocalDateTime createdAt,
        List<AiCitationResponse> citations
) {
}
