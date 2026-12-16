package com.coursenest.repository.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateRepositoryRequest(
        @NotBlank(message = "仓库名称不能为空")
        @Size(max = 128, message = "仓库名称不能超过 128 个字符")
        String name,

        @Size(max = 1000, message = "仓库简介不能超过 1000 个字符")
        String description,

        @NotBlank(message = "可见性不能为空")
        @Pattern(regexp = "PUBLIC|PRIVATE", message = "可见性只能是 PUBLIC 或 PRIVATE")
        String visibility
) {
}
