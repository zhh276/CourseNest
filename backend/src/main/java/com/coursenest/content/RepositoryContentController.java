package com.coursenest.content;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.api.ApiResponse;
import com.coursenest.content.dto.ContentResponse;
import com.coursenest.content.dto.CreateContentRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "仓库内容")
@RestController
@RequestMapping("/api/repositories/{repositoryId}/contents")
public class RepositoryContentController {

    private final RepositoryContentService contentService;

    public RepositoryContentController(RepositoryContentService contentService) {
        this.contentService = contentService;
    }

    @Operation(summary = "向仓库提交笔记或问题")
    @PostMapping
    public ApiResponse<ContentResponse> create(
            @PathVariable Long repositoryId,
            @Valid @RequestBody CreateContentRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                contentService.create(repositoryId, request, currentUser)
        );
    }

    @Operation(summary = "查询仓库内容列表")
    @GetMapping
    public ApiResponse<List<ContentResponse>> list(
            @PathVariable Long repositoryId,
            @RequestParam(required = false) String contentType,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                contentService.list(repositoryId, contentType, currentUser)
        );
    }
}
