package com.coursenest.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "用户名不能为空")
        @Size(min = 3, max = 15, message = "用户名长度必须为 3 到 15 个字符")
        String username,

        @NotBlank(message = "密码不能为空")
        @Size(min = 8, max = 64, message = "密码长度必须为 8 到 64 个字符")
        String password,

        @NotBlank(message = "确认密码不能为空")
        String confirmPassword
) {
}
