package com.coursenest.audit;

import com.coursenest.audit.dto.AuditLogPageResponse;
import com.coursenest.audit.dto.AuditLogQuery;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

@Tag(name = "仓库审计")
@RestController
@RequestMapping("/api/repositories/{repositoryId}/audits")
public class AuditController {

    private final AuditQueryService auditQueryService;

    public AuditController(AuditQueryService auditQueryService) {
        this.auditQueryService = auditQueryService;
    }

    @Operation(summary = "所有者查询本人仓库审计记录")
    @GetMapping
    public ApiResponse<AuditLogPageResponse> list(
            @PathVariable Long repositoryId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Long operatorId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime startTime,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime endTime,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        AuditLogQuery query = new AuditLogQuery(
                repositoryId,
                action,
                operatorId,
                startTime,
                endTime,
                page,
                size
        );
        return ApiResponse.success(
                auditQueryService.listOwnRepositoryAudits(
                        repositoryId,
                        query,
                        currentUser
                )
        );
    }
}
