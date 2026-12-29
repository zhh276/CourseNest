package com.coursenest.repository.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record AdminBatchCreateRepositoriesRequest(
        @NotEmpty(message = "至少填写一个仓库")
        @Size(max = 50, message = "单次最多创建 50 个仓库")
        List<@Valid Item> repositories
) {

    public record Item(
            @NotBlank(message = "课程编号不能为空")
            @Size(max = 64, message = "课程编号不能超过 64 个字符")
            String courseCode,

            @NotBlank(message = "仓库名称不能为空")
            @Size(max = 128, message = "仓库名称不能超过 128 个字符")
            String name,

            @Size(max = 1000, message = "仓库简介不能超过 1000 个字符")
            String description
    ) {
    }
}
