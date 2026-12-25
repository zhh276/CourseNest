package com.coursenest.content;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.audit.AuditAction;
import com.coursenest.audit.AuditService;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.content.dto.ContentResponse;
import com.coursenest.content.dto.CreateContentRequest;
import com.coursenest.content.dto.UpdateContentRequest;
import com.coursenest.content.entity.RepositoryContent;
import com.coursenest.content.entity.RepositoryFile;
import com.coursenest.content.mapper.RepositoryContentMapper;
import com.coursenest.content.mapper.RepositoryFileMapper;
import com.coursenest.document.DocumentIndexService;
import com.coursenest.repository.entity.CourseRepository;
import com.coursenest.user.entity.User;
import com.coursenest.user.mapper.UserMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 仓库内容业务服务。
 *
 * <p>负责内容查询、作者修改、软删除和内容审计。权限判断统一委托给
 * {@link ContentAccessService}，本类不自行推导角色和可见性规则。</p>
 */
@Service
public class RepositoryContentService {

    private final RepositoryContentMapper contentMapper;
    private final ContentAccessService accessService;
    private final UserMapper userMapper;
    private final AuditService auditService;
    private final RepositoryFileMapper fileMapper;
    private final DocumentIndexService documentIndexService;

    public RepositoryContentService(
            RepositoryContentMapper contentMapper,
            ContentAccessService accessService,
            UserMapper userMapper,
            AuditService auditService,
            RepositoryFileMapper fileMapper,
            DocumentIndexService documentIndexService
    ) {
        this.contentMapper = contentMapper;
        this.accessService = accessService;
        this.userMapper = userMapper;
        this.auditService = auditService;
        this.fileMapper = fileMapper;
        this.documentIndexService = documentIndexService;
    }

    /**
     * 投稿笔记或问题。
     *
     * <p>作者 ID 只取当前登录会话；内容写入与创建审计处于同一事务。</p>
     */
    @Transactional
    public ContentResponse create(
            Long repositoryId,
            CreateContentRequest request,
            AuthenticatedUser currentUser
    ) {
        ContentType contentType = ContentType.tryParse(request.contentType());
        if (contentType == null || !contentType.isAuthorEditable()) {
            throw invalidContentType();
        }
        CourseRepository repository = accessService.requireContributorForCreate(
                repositoryId,
                currentUser
        );

        LocalDateTime now = LocalDateTime.now();
        RepositoryContent content = new RepositoryContent();
        content.setRepositoryId(repository.getId());
        content.setAuthorId(currentUser.getId());
        content.setContentType(contentType.name());
        content.setTitle(request.title().trim());
        content.setBodyText(normalizeBody(request.bodyText()));
        content.setCreatedAt(now);
        content.setUpdatedAt(now);
        contentMapper.insert(content);

        auditService.recordContentAction(
                repository,
                content,
                currentUser.getId(),
                AuditAction.CREATE_CONTENT,
                null,
                auditData(
                        "contentType", content.getContentType(),
                        "title", content.getTitle(),
                        "bodyText", content.getBodyText()
                )
        );
        return toResponse(content, currentUser.getUsername(), null);
    }

    /**
     * 查询仓库内容。
     *
     * <p>仓库权限在查询前校验，软删除条件直接加入数据库查询，而不是查询后再过滤。</p>
     */
    public List<ContentResponse> list(
            Long repositoryId,
            String rawContentType,
            AuthenticatedUser currentUser
    ) {
        accessService.requireReadableRepository(repositoryId, currentUser.getId());
        ContentType filterType = parseOptionalType(rawContentType);

        LambdaQueryWrapper<RepositoryContent> query = Wrappers.<RepositoryContent>lambdaQuery()
                .eq(RepositoryContent::getRepositoryId, repositoryId)
                .isNull(RepositoryContent::getDeletedAt);
        if (filterType != null) {
            query.eq(RepositoryContent::getContentType, filterType.name());
        }
        query.orderByDesc(RepositoryContent::getUpdatedAt)
                .orderByDesc(RepositoryContent::getId);

        List<RepositoryContent> contents = contentMapper.selectList(query);
        Map<Long, User> authors = loadAuthors(contents);
        Map<Long, RepositoryFile> files = loadFiles(contents);
        return contents.stream()
                .map(content -> toResponse(
                        content,
                        findAuthorUsername(authors, content.getAuthorId()),
                        files.get(content.getId())
                ))
                .toList();
    }

    public ContentResponse detail(Long contentId, AuthenticatedUser currentUser) {
        RepositoryContent content = accessService.requireReadableContent(
                contentId,
                currentUser.getId()
        );
        User author = userMapper.selectById(content.getAuthorId());
        String authorUsername = author == null ? null : author.getUsername();
        return toResponse(content, authorUsername, fileOf(content));
    }

