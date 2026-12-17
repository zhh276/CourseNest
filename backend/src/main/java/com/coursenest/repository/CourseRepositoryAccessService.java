package com.coursenest.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.repository.entity.CourseRepository;
import com.coursenest.repository.mapper.CourseRepositoryMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * 课程仓库访问控制的统一入口。
 *
 * <p>权限判断必须遵守以下顺序，避免泄露私密仓库是否存在：</p>
 * <ol>
 *     <li>仓库不存在或已软删除：统一返回 404；</li>
 *     <li>私密仓库且当前用户不是所有者：统一返回 404；</li>
 *     <li>公开仓库存在，但当前用户没有对应操作权限：返回 403；</li>
 *     <li>权限满足后，将查询到的仓库返回给业务层继续处理。</li>
 * </ol>
 *
 * <p>{@code ForUpdate} 方法会锁定仓库行。调用方必须处于事务中，使权限判断和后续
 * 状态修改在同一个事务内完成，防止可见性、课程编号或删除状态发生并发竞争。</p>
 */
@Service
public class CourseRepositoryAccessService {

    private static final String VISIBILITY_PUBLIC = "PUBLIC";
    private static final String ROLE_ADMIN = "ADMIN";

    private final CourseRepositoryMapper repositoryMapper;

    public CourseRepositoryAccessService(CourseRepositoryMapper repositoryMapper) {
        this.repositoryMapper = repositoryMapper;
    }

    /**
     * 校验当前用户是否可以读取指定仓库。
     *
     * <p>公开仓库允许所有已登录用户读取；私密仓库仅允许所有者读取。
     * 私密仓库越权与不存在使用相同响应，防止通过状态码枚举仓库。</p>
     */
    public CourseRepository requireReadable(Long repositoryId, Long currentUserId) {
        CourseRepository repository = findActiveRepository(repositoryId, false);
        if (!canRead(repository, currentUserId)) {
            throw repositoryNotFound();
        }
        return repository;
    }

    /**
     * 以行锁方式校验当前用户是否可以读取指定仓库。
     *
     * <p>内容投稿等需要根据仓库可见性决定写权限的操作应使用该方法，使权限判断和后续写入
     * 处于同一事务，避免公开仓库转为私密的并发竞争。</p>
     */
    public CourseRepository requireReadableForUpdate(Long repositoryId, Long currentUserId) {
        CourseRepository repository = findActiveRepository(repositoryId, true);
        if (!canRead(repository, currentUserId)) {
            throw repositoryNotFound();
        }
        return repository;
    }

    /**
     * 判断仓库对指定用户是否可读。
     *
     * <p>该方法只做纯规则判断，不访问数据库；已删除仓库始终不可读。</p>
     */
    public boolean canRead(CourseRepository repository, Long currentUserId) {
        if (repository.getDeletedAt() != null) {
            return false;
        }
        return isPublic(repository)
                || Objects.equals(repository.getOwnerId(), currentUserId);
    }

    /**
     * 校验当前用户是否为仓库所有者，用于修改名称、简介和可见性。
     *
     * <p>管理员也不能调用所有者专属操作。公开仓库权限不足返回 403；
     * 私密仓库越权仍返回 404，避免泄露存在性。</p>
     */
    public CourseRepository requireOwner(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        return requireOwner(repositoryId, currentUser, false);
    }

    /**
     * 以行锁方式校验仓库所有者身份。
     *
     * <p>必须在事务中调用。锁住仓库后再修改可见性等字段，可以阻止并发权限变化。</p>
     */
    public CourseRepository requireOwnerForUpdate(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        return requireOwner(repositoryId, currentUser, true);
    }

    /**
     * 校验当前用户是否可以修改课程编号。
     *
     * <p>允许仓库所有者修改本人仓库；平台管理员只能修改公开仓库的课程编号。
     * 普通贡献者不能修改课程编号。</p>
     */
    public CourseRepository requireCourseCodeManager(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        return requireCourseCodeManager(repositoryId, currentUser, false);
    }

    /**
     * 以行锁方式校验课程编号修改权限。
     *
     * <p>必须在事务中调用。锁定公开仓库后，管理员修改编号不会与所有者切换为私密并发执行。</p>
     */
    public CourseRepository requireCourseCodeManagerForUpdate(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        return requireCourseCodeManager(repositoryId, currentUser, true);
    }

