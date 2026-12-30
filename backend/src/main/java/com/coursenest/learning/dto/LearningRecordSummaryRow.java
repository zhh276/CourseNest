package com.coursenest.learning.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class LearningRecordSummaryRow {

    private long total;
    private long unreviewed;
    private long reviewedCount;
}
