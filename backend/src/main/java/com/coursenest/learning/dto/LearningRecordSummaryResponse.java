package com.coursenest.learning.dto;

import java.util.List;

public record LearningRecordSummaryResponse(
        long total,
        long unreviewed,
        long reviewed,
        long knowledgePointCount,
        List<String> knowledgePoints
) {
}
