package com.coursenest.ai;

import com.coursenest.ai.dto.AiAuthorizationResponse;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.api.ApiResponse;
import com.coursenest.repository.entity.CourseRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "AI 鉴权")
@RestController
@RequestMapping("/api/repositories/{repositoryId}/ai")
public class AiAuthorizationController {

    private final AiAuthorizationService authorizationService;

    public AiAuthorizationController(AiAuthorizationService authorizationService) {
        this.authorizationService = authorizationService;
    }

    @Operation(summary = "检查当前用户是否可以对仓库调用 AI")
    @GetMapping("/authorization")
    public ApiResponse<AiAuthorizationResponse> authorize(
            @PathVariable Long repositoryId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        CourseRepository repository = authorizationService.authorizeRepositoryCall(
                repositoryId,
                currentUser
        );
        return ApiResponse.success(new AiAuthorizationResponse(
                repository.getId(),
                repository.getVisibility(),
                AiAuthorizationService.RETRIEVAL_SCOPE
        ));
    }
}