    /**
     * 校验当前用户是否可以修改仓库名称。
     *
     * <p>仓库所有者可以修改本人仓库；平台管理员只能修改公开仓库。简介和可见性仍属于
     * 所有者专属字段，由业务服务在锁定仓库后继续判断。</p>
     */
    public CourseRepository requireNameManagerForUpdate(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        return requireOwnerOrPublicAdmin(repositoryId, currentUser, true);
    }

    /**
     * 校验当前用户是否可以删除仓库。
     *
     * <p>仓库所有者可以删除本人仓库；平台管理员只能删除公开仓库。
     * 私密仓库的管理员越权访问统一返回 404。</p>
     */
    public CourseRepository requireRepositoryDelete(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        return requireRepositoryDelete(repositoryId, currentUser, false);
    }

    /**
     * 以行锁方式校验仓库删除权限。
     *
     * <p>必须在事务中调用，避免删除操作与课程编号修改、可见性切换发生并发冲突。</p>
     */
    public CourseRepository requireRepositoryDeleteForUpdate(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        return requireRepositoryDelete(repositoryId, currentUser, true);
    }

    private CourseRepository requireOwner(
            Long repositoryId,
            AuthenticatedUser currentUser,
            boolean forUpdate
    ) {
        CourseRepository repository = findActiveRepository(repositoryId, forUpdate);
        if (isOwner(repository, currentUser)) {
            return repository;
        }

        // 非所有者访问私密仓库时不能暴露仓库存在；公开仓库才返回权限不足。
        throw nonOwnerAccessDenied(repository);
    }

    private CourseRepository requireCourseCodeManager(
            Long repositoryId,
            AuthenticatedUser currentUser,
            boolean forUpdate
    ) {
        return requireOwnerOrPublicAdmin(repositoryId, currentUser, forUpdate);
    }

    private CourseRepository requireRepositoryDelete(
            Long repositoryId,
            AuthenticatedUser currentUser,
            boolean forUpdate
    ) {
        // 当前课程编号管理与删除的权限规则相同；拆成独立方法，便于以后分别调整。
        return requireOwnerOrPublicAdmin(repositoryId, currentUser, forUpdate);
    }

    /**
     * 统一实现“所有者，或公开仓库的管理员”规则。
     *
     * <p>查询仓库时就带上 {@code deleted_at IS NULL} 条件，因此已删除仓库不会参与判断。
     * 当需要行锁时，在同一个查询中加入 {@code FOR UPDATE}，由数据库保证并发安全。</p>
     */
    private CourseRepository requireOwnerOrPublicAdmin(
            Long repositoryId,
            AuthenticatedUser currentUser,
            boolean forUpdate
    ) {
        CourseRepository repository = findActiveRepository(repositoryId, forUpdate);
        if (isOwner(repository, currentUser)) {
            return repository;
        }
        if (isPublic(repository) && isAdmin(currentUser)) {
            return repository;
        }

        // 私密仓库对管理员和普通用户都表现为“不存在”，公开仓库返回 403。
        throw nonOwnerAccessDenied(repository);
    }

    /**
     * 查询未删除仓库。
     * @param forUpdate 为 true 时使用行锁，调用方必须在事务中执行
     */
    private CourseRepository findActiveRepository(Long repositoryId, boolean forUpdate) {
        var query = Wrappers.<CourseRepository>lambdaQuery()
                .eq(CourseRepository::getId, repositoryId)
                .isNull(CourseRepository::getDeletedAt);
        if (forUpdate) {
            query.last("FOR UPDATE");
        }

        CourseRepository repository = repositoryMapper.selectOne(query);
        if (repository == null) {
            throw repositoryNotFound();
        }
        return repository;
    }

    private boolean isOwner(CourseRepository repository, AuthenticatedUser currentUser) {
        return currentUser != null
                && Objects.equals(repository.getOwnerId(), currentUser.getId());
    }

    private boolean isPublic(CourseRepository repository) {
        return VISIBILITY_PUBLIC.equals(repository.getVisibility());
    }

    private boolean isAdmin(AuthenticatedUser currentUser) {
        return currentUser != null && ROLE_ADMIN.equals(currentUser.getRole());
    }

    /**
     * 非所有者执行受限操作时的统一拒绝策略。
     * <p>私密仓库返回 404 以隐藏存在性；公开仓库返回 403 表示已知资源但无权操作。</p>
     */
    private ApiException nonOwnerAccessDenied(CourseRepository repository) {
        if (!isPublic(repository)) {
            return repositoryNotFound();
        }
        return new ApiException(
                HttpStatus.FORBIDDEN,
                "FORBIDDEN",
                "无权操作该仓库"
        );
    }

    private ApiException repositoryNotFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND",
                "仓库不存在"
        );
    }
}
