package com.coursenest.content;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.audit.AuditAction;
import com.coursenest.audit.AuditService;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.content.dto.ContentResponse;
import com.coursenest.content.dto.FileUploadResult;
import com.coursenest.content.entity.RepositoryContent;
import com.coursenest.content.entity.RepositoryFile;
import com.coursenest.content.mapper.RepositoryContentMapper;
import com.coursenest.content.mapper.RepositoryFileMapper;
import com.coursenest.document.DocumentIndexService;
import com.coursenest.repository.entity.CourseRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 文件内容服务。
 *
 * <p>由成员 B 原 ContentService 中的文件能力适配而来。文件和内容权限统一复用
 * {@link ContentAccessService}，审计复用 {@link AuditService}，不再维护第二套内容 CRUD。</p>
 */
@Service
public class RepositoryFileService {

    private static final String TYPE_FILE = "FILE";
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_PARSING = "PARSING";
    public static final int MAX_FILES_PER_UPLOAD = 10;
    public static final long MAX_REPOSITORY_SIZE = 500L * 1024 * 1024;

    private final RepositoryContentMapper contentMapper;
    private final RepositoryFileMapper fileMapper;
    private final ContentAccessService accessService;
    private final FileStorageService storageService;
    private final DocumentIndexService documentIndexService;
    private final AuditService auditService;

    public RepositoryFileService(
            RepositoryContentMapper contentMapper,
            RepositoryFileMapper fileMapper,
            ContentAccessService accessService,
            FileStorageService storageService,
            DocumentIndexService documentIndexService,
            AuditService auditService
    ) {
        this.contentMapper = contentMapper;
        this.fileMapper = fileMapper;
        this.accessService = accessService;
        this.storageService = storageService;
        this.documentIndexService = documentIndexService;
        this.auditService = auditService;
    }

    @Transactional
    public ContentResponse upload(
            Long repositoryId,
            MultipartFile file,
            AuthenticatedUser currentUser
    ) {
        CourseRepository repository = accessService.requireContributorForCreate(
                repositoryId,
                currentUser
        );
        validateFile(file);
        ensureRepositoryCapacity(repositoryId, file.getSize());
        return persistUpload(repository, file, currentUser);
    }

