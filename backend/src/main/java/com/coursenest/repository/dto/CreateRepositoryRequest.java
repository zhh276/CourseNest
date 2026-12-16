package com.coursenest.repository.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateRepositoryRequest(
        @NotBlank(message = "仓库名称不能为空")
        @Size(max = 128, message = "仓库名称不能超过 128 个字符")
        String name,

        @NotBlank(message = "课程编号不能为空")
        @Size(max = 64, message = "课程编号不能超过 64 个字符")
        String courseCode,

        @Size(max = 1000, message = "仓库简介不能超过 1000 个字符")
        String description,

        @NotBlank(message = "可见性不能为空")
        @Pattern(regexp = "PUBLIC|PRIVATE", message = "可见性只能是 PUBLIC 或 PRIVATE")
        String visibility
) {
}
