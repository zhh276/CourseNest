package com.coursenest.content;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.audit.AuditAction;
import com.coursenest.audit.AuditService;
import com.coursenest.audit.AuditTargetType;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.content.dto.ContentResponse;
import com.coursenest.content.dto.CreateNoteRequest;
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
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 内容贡献服务（成员B）：笔记、文件上传下载、解析状态、软删除。
 *
 * <p>所有写操作都通过 ContentAccessService 做仓库级鉴权；AI 问答模块只读取
 * parse_status=SUCCESS 的内容切块，失败文件不会进入知识库。</p>
 */
@Service
public class ContentService {

    private static final String TYPE_FILE = "FILE";
    private static final String TYPE_NOTE = "NOTE";
    private static final String STATUS_PENDING = "PENDING";

    private final RepositoryContentMapper contentMapper;
    private final RepositoryFileMapper fileMapper;
    private final UserMapper userMapper;
    private final ContentAccessService access;
    private final FileStorageService storage;
    private final DocumentIndexService documentIndex;
    private final AuditService auditService;

    public ContentService(
            RepositoryContentMapper contentMapper,
            RepositoryFileMapper fileMapper,
            UserMapper userMapper,
            ContentAccessService access,
            FileStorageService storage,
            DocumentIndexService documentIndex,
            AuditService auditService
    ) {
        this.contentMapper = contentMapper;
        this.fileMapper = fileMapper;
        this.userMapper = userMapper;
        this.access = access;
        this.storage = storage;
        this.documentIndex = documentIndex;
        this.auditService = auditService;
    }

    /** 创建笔记：正文直接作为可检索文本，不需要解析。 */
    @Transactional
    public ContentResponse createNote(
            Long repositoryId,
            CreateNoteRequest request,
            AuthenticatedUser currentUser
    ) {
        CourseRepository repository = access.requireContributor(repositoryId, currentUser);
        RepositoryContent content = new RepositoryContent();
        content.setRepositoryId(repositoryId);
        content.setAuthorId(currentUser.getId());
        content.setContentType(TYPE_NOTE);
        content.setTitle(request.title().trim());
        content.setBodyText(request.bodyText().trim());
        content.setParseStatus(null);
        contentMapper.insert(content);

        auditService.recordContentAction(
                repositoryId, repository.getName(), repository.getCourseCode(),
                currentUser.getId(), AuditAction.CREATE_NOTE, AuditTargetType.NOTE,
                content.getId(), content.getTitle(), null,
                auditData("title", content.getTitle(), "bodyText", abbreviate(content.getBodyText()))
        );
        return toResponse(content, currentUser.getUsername(), null);
    }

