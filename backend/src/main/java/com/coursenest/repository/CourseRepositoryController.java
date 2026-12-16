package com.coursenest.repository;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.api.ApiResponse;
import com.coursenest.repository.dto.CreateRepositoryRequest;
import com.coursenest.repository.dto.RepositoryResponse;
import com.coursenest.repository.dto.UpdateCourseCodeRequest;
import com.coursenest.repository.dto.UpdateRepositoryRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "课程仓库")
@RestController
@RequestMapping("/api/repositories")
public class CourseRepositoryController {

    private final CourseRepositoryService repositoryService;

    public CourseRepositoryController(CourseRepositoryService repositoryService) {
        this.repositoryService = repositoryService;
    }

    @Operation(summary = "创建课程仓库")
    @PostMapping
    public ApiResponse<RepositoryResponse> create(
            @Valid @RequestBody CreateRepositoryRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(repositoryService.create(request, currentUser));
    }

    @Operation(summary = "查询当前用户可访问的课程仓库")
    @GetMapping
    public ApiResponse<List<RepositoryResponse>> list(
            @RequestParam(required = false) String keyword,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(repositoryService.listAccessible(keyword, currentUser));
    }

    @Operation(summary = "查询课程仓库详情")
    @GetMapping("/{repositoryId}")
    public ApiResponse<RepositoryResponse> detail(
            @PathVariable Long repositoryId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(repositoryService.getAccessible(repositoryId, currentUser));
    }

    @Operation(summary = "更新课程仓库信息")
    @PutMapping("/{repositoryId}")
    public ApiResponse<RepositoryResponse> update(
            @PathVariable Long repositoryId,
            @Valid @RequestBody UpdateRepositoryRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                repositoryService.update(repositoryId, request, currentUser)
        );
    }

    @Operation(summary = "修改课程编号")
    @PatchMapping("/{repositoryId}/course-code")
    public ApiResponse<RepositoryResponse> updateCourseCode(
            @PathVariable Long repositoryId,
            @Valid @RequestBody UpdateCourseCodeRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                repositoryService.updateCourseCode(repositoryId, request, currentUser)
        );
    }

    @Operation(summary = "删除课程仓库")
    @DeleteMapping("/{repositoryId}")
    public ApiResponse<Void> delete(
            @PathVariable Long repositoryId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        repositoryService.delete(repositoryId, currentUser);
        return ApiResponse.success(null);
    }
}
