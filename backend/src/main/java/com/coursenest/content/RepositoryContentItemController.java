package com.coursenest.content;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.api.ApiResponse;
import com.coursenest.content.dto.ContentResponse;
import com.coursenest.content.dto.UpdateContentRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "内容管理")
@RestController
@RequestMapping("/api/contents")
public class RepositoryContentItemController {

    private final RepositoryContentService contentService;

    public RepositoryContentItemController(RepositoryContentService contentService) {
        this.contentService = contentService;
    }

    @Operation(summary = "查询内容详情")
    @GetMapping("/{contentId}")
    public ApiResponse<ContentResponse> detail(
            @PathVariable Long contentId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(contentService.detail(contentId, currentUser));
    }

    @Operation(summary = "修改自己提交的内容")
    @PutMapping("/{contentId}")
    public ApiResponse<ContentResponse> update(
            @PathVariable Long contentId,
            @Valid @RequestBody UpdateContentRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                contentService.update(contentId, request, currentUser)
        );
    }

    @Operation(summary = "删除仓库内容")
    @DeleteMapping("/{contentId}")
    public ApiResponse<Void> delete(
            @PathVariable Long contentId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        contentService.delete(contentId, currentUser);
        return ApiResponse.success(null);
    }
}