    /**
     * 上传文件：先落盘建立 FILE 记录（PENDING），再解析切块；
     * 解析失败只把该文件标记为 FAILED 并记录原因，不中断请求。
     */
    @Transactional
    public ContentResponse uploadFile(
            Long repositoryId,
            MultipartFile file,
            AuthenticatedUser currentUser
    ) {
        CourseRepository repository = access.requireContributor(repositoryId, currentUser);
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "文件不能为空");
        }
        if (file.getSize() > FileStorageService.MAX_FILE_SIZE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_TOO_LARGE", "单文件不能超过 50MB");
        }
        String originalName = Objects.requireNonNullElse(file.getOriginalFilename(), "unnamed");

        RepositoryContent content = new RepositoryContent();
        content.setRepositoryId(repositoryId);
        content.setAuthorId(currentUser.getId());
        content.setContentType(TYPE_FILE);
        content.setTitle(originalName);
        content.setBodyText(null);
        content.setParseStatus(STATUS_PENDING);
        contentMapper.insert(content);

        RepositoryFile fileMeta = new RepositoryFile();
        fileMeta.setContentId(content.getId());
        fileMeta.setOriginalName(originalName);
        fileMeta.setMimeType(file.getContentType());
        fileMeta.setFileSize(file.getSize());
        try {
            String relativePath = storage.save(content.getId(), file);
            fileMeta.setStoragePath(relativePath);
            fileMapper.insert(fileMeta);
        } catch (IOException exception) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "FILE_SAVE_FAILED", "文件保存失败");
        }

        // 解析：使用已落盘的文件，状态与切块在同一事务内提交。
        Path storedFile = storage.resolve(fileMeta.getStoragePath());
        DocumentIndexService.IndexOutcome outcome =
                documentIndex.index(storedFile, originalName, content.getId());

        content.setParseStatus(outcome.status());
        content.setBodyText(outcome.message());
        contentMapper.updateById(content);

        auditService.recordContentAction(
                repositoryId, repository.getName(), repository.getCourseCode(),
                currentUser.getId(), AuditAction.UPLOAD_FILE, AuditTargetType.FILE,
                content.getId(), originalName, null,
                auditData("fileName", originalName, "fileSize", file.getSize(),
                        "parseStatus", outcome.status(), "chunkCount", outcome.chunkCount())
        );
        return toResponse(content, currentUser.getUsername(), fileMeta);
    }

    /** 列表：只返回未删除内容，公开仓库对所有人可见，私密仓库仅所有者可见。 */
    public List<ContentResponse> list(Long repositoryId, AuthenticatedUser currentUser) {
        access.requireReadable(repositoryId, currentUser);
        List<RepositoryContent> contents = contentMapper.selectList(
                Wrappers.<RepositoryContent>lambdaQuery()
                        .eq(RepositoryContent::getRepositoryId, repositoryId)
                        .isNull(RepositoryContent::getDeletedAt)
                        .orderByDesc(RepositoryContent::getCreatedAt)
                        .orderByDesc(RepositoryContent::getId)
        );
        return toResponses(contents);
    }

    /** 详情：带仓库鉴权，避免通过内容 ID 绕过仓库权限。 */
    public ContentResponse get(Long repositoryId, Long contentId, AuthenticatedUser currentUser) {
        access.requireReadable(repositoryId, currentUser);
        RepositoryContent content = requireContent(repositoryId, contentId);
        return toResponse(content, usernameOf(content.getAuthorId()),
                TYPE_FILE.equals(content.getContentType()) ? fileOf(contentId) : null);
    }

    /**
     * 修改笔记 / 文件展示信息：只允许作者本人；公开仓库转私密后原贡献者自动失去权限。
     */
    @Transactional
    public ContentResponse update(
            Long repositoryId,
            Long contentId,
            UpdateContentRequest request,
            AuthenticatedUser currentUser
    ) {
        RepositoryContent content = requireContent(repositoryId, contentId);
        CourseRepository repository = access.requireContentEditor(repositoryId, content, currentUser);
        String beforeTitle = content.getTitle();
        String beforeBody = content.getBodyText();

        content.setTitle(request.title().trim());
        content.setBodyText(request.bodyText() == null ? null : request.bodyText().trim());
        contentMapper.updateById(content);

        auditService.recordContentAction(
                repositoryId, repository.getName(), repository.getCourseCode(),
                currentUser.getId(), AuditAction.UPDATE_CONTENT,
                TYPE_FILE.equals(content.getContentType()) ? AuditTargetType.FILE : AuditTargetType.NOTE,
                content.getId(), content.getTitle(),
                auditData("title", beforeTitle, "bodyText", abbreviate(beforeBody)),
                auditData("title", content.getTitle(), "bodyText", abbreviate(content.getBodyText()))
        );
        return toResponse(content, currentUser.getUsername(),
                TYPE_FILE.equals(content.getContentType()) ? fileOf(contentId) : null);
    }

    /**
     * 软删除内容：公开仓库所有者或管理员，私密仓库仅所有者；普通贡献者无权删除。
     * 删除后内容不再出现在列表，也不再进入 AI 检索。
     */
    @Transactional
    public void delete(Long repositoryId, Long contentId, AuthenticatedUser currentUser) {
        RepositoryContent content = requireContent(repositoryId, contentId);
        CourseRepository repository = access.requireContentDeleter(repositoryId, currentUser);

        int updated = contentMapper.update(null,
                Wrappers.<RepositoryContent>lambdaUpdate()
                        .eq(RepositoryContent::getId, contentId)
                        .eq(RepositoryContent::getRepositoryId, repositoryId)
                        .isNull(RepositoryContent::getDeletedAt)
                        .set(RepositoryContent::getDeletedBy, currentUser.getId())
                        .setSql("deleted_at = CURRENT_TIMESTAMP"));
        if (updated != 1) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CONTENT_NOT_FOUND", "内容不存在");
        }
        documentIndex.deleteChunksOf(contentId);

        auditService.recordContentAction(
                repositoryId, repository.getName(), repository.getCourseCode(),
                currentUser.getId(), AuditAction.DELETE_CONTENT,
                TYPE_FILE.equals(content.getContentType()) ? AuditTargetType.FILE : AuditTargetType.NOTE,
                content.getId(), content.getTitle(),
                auditData("deleted", false, "title", content.getTitle()),
                auditData("deleted", true)
        );
    }

    /** 下载文件：先鉴权再返回绝对路径和原始文件名，由 Controller 读文件。 */
    public record FileDownload(Path path, String originalName, String mimeType) {}

    public FileDownload download(Long repositoryId, Long contentId, AuthenticatedUser currentUser) {
        access.requireReadable(repositoryId, currentUser);
        RepositoryContent content = requireContent(repositoryId, contentId);
        if (!TYPE_FILE.equals(content.getContentType())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NOT_A_FILE", "该内容不是文件");
        }
        RepositoryFile file = fileOf(contentId);
        if (file == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "文件不存在");
        }
        return new FileDownload(storage.resolve(file.getStoragePath()),
                file.getOriginalName(), file.getMimeType());
    }

    /** 重新解析：仅作者本人或仓库所有者可触发，用于扫描件 OCR 后重试等场景。 */
    @Transactional
    public ContentResponse reparse(Long repositoryId, Long contentId, AuthenticatedUser currentUser) {
        RepositoryContent content = requireContent(repositoryId, contentId);
        access.requireContentEditor(repositoryId, content, currentUser);
        if (!TYPE_FILE.equals(content.getContentType())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NOT_A_FILE", "只有文件可以重新解析");
        }
        RepositoryFile file = fileOf(contentId);
        if (file == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "文件不存在");
        }
        content.setParseStatus("PARSING");
        contentMapper.updateById(content);
        documentIndex.deleteChunksOf(contentId);
        DocumentIndexService.IndexOutcome outcome =
                documentIndex.index(storage.resolve(file.getStoragePath()), file.getOriginalName(), contentId);
        content.setParseStatus(outcome.status());
        content.setBodyText(outcome.message());
        contentMapper.updateById(content);
        return toResponse(content, currentUser.getUsername(), file);
    }

    // --------------------------------------------------------------- helpers

    private RepositoryContent requireContent(Long repositoryId, Long contentId) {
        RepositoryContent content = contentMapper.selectOne(
                Wrappers.<RepositoryContent>lambdaQuery()
                        .eq(RepositoryContent::getId, contentId)
                        .eq(RepositoryContent::getRepositoryId, repositoryId)
                        .isNull(RepositoryContent::getDeletedAt)
        );
        if (content == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CONTENT_NOT_FOUND", "内容不存在");
        }
        return content;
    }

    private RepositoryFile fileOf(Long contentId) {
        return fileMapper.selectById(contentId);
    }

    private String usernameOf(Long userId) {
        User user = userMapper.selectById(userId);
        return user == null ? null : user.getUsername();
    }

    private List<ContentResponse> toResponses(List<RepositoryContent> contents) {
        if (contents.isEmpty()) return List.of();
        Map<Long, User> users = loadUsers(contents.stream().map(RepositoryContent::getAuthorId).distinct().toList());
        List<RepositoryFile> files = fileMapper.selectByIds(
                contents.stream()
                        .filter(c -> TYPE_FILE.equals(c.getContentType()))
                        .map(RepositoryContent::getId).toList());
        Map<Long, RepositoryFile> fileMap = files.stream()
                .collect(Collectors.toMap(RepositoryFile::getContentId, Function.identity(), (a, b) -> a));
        List<ContentResponse> responses = new ArrayList<>();
        for (RepositoryContent content : contents) {
            User author = users.get(content.getAuthorId());
            responses.add(toResponse(content, author == null ? null : author.getUsername(),
                    fileMap.get(content.getId())));
        }
        return responses;
    }

    private Map<Long, User> loadUsers(List<Long> userIds) {
        if (userIds.isEmpty()) return Map.of();
        return userMapper.selectByIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
    }

    private ContentResponse toResponse(RepositoryContent content, String authorUsername, RepositoryFile file) {
        return new ContentResponse(
                content.getId(), content.getRepositoryId(), content.getAuthorId(), authorUsername,
                content.getContentType(), content.getTitle(), content.getBodyText(),
                content.getParseStatus(),
                file == null ? null : file.getOriginalName(),
                file == null ? null : file.getFileSize(),
                content.getCreatedAt(), content.getUpdatedAt()
        );
    }

    private Map<String, Object> auditData(Object... keysAndValues) {
        Map<String, Object> data = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            data.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return data;
    }

    private String abbreviate(String text) {
        if (text == null) return null;
        return text.length() <= 200 ? text : text.substring(0, 200) + "…";
    }
}
