package com.coursenest.audit;

import com.coursenest.audit.dto.AuditLogPageResponse;
import com.coursenest.audit.dto.AuditLogQuery;
import com.coursenest.audit.dto.AuditLogResponse;
import com.coursenest.audit.entity.AuditLog;
import com.coursenest.audit.mapper.AuditLogMapper;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.repository.CourseRepositoryAccessService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 审计记录只读查询服务。
 *
 * <p>管理员查询在 SQL 中关联仓库当前状态，只返回公开且未删除仓库的审计；
 * 所有者查询复用仓库所有权校验，非所有者不能读取审计详情。</p>
 */
@Service
public class AuditQueryService {

    private static final String ROLE_ADMIN = "ADMIN";
    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;

    private final AuditLogMapper auditLogMapper;
    private final CourseRepositoryAccessService repositoryAccessService;
    private final ObjectMapper objectMapper;

    public AuditQueryService(
            AuditLogMapper auditLogMapper,
            CourseRepositoryAccessService repositoryAccessService,
            ObjectMapper objectMapper
    ) {
        this.auditLogMapper = auditLogMapper;
        this.repositoryAccessService = repositoryAccessService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AuditLogPageResponse listPublicRepositoryAudits(
            AuditLogQuery query,
            AuthenticatedUser currentUser
    ) {
        requireAdmin(currentUser);
        NormalizedQuery normalized = normalize(query);
        long total = auditLogMapper.countPublicRepositoryAudits(
                normalized.repositoryId(),
                normalized.action(),
                normalized.operatorId(),
                normalized.startTime(),
                normalized.endTime()
        );
        List<AuditLog> audits = auditLogMapper.selectPublicRepositoryAudits(
                normalized.repositoryId(),
                normalized.action(),
                normalized.operatorId(),
                normalized.startTime(),
                normalized.endTime(),
                normalized.offset(),
                normalized.size()
        );
        return page(audits, total, normalized);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AuditLogPageResponse listOwnRepositoryAudits(
            Long repositoryId,
            AuditLogQuery query,
            AuthenticatedUser currentUser
    ) {
        repositoryAccessService.requireOwner(repositoryId, currentUser);
        if (query == null) {
            throw validationError("查询参数不能为空");
        }
        if (query.repositoryId() != null && !repositoryId.equals(query.repositoryId())) {
            throw validationError("repositoryId：不能与路径中的仓库不一致");
        }

        NormalizedQuery normalized = normalize(query);
        long total = auditLogMapper.countRepositoryAudits(
                repositoryId,
                normalized.action(),
                normalized.operatorId(),
                normalized.startTime(),
                normalized.endTime()
        );
        List<AuditLog> audits = auditLogMapper.selectRepositoryAudits(
                repositoryId,
                normalized.action(),
                normalized.operatorId(),
                normalized.startTime(),
                normalized.endTime(),
                normalized.offset(),
                normalized.size()
        );
        return page(audits, total, normalized);
    }

    private void requireAdmin(AuthenticatedUser currentUser) {
        if (currentUser == null) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "UNAUTHORIZED",
                    "请先登录"
            );
        }
        if (!ROLE_ADMIN.equals(currentUser.getRole())) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "FORBIDDEN",
                    "无权查看公开仓库审计"
            );
        }
    }

    private NormalizedQuery normalize(AuditLogQuery query) {
        if (query == null) {
            throw validationError("查询参数不能为空");
        }

        int page = query.page() == null ? DEFAULT_PAGE : query.page();
        int size = query.size() == null ? DEFAULT_SIZE : query.size();
        if (page < 1) {
            throw validationError("page：必须大于等于 1");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw validationError("size：必须在 1 到 100 之间");
        }
        if (query.repositoryId() != null && query.repositoryId() <= 0) {
            throw validationError("repositoryId：必须大于 0");
        }
        if (query.operatorId() != null && query.operatorId() <= 0) {
            throw validationError("operatorId：必须大于 0");
        }
        if (query.startTime() != null
                && query.endTime() != null
                && query.startTime().isAfter(query.endTime())) {
            throw validationError("startTime：不能晚于 endTime");
        }

        String action = normalizeAction(query.action());
        long offset = (long) (page - 1) * size;
        return new NormalizedQuery(
                query.repositoryId(),
                action,
                query.operatorId(),
                query.startTime(),
                query.endTime(),
                page,
                size,
                offset
        );
    }

    private String normalizeAction(String action) {
        if (action == null || action.isBlank()) {
            return null;
        }
        String normalized = action.trim();
        try {
            return AuditAction.valueOf(normalized).name();
        } catch (IllegalArgumentException exception) {
            throw validationError("action：不支持的审计动作");
        }
    }

    private AuditLogPageResponse page(
            List<AuditLog> audits,
            long total,
            NormalizedQuery query
    ) {
        List<AuditLogResponse> records = audits.stream()
                .map(this::toResponse)
                .toList();
        return AuditLogPageResponse.of(
                records,
                total,
                query.page(),
                query.size()
        );
    }

    private AuditLogResponse toResponse(AuditLog audit) {
        return new AuditLogResponse(
                audit.getId(),
                audit.getRepositoryId(),
                audit.getActorId(),
                audit.getAction(),
                audit.getTargetType(),
                audit.getTargetId(),
                audit.getTargetName(),
                audit.getTargetCourseCode(),
                parseJson(audit.getBeforeData()),
                parseJson(audit.getAfterData()),
                audit.getResult(),
                audit.getCreatedAt()
        );
    }

    private JsonNode parseJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("审计数据格式错误", exception);
        }
    }

    private ApiException validationError(String message) {
        return new ApiException(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_ERROR",
                message
        );
    }

    private record NormalizedQuery(
            Long repositoryId,
            String action,
            Long operatorId,
            LocalDateTime startTime,
            LocalDateTime endTime,
            int page,
            int size,
            long offset
    ) {
    }
}
