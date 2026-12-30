package com.coursenest.learning.dto;

import java.util.List;

public record LearningRecordPageResponse(
        List<LearningRecordResponse> records,
        long total,
        int page,
        int size,
        long totalPages,
        LearningRecordSummaryResponse summary
) {

    public static LearningRecordPageResponse of(
            List<LearningRecordResponse> records,
            long total,
            int page,
            int size,
            LearningRecordSummaryResponse summary
    ) {
        long totalPages = total == 0 ? 0 : (total + size - 1) / size;
        return new LearningRecordPageResponse(
                records,
                total,
                page,
                size,
                totalPages,
                summary
        );
    }
}
