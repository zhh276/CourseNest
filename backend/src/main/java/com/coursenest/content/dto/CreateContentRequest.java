package com.coursenest.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateContentRequest(
        @NotBlank(message = "内容类型不能为空")
        @Pattern(regexp = "NOTE|QUESTION", message = "内容类型只能是 NOTE 或 QUESTION")
        String contentType,

        @NotBlank(message = "标题不能为空")
        @Size(max = 255, message = "标题不能超过 255 个字符")
        String title,

        @Size(max = 100000, message = "正文不能超过 100000 个字符")
        String bodyText
) {
}
