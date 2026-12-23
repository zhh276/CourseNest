package com.coursenest.repository.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateAdminRepositoryNameRequest(
        @NotBlank(message = "仓库名称不能为空")
        @Size(max = 128, message = "仓库名称不能超过 128 个字符")
        String name
) {
}
