package com.coursenest.learning.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateLearningRecordRequest(
        @NotBlank(message = "知识点不能为空")
        @Size(max = 128, message = "知识点不能超过 128 个字符")
        String knowledgePoint,

        @NotBlank(message = "题目或疑问不能为空")
        @Size(max = 2000, message = "题目或疑问不能超过 2000 个字符")
        String question,

        @Size(max = 1000, message = "错因不能超过 1000 个字符")
        String reason
) {
}