    /**
     * 修改自己提交的内容。
     *
     * <p>无实际变化时直接返回，不写审计；有变化时业务更新与修改前、后审计同事务提交。</p>
     */
    @Transactional
    public ContentResponse update(
            Long contentId,
            UpdateContentRequest request,
            AuthenticatedUser currentUser
    ) {
        ContentAccessService.ContentWriteContext context =
                accessService.requireEditableForUpdate(contentId, currentUser);
        RepositoryContent content = context.content();

        String previousTitle = content.getTitle();
        String previousBody = content.getBodyText();
        String title = request.title().trim();
        String bodyText = resolveUpdatedBody(content, request.bodyText());
        boolean changed = !Objects.equals(title, previousTitle)
                || !Objects.equals(bodyText, previousBody);
        if (!changed) {
            User author = userMapper.selectById(content.getAuthorId());
            String authorUsername = author == null ? null : author.getUsername();
            return toResponse(content, authorUsername, fileOf(content));
        }

        LocalDateTime now = LocalDateTime.now();
        int updatedRows = contentMapper.update(
                null,
                Wrappers.<RepositoryContent>lambdaUpdate()
                        .eq(RepositoryContent::getId, content.getId())
                        .isNull(RepositoryContent::getDeletedAt)
                        .set(RepositoryContent::getTitle, title)
                        .set(RepositoryContent::getBodyText, bodyText)
                        .set(RepositoryContent::getUpdatedAt, now)
        );
        if (updatedRows != 1) {
            throw contentNotFound();
        }

        content.setTitle(title);
        content.setBodyText(bodyText);
        content.setUpdatedAt(now);
        auditService.recordContentAction(
                context.repository(),
                content,
                currentUser.getId(),
                AuditAction.UPDATE_CONTENT,
                auditData(
                        "title", previousTitle,
                        "bodyText", previousBody
                ),
                auditData(
                        "title", title,
                        "bodyText", bodyText
                )
        );
        return toResponse(content, currentUser.getUsername(), fileOf(content));
    }

    /**
     * 软删除内容并保留历史数据。
     *
     * <p>只写入删除时间和删除人；删除后所有普通查询自动排除该内容。</p>
     */
    @Transactional
    public void delete(Long contentId, AuthenticatedUser currentUser) {
        ContentAccessService.ContentWriteContext context =
                accessService.requireDeletableForUpdate(contentId, currentUser);
        RepositoryContent content = context.content();

        int updatedRows = contentMapper.update(
                null,
                Wrappers.<RepositoryContent>lambdaUpdate()
                        .eq(RepositoryContent::getId, content.getId())
                        .isNull(RepositoryContent::getDeletedAt)
                        .set(RepositoryContent::getDeletedBy, currentUser.getId())
                        .setSql("deleted_at = CURRENT_TIMESTAMP")
        );
        if (updatedRows != 1) {
            throw contentNotFound();
        }
        documentIndexService.deleteChunksOf(content.getId());

        auditService.recordContentAction(
                context.repository(),
                content,
                currentUser.getId(),
                AuditAction.DELETE_CONTENT,
                auditData(
                        "contentType", content.getContentType(),
                        "title", content.getTitle(),
                        "deleted", false
                ),
                auditData("deleted", true)
        );
    }

    private ContentType parseOptionalType(String rawContentType) {
        if (rawContentType == null || rawContentType.isBlank()) {
            return null;
        }
        ContentType contentType = ContentType.tryParse(rawContentType);
        if (contentType == null) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_CONTENT_TYPE",
                    "内容类型不合法"
            );
        }
        return contentType;
    }

    private String resolveUpdatedBody(RepositoryContent content, String requestedBody) {
        String normalizedBody = normalizeBody(requestedBody);
        ContentType contentType = ContentType.tryParse(content.getContentType());
        // 文件正文来自解析流程，内容接口只允许修改文件标题，避免作者伪造检索原文。
        if (contentType == ContentType.FILE && normalizedBody != null) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "FILE_BODY_NOT_EDITABLE",
                    "资料文件正文不能通过内容接口修改"
            );
        }
        return contentType == ContentType.FILE ? content.getBodyText() : normalizedBody;
    }

    private String normalizeBody(String bodyText) {
        if (bodyText == null || bodyText.isBlank()) {
            return null;
        }
        return bodyText.trim();
    }

    private Map<Long, User> loadAuthors(List<RepositoryContent> contents) {
        List<Long> authorIds = contents.stream()
                .map(RepositoryContent::getAuthorId)
                .distinct()
                .toList();
        if (authorIds.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectByIds(authorIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
    }

    private String findAuthorUsername(Map<Long, User> authors, Long authorId) {
        User author = authors.get(authorId);
        return author == null ? null : author.getUsername();
    }

    private Map<Long, RepositoryFile> loadFiles(List<RepositoryContent> contents) {
        List<Long> fileIds = contents.stream()
                .filter(content -> ContentType.FILE.name().equals(content.getContentType()))
                .map(RepositoryContent::getId)
                .toList();
        if (fileIds.isEmpty()) {
            return Map.of();
        }
        return fileMapper.selectByIds(fileIds).stream()
                .collect(Collectors.toMap(
                        RepositoryFile::getContentId,
                        Function.identity()
                ));
    }

    private RepositoryFile fileOf(RepositoryContent content) {
        if (!ContentType.FILE.name().equals(content.getContentType())) {
            return null;
        }
        return fileMapper.selectById(content.getId());
    }

    private Map<String, Object> auditData(Object... keysAndValues) {
        Map<String, Object> data = new LinkedHashMap<>();
        for (int index = 0; index < keysAndValues.length; index += 2) {
            data.put((String) keysAndValues[index], keysAndValues[index + 1]);
        }
        return data;
    }

    private ContentResponse toResponse(
            RepositoryContent content,
            String authorUsername,
            RepositoryFile file
    ) {
        return new ContentResponse(
                content.getId(),
                content.getRepositoryId(),
                content.getAuthorId(),
                authorUsername,
                content.getContentType(),
                content.getTitle(),
                content.getBodyText(),
                content.getParseStatus(),
                file == null ? null : file.getOriginalName(),
                file == null ? null : file.getFileSize(),
                content.getCreatedAt(),
                content.getUpdatedAt()
        );
    }

    private ApiException invalidContentType() {
        return new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_CONTENT_TYPE",
                "内容类型只能是 NOTE 或 QUESTION"
        );
    }

    private ApiException contentNotFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "CONTENT_NOT_FOUND",
                "内容不存在"
        );
    }
}
