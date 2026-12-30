package com.coursenest.learning.dto;

import jakarta.validation.constraints.NotNull;

public record UpdateReviewedRequest(
        @NotNull(message = "复盘状态不能为空")
        Boolean reviewed
) {
}
