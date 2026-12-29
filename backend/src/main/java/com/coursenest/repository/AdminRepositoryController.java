package com.coursenest.repository;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.api.ApiResponse;
import com.coursenest.content.dto.ContentResponse;
import com.coursenest.repository.dto.AdminBatchCreateRepositoriesRequest;
import com.coursenest.repository.dto.AdminRepositoryPageResponse;
import com.coursenest.repository.dto.AdminRepositoryResponse;
import com.coursenest.repository.dto.RepositoryResponse;
import com.coursenest.repository.dto.UpdateAdminRepositoryNameRequest;
import com.coursenest.repository.dto.UpdateCourseCodeRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "管理员课程治理")
@RestController
@RequestMapping("/api/admin/repositories")
public class AdminRepositoryController {

    private final AdminRepositoryService adminRepositoryService;

    public AdminRepositoryController(AdminRepositoryService adminRepositoryService) {
        this.adminRepositoryService = adminRepositoryService;
    }

    @Operation(summary = "管理员批量创建公开课程仓库")
    @PostMapping("/batch")
    public ApiResponse<List<RepositoryResponse>> batchCreate(
            @Valid @RequestBody AdminBatchCreateRepositoriesRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                adminRepositoryService.batchCreate(request, currentUser)
        );
    }

    @Operation(summary = "分页查询公开课程仓库")
    @GetMapping
    public ApiResponse<AdminRepositoryPageResponse> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                adminRepositoryService.list(keyword, page, size, currentUser)
        );
    }

    @Operation(summary = "查询公开课程仓库治理详情")
    @GetMapping("/{repositoryId}")
    public ApiResponse<AdminRepositoryResponse> detail(
            @PathVariable Long repositoryId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                adminRepositoryService.detail(repositoryId, currentUser)
        );
    }

    @Operation(summary = "管理员修改公开课程仓库名称")
    @PatchMapping("/{repositoryId}/name")
    public ApiResponse<AdminRepositoryResponse> updateName(
            @PathVariable Long repositoryId,
            @Valid @RequestBody UpdateAdminRepositoryNameRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                adminRepositoryService.updateName(repositoryId, request, currentUser)
        );
    }

    @Operation(summary = "管理员修改公开课程编号")
    @PatchMapping("/{repositoryId}/course-code")
    public ApiResponse<AdminRepositoryResponse> updateCourseCode(
            @PathVariable Long repositoryId,
            @Valid @RequestBody UpdateCourseCodeRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                adminRepositoryService.updateCourseCode(
                        repositoryId,
                        request,
                        currentUser
                )
        );
    }

    @Operation(summary = "管理员删除公开课程仓库")
    @DeleteMapping("/{repositoryId}")
    public ApiResponse<Void> delete(
            @PathVariable Long repositoryId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        adminRepositoryService.deleteRepository(repositoryId, currentUser);
        return ApiResponse.success(null);
    }

    @Operation(summary = "管理员查询公开仓库内容以进行治理")
    @GetMapping("/{repositoryId}/contents")
    public ApiResponse<List<ContentResponse>> listContents(
            @PathVariable Long repositoryId,
            @RequestParam(required = false) String contentType,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                adminRepositoryService.listContents(
                        repositoryId,
                        contentType,
                        currentUser
                )
        );
    }
}
