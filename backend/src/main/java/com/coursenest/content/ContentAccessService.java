package com.coursenest.content;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.content.entity.RepositoryContent;
import com.coursenest.repository.CourseRepositoryAccessService;
import com.coursenest.repository.entity.CourseRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * 内容贡献的权限入口（成员B）。
 *
 * <p>严格遵循 doc/permissions.md 的权限矩阵，并把「私密仓库不存在 / 无权访问」
 * 统一成 404，避免泄露存在性。判定顺序与 CourseRepositoryAccessService 保持一致：
 * 先确认仓库可读，再判断具体动作的额外约束。</p>
 */
@Service
public class ContentAccessService {

    private static final String VISIBILITY_PUBLIC = "PUBLIC";
    private static final String ROLE_ADMIN = "ADMIN";

    private final CourseRepositoryAccessService repositoryAccess;

    public ContentAccessService(CourseRepositoryAccessService repositoryAccess) {
        this.repositoryAccess = repositoryAccess;
    }

    /** 读取内容：公开仓库所有登录用户可读，私密仓库仅所有者。 */
    public CourseRepository requireReadable(Long repositoryId, AuthenticatedUser currentUser) {
        return repositoryAccess.requireReadable(repositoryId, currentUser.getId());
    }

    /**
     * 贡献内容（上传文件、新建笔记）：公开仓库所有登录用户可写，私密仓库仅所有者。
     */
    public CourseRepository requireContributor(Long repositoryId, AuthenticatedUser currentUser) {
        CourseRepository repository = repositoryAccess.requireReadable(repositoryId, currentUser.getId());
        if (isOwner(repository, currentUser) || isPublic(repository)) {
            return repository;
        }
        throw forbidden();
    }

    /**
     * 修改自己的贡献：仅内容作者本人；同时要求对仓库仍具备读权限。
     * 公开仓库被转为私密后，原贡献者即使曾是该内容作者也失去访问权限。
     */
    public CourseRepository requireContentEditor(
            Long repositoryId,
            RepositoryContent content,
            AuthenticatedUser currentUser
    ) {
        CourseRepository repository = repositoryAccess.requireReadable(repositoryId, currentUser.getId());
        if (!Objects.equals(content.getAuthorId(), currentUser.getId())) {
            throw forbidden();
        }
        return repository;
    }

    /**
     * 删除仓库内容：公开仓库的所有者或管理员；私密仓库只有所有者。
     * 普通贡献者不能删除任何内容（含自己上传的）。
     */
    public CourseRepository requireContentDeleter(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        CourseRepository repository = repositoryAccess.requireReadable(repositoryId, currentUser.getId());
        if (isOwner(repository, currentUser)) {
            return repository;
        }
        if (isPublic(repository) && isAdmin(currentUser)) {
            return repository;
        }
        // 私密仓库非所有者在上述 requireReadable 已返回 404；这里只处理公开仓库越权。
        throw forbidden();
    }

    /** 判断是否可删除内容，用于列表接口给前端展示按钮，不改变实际鉴权结果。 */
    public boolean canDelete(Long repositoryId, AuthenticatedUser currentUser) {
        try {
            requireContentDeleter(repositoryId, currentUser);
            return true;
        } catch (ApiException exception) {
            return false;
        }
    }

    private boolean isOwner(CourseRepository repository, AuthenticatedUser user) {
        return user != null && Objects.equals(repository.getOwnerId(), user.getId());
    }

    private boolean isPublic(CourseRepository repository) {
        return VISIBILITY_PUBLIC.equals(repository.getVisibility());
    }

    private boolean isAdmin(AuthenticatedUser user) {
        return user != null && ROLE_ADMIN.equals(user.getRole());
    }

    private ApiException forbidden() {
        return new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "无权操作该内容");
    }
}