    @Transactional
    public List<FileUploadResult> uploadBatch(
            Long repositoryId,
            List<MultipartFile> files,
            AuthenticatedUser currentUser
    ) {
        CourseRepository repository = accessService.requireContributorForCreate(
                repositoryId,
                currentUser
        );
        if (files == null || files.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "EMPTY_FILE",
                    "请选择要上传的文件"
            );
        }
        if (files.size() > MAX_FILES_PER_UPLOAD) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "TOO_MANY_FILES",
                    "单次最多上传 10 个文件"
            );
        }

        long acceptedSize = files.stream()
                .filter(Objects::nonNull)
                .mapToLong(MultipartFile::getSize)
                .filter(size -> size > 0 && size <= FileStorageService.MAX_FILE_SIZE)
                .sum();
        ensureRepositoryCapacity(repositoryId, acceptedSize);

        List<FileUploadResult> results = new ArrayList<>(files.size());
        for (int index = 0; index < files.size(); index++) {
            MultipartFile file = files.get(index);
            try {
                validateFile(file);
                results.add(FileUploadResult.success(
                        index,
                        persistUpload(repository, file, currentUser)
                ));
            } catch (ApiException exception) {
                results.add(FileUploadResult.failure(
                        index,
                        exception.getMessage()
                ));
            }
        }
        return results;
    }

    private ContentResponse persistUpload(
            CourseRepository repository,
            MultipartFile file,
            AuthenticatedUser currentUser
    ) {
        String originalName = Objects.requireNonNullElse(
                file.getOriginalFilename(),
                "unnamed"
        );

        LocalDateTime now = LocalDateTime.now();
        RepositoryContent content = new RepositoryContent();
        content.setRepositoryId(repository.getId());
        content.setAuthorId(currentUser.getId());
        content.setContentType(TYPE_FILE);
        content.setTitle(originalName);
        content.setParseStatus(STATUS_PENDING);
        content.setCreatedAt(now);
        content.setUpdatedAt(now);
        contentMapper.insert(content);

        RepositoryFile fileMeta = new RepositoryFile();
        fileMeta.setContentId(content.getId());
        fileMeta.setOriginalName(originalName);
        fileMeta.setMimeType(file.getContentType());
        fileMeta.setFileSize(file.getSize());

        String storedPath = null;
        try {
            storedPath = storageService.save(content.getId(), file);
            fileMeta.setStoragePath(storedPath);
            fileMapper.insert(fileMeta);

            DocumentIndexService.IndexOutcome outcome = documentIndexService.index(
                    storageService.resolve(storedPath),
                    originalName,
                    content.getId()
            );
            content.setParseStatus(outcome.status());
            content.setBodyText(outcome.bodyText());
            content.setUpdatedAt(LocalDateTime.now());
            contentMapper.updateById(content);

            auditService.recordContentAction(
                    repository,
                    content,
                    currentUser.getId(),
                    AuditAction.CREATE_CONTENT,
                    null,
                    auditData(
                            "contentType", TYPE_FILE,
                            "title", originalName,
                            "originalName", originalName,
                            "fileSize", file.getSize(),
                            "parseStatus", outcome.status(),
                            "chunkCount", outcome.chunkCount()
                    )
            );
        } catch (IOException exception) {
            storageService.deleteQuietly(storedPath);
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "FILE_SAVE_FAILED",
                    "文件保存失败"
            );
        } catch (RuntimeException exception) {
            storageService.deleteQuietly(storedPath);
            throw exception;
        }
        return toResponse(content, currentUser.getUsername(), fileMeta);
    }

    public FileDownload download(
            Long repositoryId,
            Long contentId,
            AuthenticatedUser currentUser
    ) {
        accessService.requireReadableRepository(repositoryId, currentUser.getId());
        RepositoryContent content = requireContentInRepository(repositoryId, contentId);
        if (!TYPE_FILE.equals(content.getContentType())) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "NOT_A_FILE",
                    "该内容不是文件"
            );
        }
        RepositoryFile file = fileMapper.selectById(contentId);
        if (file == null) {
            throw fileNotFound();
        }
        Path path;
        try {
            path = storageService.resolve(file.getStoragePath());
        } catch (IllegalStateException exception) {
            throw fileNotFound();
        }
        return new FileDownload(
                path,
                file.getOriginalName(),
                file.getMimeType()
        );
    }

    @Transactional
    public ContentResponse reparse(
            Long repositoryId,
            Long contentId,
            AuthenticatedUser currentUser
    ) {
        ContentAccessService.ContentWriteContext context =
                accessService.requireEditableForUpdate(contentId, currentUser);
        RepositoryContent content = context.content();
        if (!Objects.equals(content.getRepositoryId(), repositoryId)) {
            throw contentNotFound();
        }
        if (!TYPE_FILE.equals(content.getContentType())) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "NOT_A_FILE",
                    "只有文件可以重新解析"
            );
        }
        RepositoryFile file = fileMapper.selectById(contentId);
        if (file == null) {
            throw fileNotFound();
        }

        Path storedFile;
        try {
            storedFile = storageService.resolve(file.getStoragePath());
        } catch (IllegalStateException exception) {
            throw fileNotFound();
        }

        String previousStatus = content.getParseStatus();
        String previousMessage = content.getBodyText();
        content.setParseStatus(STATUS_PARSING);
        content.setBodyText(null);
        content.setUpdatedAt(LocalDateTime.now());
        contentMapper.updateById(content);
        documentIndexService.deleteChunksOf(contentId);

        DocumentIndexService.IndexOutcome outcome = documentIndexService.index(
                storedFile,
                file.getOriginalName(),
                contentId
        );
        content.setParseStatus(outcome.status());
        content.setBodyText(outcome.message());
        content.setUpdatedAt(LocalDateTime.now());
        contentMapper.updateById(content);

        auditService.recordContentAction(
                context.repository(),
                content,
                currentUser.getId(),
                AuditAction.UPDATE_CONTENT,
                auditData(
                        "parseStatus", previousStatus,
                        "bodyText", previousMessage
                ),
                auditData(
                        "parseStatus", outcome.status(),
                        "chunkCount", outcome.chunkCount()
                )
        );
        return toResponse(content, currentUser.getUsername(), file);
    }

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "EMPTY_FILE",
                    "文件不能为空"
            );
        }
        if (file.getSize() > FileStorageService.MAX_FILE_SIZE) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "FILE_TOO_LARGE",
                    "单文件不能超过 50MB"
            );
        }
    }

    private void ensureRepositoryCapacity(
            Long repositoryId,
            long additionalSize
    ) {
        long usedSize = fileMapper.sumActiveFileSizeByRepositoryId(repositoryId);
        if (usedSize > MAX_REPOSITORY_SIZE - additionalSize) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "REPOSITORY_STORAGE_LIMIT_EXCEEDED",
                    "单仓库文件总大小不能超过 500MB"
            );
        }
    }

    private RepositoryContent requireContentInRepository(
            Long repositoryId,
            Long contentId
    ) {
        RepositoryContent content = contentMapper.selectOne(
                Wrappers.<RepositoryContent>lambdaQuery()
                        .eq(RepositoryContent::getId, contentId)
                        .eq(RepositoryContent::getRepositoryId, repositoryId)
                        .isNull(RepositoryContent::getDeletedAt)
        );
        if (content == null) {
            throw contentNotFound();
        }
        return content;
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

    private Map<String, Object> auditData(Object... keysAndValues) {
        Map<String, Object> data = new LinkedHashMap<>();
        for (int index = 0; index < keysAndValues.length; index += 2) {
            data.put((String) keysAndValues[index], keysAndValues[index + 1]);
        }
        return data;
    }

    private ApiException contentNotFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "CONTENT_NOT_FOUND",
                "内容不存在"
        );
    }

    private ApiException fileNotFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "FILE_NOT_FOUND",
                "文件不存在"
        );
    }

    public record FileDownload(
            Path path,
            String originalName,
            String mimeType
    ) {
    }
}
