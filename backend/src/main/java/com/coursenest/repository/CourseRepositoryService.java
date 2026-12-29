package com.coursenest.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.audit.AuditAction;
import com.coursenest.audit.AuditService;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.repository.dto.AdminBatchCreateRepositoriesRequest;
import com.coursenest.repository.dto.CreateRepositoryRequest;
import com.coursenest.repository.dto.RepositoryResponse;
import com.coursenest.repository.dto.UpdateCourseCodeRequest;
import com.coursenest.repository.dto.UpdateRepositoryRequest;
import com.coursenest.repository.entity.CourseRepository;
import com.coursenest.repository.mapper.CourseRepositoryMapper;
import com.coursenest.user.entity.User;
import com.coursenest.user.mapper.UserMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CourseRepositoryService {

    private final CourseRepositoryMapper repositoryMapper;      //仓库表
    private final CourseRepositoryAccessService accessService;  //权限入口
    private final UserMapper userMapper;
    private final AuditService auditService;

    public CourseRepositoryService(
            CourseRepositoryMapper repositoryMapper,
            CourseRepositoryAccessService accessService,
            UserMapper userMapper,
            AuditService auditService
    ) {
        this.repositoryMapper = repositoryMapper;
        this.accessService = accessService;
        this.userMapper = userMapper;
        this.auditService = auditService;
    }

    @Transactional
    public RepositoryResponse create(
            CreateRepositoryRequest request,
            AuthenticatedUser currentUser
    ) {
        if (!"STUDENT".equals(currentUser.getRole())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "无权创建课程仓库");
        }

        return createRepository(
                request.courseCode(),
                request.name(),
                request.description(),
                request.visibility(),
                currentUser
        );
    }

    @Transactional
    public List<RepositoryResponse> batchCreateForAdmin(
            AdminBatchCreateRepositoriesRequest request,
            AuthenticatedUser currentUser
    ) {
        if (!"ADMIN".equals(currentUser.getRole())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "无权批量创建课程仓库");
        }

        Set<String> batchCourseCodes = new HashSet<>();
        for (AdminBatchCreateRepositoriesRequest.Item item : request.repositories()) {
            String courseCodeKey = item.courseCode().trim().toUpperCase(Locale.ROOT);
            if (!batchCourseCodes.add(courseCodeKey)) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "COURSE_CODE_UNAVAILABLE",
                        "同一批次中课程编号重复：" + item.courseCode().trim()
                );
            }
        }

        List<RepositoryResponse> created = new ArrayList<>();
        for (AdminBatchCreateRepositoriesRequest.Item item : request.repositories()) {
            created.add(createRepository(
                    item.courseCode(),
                    item.name(),
                    item.description(),
                    "PUBLIC",
                    currentUser
            ));
        }
        return created;
    }

    private RepositoryResponse createRepository(
            String rawCourseCode,
            String rawName,
            String rawDescription,
            String visibility,
            AuthenticatedUser currentUser
    ) {
        String courseCode = rawCourseCode.trim();
        String courseCodeKey = courseCode.toUpperCase(Locale.ROOT);
        Long existingRepositories = repositoryMapper.selectCount(
                Wrappers.<CourseRepository>query()
                        .eq("active_course_code_key", courseCodeKey)
        );
        if (existingRepositories > 0) {
            throw courseCodeUnavailable();
        }

        CourseRepository repository = new CourseRepository();
        repository.setOwnerId(currentUser.getId());
        repository.setCourseCode(courseCode);
        repository.setName(rawName.trim());
        repository.setDescription(normalizeDescription(rawDescription));
        repository.setVisibility(visibility);

        try {
            repositoryMapper.insert(repository);
        } catch (DuplicateKeyException exception) {
            throw courseCodeUnavailable();
        }

        auditService.recordRepositoryAction(
                repository,
                currentUser.getId(),
                AuditAction.CREATE_REPOSITORY,
                null,
                auditData(
                        "name", repository.getName(),
                        "description", repository.getDescription(),
                        "courseCode", repository.getCourseCode(),
                        "visibility", repository.getVisibility()
                )
        );
        return toResponse(repository, currentUser.getUsername());
    }

    public List<RepositoryResponse> listAccessible(
            String keyword,
            AuthenticatedUser currentUser
    ) {
        String normalizedKeyword = keyword == null ? null : keyword.trim();

        List<CourseRepository> repositories = repositoryMapper.selectList(
                Wrappers.<CourseRepository>lambdaQuery()
                        .isNull(CourseRepository::getDeletedAt)
                        .and(wrapper -> wrapper
                                .eq(CourseRepository::getVisibility, "PUBLIC")
                                .or()
                                .eq(CourseRepository::getOwnerId, currentUser.getId()))
                        .and(normalizedKeyword != null && !normalizedKeyword.isEmpty(),
                                wrapper -> wrapper
                                        .like(CourseRepository::getName, normalizedKeyword)
                                        .or()
                                        .like(CourseRepository::getCourseCode, normalizedKeyword))
                        .orderByDesc(CourseRepository::getUpdatedAt)
                        .orderByDesc(CourseRepository::getId)
        );

        Map<Long, User> owners = loadOwners(repositories);
        return repositories.stream()
                .map(repository -> toResponse(
                        repository,
                        findOwnerUsername(owners, repository.getOwnerId())
                ))
                .toList();
    }

    public RepositoryResponse getAccessible(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        CourseRepository repository = accessService.requireReadable(
                repositoryId,
                currentUser.getId()
        );
        User owner = userMapper.selectById(repository.getOwnerId());
        String ownerUsername = owner == null ? null : owner.getUsername();
        return toResponse(repository, ownerUsername);
    }

    /**
     * 更新仓库名称、简介和可见性。
     *
     * <p>锁定仓库后判断权限：所有者可以修改全部字段；平台管理员只能修改公开仓库名称，
     * 不能借该接口修改简介或可见性。课程编号不在此接口中修改。</p>
     */
    @Transactional
    public RepositoryResponse update(
            Long repositoryId,
            UpdateRepositoryRequest request,
            AuthenticatedUser currentUser
    ) {
        CourseRepository repository = accessService.requireNameManagerForUpdate(
                repositoryId,
                currentUser
        );
        String name = request.name().trim();
        String description = normalizeDescription(request.description());
        boolean isOwner = Objects.equals(repository.getOwnerId(), currentUser.getId());
        boolean changesOwnerOnlyField = !Objects.equals(description, repository.getDescription())
                || !Objects.equals(request.visibility(), repository.getVisibility());
        if (!isOwner && changesOwnerOnlyField) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "FORBIDDEN",
                    "管理员只能修改公开仓库名称"
            );
        }

        // 使用显式 set，确保简介可以从非空值清空为数据库 NULL。
        repositoryMapper.update(
                null,
                Wrappers.<CourseRepository>lambdaUpdate()
                        .eq(CourseRepository::getId, repository.getId())
                        .isNull(CourseRepository::getDeletedAt)
                        .set(CourseRepository::getName, name)
                        .set(CourseRepository::getDescription, description)
                        .set(CourseRepository::getVisibility, request.visibility())
        );

        // 更新后仍通过统一权限查询回读，避免返回已删除或当前用户无权访问的数据。
        CourseRepository updated = accessService.requireReadable(
                repository.getId(),
                currentUser.getId()
        );

        if (!Objects.equals(repository.getName(), updated.getName())
                || !Objects.equals(repository.getDescription(), updated.getDescription())) {
            auditService.recordRepositoryAction(
                    updated,
                    currentUser.getId(),
                    AuditAction.UPDATE_REPOSITORY,
                    auditData(
                            "name", repository.getName(),
                            "description", repository.getDescription()
                    ),
                    auditData(
                            "name", updated.getName(),
                            "description", updated.getDescription()
                    )
            );
        }
        if (!Objects.equals(repository.getVisibility(), updated.getVisibility())) {
            auditService.recordRepositoryAction(
                    updated,
                    currentUser.getId(),
                    AuditAction.CHANGE_VISIBILITY,
                    auditData("visibility", repository.getVisibility()),
                    auditData("visibility", updated.getVisibility())
            );
        }
        User owner = userMapper.selectById(updated.getOwnerId());
        String ownerUsername = owner == null ? null : owner.getUsername();
        return toResponse(updated, ownerUsername);
    }

    /**
     * 修改仓库课程编号。
     *
     * <p>课程编号只用于展示与搜索，仓库关联始终使用不可变内部 ID。保存时保留用户输入大小写，
     * 查重时通过数据库生成的活动编号键忽略大小写和首尾空格；并发冲突由唯一索引最终兜底。</p>
     */
    @Transactional
    public RepositoryResponse updateCourseCode(
            Long repositoryId,
            UpdateCourseCodeRequest request,
            AuthenticatedUser currentUser
    ) {
        CourseRepository repository = accessService.requireCourseCodeManagerForUpdate(
                repositoryId,
                currentUser
        );
        String courseCode = request.courseCode().trim();
        String courseCodeKey = courseCode.toUpperCase(Locale.ROOT);
        String previousCourseCode = repository.getCourseCode();

        Long conflicts = repositoryMapper.selectCount(
                Wrappers.<CourseRepository>query()
                        .eq("active_course_code_key", courseCodeKey)
                        .ne("id", repository.getId())
        );
        if (conflicts > 0) {
            throw courseCodeUnavailable();
        }

        try {
            repositoryMapper.update(
                    null,
                    Wrappers.<CourseRepository>lambdaUpdate()
                            .eq(CourseRepository::getId, repository.getId())
                            .isNull(CourseRepository::getDeletedAt)
                            .set(CourseRepository::getCourseCode, courseCode)
            );
        } catch (DuplicateKeyException exception) {
            // 两个不同仓库同时改为同一编号时，由数据库唯一索引阻止后到达的更新。
            throw courseCodeUnavailable();
        }

        CourseRepository updated = accessService.requireReadable(
                repository.getId(),
                currentUser.getId()
        );
        User owner = userMapper.selectById(updated.getOwnerId());
        String ownerUsername = owner == null ? null : owner.getUsername();
        if (!Objects.equals(previousCourseCode, updated.getCourseCode())) {
            auditService.recordRepositoryAction(
                    updated,
                    currentUser.getId(),
                    AuditAction.CHANGE_COURSE_CODE,
                    auditData("courseCode", previousCourseCode),
                    auditData("courseCode", updated.getCourseCode())
            );
        }
        return toResponse(updated, ownerUsername);
    }

    /**
     * 软删除课程仓库。
     *
     * <p>只写入删除时间和删除人，保留仓库及其关联数据用于审计。删除后
     * {@code active_course_code_key} 自动变为 {@code NULL}，课程编号立即释放。
     * 所有权和管理员权限判断与删除写入处于同一事务，并由仓库行锁防止并发竞争。</p>
     */
    @Transactional
    public void delete(Long repositoryId, AuthenticatedUser currentUser) {
        CourseRepository repository = accessService.requireRepositoryDeleteForUpdate(
                repositoryId,
                currentUser
        );

        int updatedRows = repositoryMapper.update(
                null,
                Wrappers.<CourseRepository>lambdaUpdate()
                        .eq(CourseRepository::getId, repository.getId())
                        .isNull(CourseRepository::getDeletedAt)
                        .set(CourseRepository::getDeletedBy, currentUser.getId())
                        .setSql("deleted_at = CURRENT_TIMESTAMP")
        );
        if (updatedRows != 1) {
            throw new ApiException(
                    HttpStatus.NOT_FOUND,
                    "REPOSITORY_NOT_FOUND",
                    "仓库不存在"
            );
        }

        auditService.recordRepositoryAction(
                repository,
                currentUser.getId(),
                AuditAction.DELETE_REPOSITORY,
                auditData(
                        "name", repository.getName(),
                        "description", repository.getDescription(),
                        "courseCode", repository.getCourseCode(),
                        "visibility", repository.getVisibility(),
                        "deleted", false
                ),
                auditData("deleted", true)
        );
    }

    private Map<Long, User> loadOwners(List<CourseRepository> repositories) {
        List<Long> ownerIds = repositories.stream()
                .map(CourseRepository::getOwnerId)
                .distinct()
                .toList();
        if (ownerIds.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectByIds(ownerIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
    }

    private String findOwnerUsername(Map<Long, User> owners, Long ownerId) {
        User owner = owners.get(ownerId);
        return owner == null ? null : owner.getUsername();
    }

    private String normalizeDescription(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        return description.trim();
    }

    private Map<String, Object> auditData(Object... keysAndValues) {
        Map<String, Object> data = new LinkedHashMap<>();
        for (int index = 0; index < keysAndValues.length; index += 2) {
            data.put((String) keysAndValues[index], keysAndValues[index + 1]);
        }
        return data;
    }

    private RepositoryResponse toResponse(CourseRepository repository, String ownerUsername) {
        return new RepositoryResponse(
                repository.getId(),
                repository.getOwnerId(),
                ownerUsername,
                repository.getCourseCode(),
                repository.getName(),
                repository.getDescription(),
                repository.getVisibility(),
                repository.getCreatedAt(),
                repository.getUpdatedAt()
        );
    }

    private ApiException courseCodeUnavailable() {
        return new ApiException(
                HttpStatus.CONFLICT,
                "COURSE_CODE_UNAVAILABLE",
                "课程编号不可用"
        );
    }

}
