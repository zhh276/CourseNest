package com.coursenest.content;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.api.ApiResponse;
import com.coursenest.content.dto.ContentResponse;
import com.coursenest.content.dto.FileUploadResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

@Tag(name = "仓库文件")
@RestController
@RequestMapping("/api/repositories/{repositoryId}/contents")
public class RepositoryFileController {

    private final RepositoryFileService fileService;

    public RepositoryFileController(RepositoryFileService fileService) {
        this.fileService = fileService;
    }

    @Operation(summary = "上传资料文件")
    @PostMapping(value = "/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ContentResponse> upload(
            @PathVariable Long repositoryId,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                fileService.upload(repositoryId, file, currentUser)
        );
    }

    @Operation(summary = "批量上传资料文件（单次最多 10 个）")
    @PostMapping(
            value = "/files/batch",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ApiResponse<List<FileUploadResult>> uploadBatch(
            @PathVariable Long repositoryId,
            @RequestParam("files") List<MultipartFile> files,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                fileService.uploadBatch(repositoryId, files, currentUser)
        );
    }

    @Operation(summary = "下载资料文件")
    @GetMapping("/{contentId}/download")
    public ResponseEntity<Resource> download(
            @PathVariable Long repositoryId,
            @PathVariable Long contentId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        RepositoryFileService.FileDownload download = fileService.download(
                repositoryId,
                contentId,
                currentUser
        );
        MediaType mediaType = parseMediaType(download.mimeType());
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(download.originalName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(new FileSystemResource(download.path()));
    }

    @Operation(summary = "重新解析资料文件")
    @PostMapping("/{contentId}/reparse")
    public ApiResponse<ContentResponse> reparse(
            @PathVariable Long repositoryId,
            @PathVariable Long contentId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                fileService.reparse(repositoryId, contentId, currentUser)
        );
    }

    private MediaType parseMediaType(String mimeType) {
        if (mimeType == null || mimeType.isBlank()) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        try {
            return MediaType.parseMediaType(mimeType);
        } catch (IllegalArgumentException exception) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}
