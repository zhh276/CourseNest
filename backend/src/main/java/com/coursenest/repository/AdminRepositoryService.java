package com.coursenest.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.audit.AuditAction;
import com.coursenest.audit.AuditService;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.content.RepositoryContentService;
import com.coursenest.content.dto.ContentResponse;
import com.coursenest.repository.dto.AdminBatchCreateRepositoriesRequest;
import com.coursenest.repository.dto.AdminRepositoryPageResponse;
import com.coursenest.repository.dto.AdminRepositoryResponse;
import com.coursenest.repository.dto.AdminRepositoryRow;
import com.coursenest.repository.dto.RepositoryResponse;
import com.coursenest.repository.dto.UpdateAdminRepositoryNameRequest;
import com.coursenest.repository.dto.UpdateCourseCodeRequest;
import com.coursenest.repository.entity.CourseRepository;
import com.coursenest.repository.mapper.CourseRepositoryMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 管理员公开课程集中治理服务。
 *
 * <p>所有查询和操作都只针对当前公开且未删除的仓库。控制器由
 * {@code /api/admin/**} 限制为管理员，本服务再次校验角色，避免绕过控制器直接调用。</p>
 */
@Service
public class AdminRepositoryService {

    private static final String ROLE_ADMIN = "ADMIN";
    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;
    private static final int MAX_KEYWORD_LENGTH = 128;

    private final CourseRepositoryMapper repositoryMapper;
    private final CourseRepositoryAccessService accessService;
    private final CourseRepositoryService repositoryService;
    private final RepositoryContentService contentService;
    private final AuditService auditService;

    public AdminRepositoryService(
            CourseRepositoryMapper repositoryMapper,
            CourseRepositoryAccessService accessService,
            CourseRepositoryService repositoryService,
            RepositoryContentService contentService,
            AuditService auditService
    ) {
        this.repositoryMapper = repositoryMapper;
        this.accessService = accessService;
        this.repositoryService = repositoryService;
        this.contentService = contentService;
        this.auditService = auditService;
    }

    @Transactional
    public List<RepositoryResponse> batchCreate(
            AdminBatchCreateRepositoriesRequest request,
            AuthenticatedUser currentUser
    ) {
        requireAdmin(currentUser);
        return repositoryService.batchCreateForAdmin(request, currentUser);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminRepositoryPageResponse list(
            String keyword,
            Integer page,
            Integer size,
            AuthenticatedUser currentUser
    ) {
        requireAdmin(currentUser);
        PageQuery pageQuery = normalizePage(keyword, page, size);
        long total = repositoryMapper.countPublicRepositories(pageQuery.keyword());
        List<AdminRepositoryResponse> records = repositoryMapper
                .selectPublicRepositories(
                        pageQuery.keyword(),
                        pageQuery.offset(),
                        pageQuery.size()
                )
                .stream()
                .map(this::toResponse)
                .toList();
        return AdminRepositoryPageResponse.of(
                records,
                total,
                pageQuery.page(),
                pageQuery.size()
        );
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminRepositoryResponse detail(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        requireAdmin(currentUser);
        return requirePublicDetail(repositoryId);
    }

    @Transactional
    public AdminRepositoryResponse updateName(
            Long repositoryId,
            UpdateAdminRepositoryNameRequest request,
            AuthenticatedUser currentUser
    ) {
        requireAdmin(currentUser);
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw validationError("name：仓库名称不能为空");
        }
        String name = request.name().trim();
        if (name.length() > 128) {
            throw validationError("name：仓库名称不能超过 128 个字符");
        }
        CourseRepository repository = accessService.requireNameManagerForUpdate(
                repositoryId,
                currentUser
        );
        if (Objects.equals(repository.getName(), name)) {
            return requirePublicDetail(repositoryId);
        }

        repositoryMapper.update(
                null,
                Wrappers.<CourseRepository>lambdaUpdate()
                        .eq(CourseRepository::getId, repositoryId)
                        .isNull(CourseRepository::getDeletedAt)
                        .set(CourseRepository::getName, name)
        );
        CourseRepository updated = accessService.requireReadable(
                repositoryId,
                currentUser.getId()
        );
        auditService.recordRepositoryAction(
                updated,
                currentUser.getId(),
                AuditAction.UPDATE_REPOSITORY,
                auditData("name", repository.getName()),
                auditData("name", updated.getName())
        );
        return requirePublicDetail(repositoryId);
    }

    @Transactional
    public AdminRepositoryResponse updateCourseCode(
            Long repositoryId,
            UpdateCourseCodeRequest request,
            AuthenticatedUser currentUser
    ) {
        requireAdmin(currentUser);
        repositoryService.updateCourseCode(repositoryId, request, currentUser);
        return requirePublicDetail(repositoryId);
    }

    @Transactional
    public void deleteRepository(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        requireAdmin(currentUser);
        repositoryService.delete(repositoryId, currentUser);
    }

    @Transactional(readOnly = true)
    public List<ContentResponse> listContents(
            Long repositoryId,
            String contentType,
            AuthenticatedUser currentUser
    ) {
        requireAdmin(currentUser);
        return contentService.list(repositoryId, contentType, currentUser);
    }

    @Transactional
    public void deleteContent(
            Long contentId,
            AuthenticatedUser currentUser
    ) {
        requireAdmin(currentUser);
        contentService.delete(contentId, currentUser);
    }

    private AdminRepositoryResponse requirePublicDetail(Long repositoryId) {
        AdminRepositoryRow row = repositoryMapper.selectPublicRepository(repositoryId);
        if (row == null) {
            throw repositoryNotFound();
        }
        return toResponse(row);
    }

    private PageQuery normalizePage(String keyword, Integer page, Integer size) {
        int normalizedPage = page == null ? DEFAULT_PAGE : page;
        int normalizedSize = size == null ? DEFAULT_SIZE : size;
        if (normalizedPage < 1) {
            throw validationError("page：必须大于等于 1");
        }
        if (normalizedSize < 1 || normalizedSize > MAX_SIZE) {
            throw validationError("size：必须在 1 到 100 之间");
        }

        String normalizedKeyword = keyword == null ? null : keyword.trim();
        if (normalizedKeyword != null && normalizedKeyword.isEmpty()) {
            normalizedKeyword = null;
        }
        if (normalizedKeyword != null
                && normalizedKeyword.length() > MAX_KEYWORD_LENGTH) {
            throw validationError("keyword：不能超过 128 个字符");
        }
        long offset = (long) (normalizedPage - 1) * normalizedSize;
        return new PageQuery(
                normalizedKeyword,
                normalizedPage,
                normalizedSize,
                offset
        );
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
                    "无权治理公开课程"
            );
        }
    }

    private AdminRepositoryResponse toResponse(AdminRepositoryRow row) {
        return new AdminRepositoryResponse(
                row.getId(),
                row.getOwnerId(),
                row.getOwnerUsername(),
                row.getCourseCode(),
                row.getName(),
                row.getDescription(),
                row.getVisibility(),
                row.getContentCount() == null ? 0L : row.getContentCount(),
                row.getCreatedAt(),
                row.getUpdatedAt()
        );
    }

    private Map<String, Object> auditData(Object... keysAndValues) {
        Map<String, Object> data = new LinkedHashMap<>();
        for (int index = 0; index < keysAndValues.length; index += 2) {
            data.put((String) keysAndValues[index], keysAndValues[index + 1]);
        }
        return data;
    }

    private ApiException repositoryNotFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND",
                "仓库不存在"
        );
    }

    private ApiException validationError(String message) {
        return new ApiException(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_ERROR",
                message
        );
    }

    private record PageQuery(
            String keyword,
            int page,
            int size,
            long offset
    ) {
    }
}
