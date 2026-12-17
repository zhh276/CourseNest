package com.coursenest.ai.dto;

import java.util.List;

/**
 * 回答载荷：covered=false 时 answer 固定为「当前资料未涉及」，citations 为空。
 * 该结构与第一阶段 AiContract.AnswerPayload 保持一致。
 */
public record AnswerResponse(
        Long conversationId,
        Long messageId,
        boolean covered,
        String answer,
        List<CitationResponse> citations
) {
}
