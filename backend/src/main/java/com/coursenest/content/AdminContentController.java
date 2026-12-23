package com.coursenest.content;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.api.ApiResponse;
import com.coursenest.repository.AdminRepositoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "管理员内容治理")
@RestController
@RequestMapping("/api/admin/contents")
public class AdminContentController {

    private final AdminRepositoryService adminRepositoryService;

    public AdminContentController(AdminRepositoryService adminRepositoryService) {
        this.adminRepositoryService = adminRepositoryService;
    }

    @Operation(summary = "管理员删除公开仓库内容")
    @DeleteMapping("/{contentId}")
    public ApiResponse<Void> delete(
            @PathVariable Long contentId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        adminRepositoryService.deleteContent(contentId, currentUser);
        return ApiResponse.success(null);
    }
}
