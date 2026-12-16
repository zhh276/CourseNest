package com.coursenest.repository.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateCourseCodeRequest(
        @NotBlank(message = "课程编号不能为空")
        @Size(max = 64, message = "课程编号不能超过 64 个字符")
        String courseCode
) {
}
