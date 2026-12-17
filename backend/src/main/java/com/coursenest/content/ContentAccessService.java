package com.coursenest.content;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.content.entity.RepositoryContent;
import com.coursenest.content.mapper.RepositoryContentMapper;
import com.coursenest.repository.CourseRepositoryAccessService;
import com.coursenest.repository.entity.CourseRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * 内容级权限的统一入口。
 *
 * <p>所有内容操作都先经过仓库访问控制，再结合内容作者身份判断。锁顺序固定为
 * “仓库行 -> 内容行”，与仓库可见性切换、仓库删除和内容删除保持一致。</p>
 */
@Service
public class ContentAccessService {

    private final CourseRepositoryAccessService repositoryAccessService;
    private final RepositoryContentMapper contentMapper;

    public ContentAccessService(
            CourseRepositoryAccessService repositoryAccessService,
            RepositoryContentMapper contentMapper
    ) {
        this.repositoryAccessService = repositoryAccessService;
        this.contentMapper = contentMapper;
    }

    /**
     * 投稿前锁定仓库并校验贡献权限。
     *
     * <p>可读范围与可贡献范围一致：公开仓库允许登录用户，私密仓库仅所有者。</p>
     */
    public CourseRepository requireContributorForCreate(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        return repositoryAccessService.requireReadableForUpdate(
                repositoryId,
                currentUser.getId()
        );
    }

    public CourseRepository requireReadableRepository(
            Long repositoryId,
            Long currentUserId
    ) {
        return repositoryAccessService.requireReadable(repositoryId, currentUserId);
    }

    /**
     * 校验内容可读。
     *
     * <p>内容不存在、已软删除或所属仓库对当前用户不可读时，统一返回
     * {@code CONTENT_NOT_FOUND}，不暴露内容所属私密仓库是否存在。</p>
     */
    public RepositoryContent requireReadableContent(
            Long contentId,
            Long currentUserId
    ) {
        RepositoryContent content = findActiveContent(contentId, false);
        if (content == null) {
            throw contentNotFound();
        }
        try {
            repositoryAccessService.requireReadable(
                    content.getRepositoryId(),
                    currentUserId
            );
        } catch (ApiException exception) {
            if (exception.getStatus() == HttpStatus.NOT_FOUND) {
                throw contentNotFound();
            }
            throw exception;
        }
        return content;
    }

    /**
     * 修改前校验作者身份。
     *
     * <p>固定按“仓库行锁 -> 内容行锁”的顺序复核，防止公开转私密期间继续修改内容。
     * 无仓库访问权返回 404；仓库可读但不是作者返回 403。</p>
     */
    public ContentWriteContext requireEditableForUpdate(
            Long contentId,
            AuthenticatedUser currentUser
    ) {
        RepositoryContent snapshot = requireExistingActiveContent(contentId);
        CourseRepository repository;
        try {
            repository = repositoryAccessService.requireReadableForUpdate(
                    snapshot.getRepositoryId(),
                    currentUser.getId()
            );
        } catch (ApiException exception) {
            if (exception.getStatus() == HttpStatus.NOT_FOUND) {
                throw contentNotFound();
            }
            throw exception;
        }

        RepositoryContent content = findActiveContent(contentId, true);
        if (content == null) {
            throw contentNotFound();
        }
        if (!Objects.equals(content.getAuthorId(), currentUser.getId())) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "FORBIDDEN",
                    "只能修改自己提交的内容"
            );
        }
        return new ContentWriteContext(repository, content);
    }

    /**
     * 删除前复用仓库删除权限：所有者可删本人仓库内容，管理员只能删公开仓库内容。
     */
    public ContentWriteContext requireDeletableForUpdate(
            Long contentId,
            AuthenticatedUser currentUser
    ) {
        RepositoryContent snapshot = requireExistingActiveContent(contentId);
        CourseRepository repository;
        try {
            repository = repositoryAccessService.requireRepositoryDeleteForUpdate(
                    snapshot.getRepositoryId(),
                    currentUser
            );
        } catch (ApiException exception) {
            if (exception.getStatus() == HttpStatus.NOT_FOUND) {
                throw contentNotFound();
            }
            if (exception.getStatus() == HttpStatus.FORBIDDEN) {
                throw new ApiException(
                        HttpStatus.FORBIDDEN,
                        "FORBIDDEN",
                        "无权删除该内容"
                );
            }
            throw exception;
        }

        RepositoryContent content = findActiveContent(contentId, true);
        if (content == null) {
            throw contentNotFound();
        }
        return new ContentWriteContext(repository, content);
    }

    private RepositoryContent requireExistingActiveContent(Long contentId) {
        RepositoryContent content = findActiveContent(contentId, false);
        if (content == null) {
            throw contentNotFound();
        }
        return content;
    }

    private RepositoryContent findActiveContent(Long contentId, boolean forUpdate) {
        var query = Wrappers.<RepositoryContent>lambdaQuery()
                .eq(RepositoryContent::getId, contentId)
                .isNull(RepositoryContent::getDeletedAt);
        if (forUpdate) {
            // 写操作先锁仓库再锁内容，使权限判断与状态修改处于同一事务。
            query.last("FOR UPDATE");
        }
        return contentMapper.selectOne(query);
    }

    private ApiException contentNotFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "CONTENT_NOT_FOUND",
                "内容不存在"
        );
    }

    public record ContentWriteContext(
            CourseRepository repository,
            RepositoryContent content
    ) {
    }
}
