package com.coursenest.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateNoteRequest(
        @NotBlank(message = "笔记标题不能为空")
        @Size(max = 255, message = "笔记标题不能超过 255 个字符")
        String title,

        @NotBlank(message = "笔记正文不能为空")
        @Size(max = 20000, message = "笔记正文不能超过 20000 个字符")
        String bodyText
) {
}
