package com.coursenest.content;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.api.ApiResponse;
import com.coursenest.content.dto.ContentResponse;
import com.coursenest.content.dto.CreateNoteRequest;
import com.coursenest.content.dto.UpdateContentRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

/**
 * 内容贡献接口（成员B）。
 *
 * <p>所有接口都以路径中的 repositoryId（内部仓库 ID）鉴权，绝不使用 courseCode；
 * 下载接口同样先鉴权再读文件，不暴露静态地址。</p>
 */
@Tag(name = "仓库内容贡献")
@RestController
@RequestMapping("/api/repositories/{repositoryId}/contents")
public class ContentController {

    private final ContentService contentService;

    public ContentController(ContentService contentService) {
        this.contentService = contentService;
    }

    @Operation(summary = "创建笔记")
    @PostMapping("/notes")
    public ApiResponse<ContentResponse> createNote(
            @PathVariable Long repositoryId,
            @Valid @RequestBody CreateNoteRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(contentService.createNote(repositoryId, request, currentUser));
    }

    @Operation(summary = "上传文件（PDF / DOCX / PPTX）")
    @PostMapping("/files")
    public ApiResponse<ContentResponse> uploadFile(
            @PathVariable Long repositoryId,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(contentService.uploadFile(repositoryId, file, currentUser));
    }

    @Operation(summary = "查询内容列表")
    @GetMapping
    public ApiResponse<List<ContentResponse>> list(
            @PathVariable Long repositoryId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(contentService.list(repositoryId, currentUser));
    }

    @Operation(summary = "查询内容详情")
    @GetMapping("/{contentId}")
    public ApiResponse<ContentResponse> detail(
            @PathVariable Long repositoryId,
            @PathVariable Long contentId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(contentService.get(repositoryId, contentId, currentUser));
    }

    @Operation(summary = "修改内容")
    @PatchMapping("/{contentId}")
    public ApiResponse<ContentResponse> update(
            @PathVariable Long repositoryId,
            @PathVariable Long contentId,
            @Valid @RequestBody UpdateContentRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(contentService.update(repositoryId, contentId, request, currentUser));
    }

    @Operation(summary = "删除内容（软删除）")
    @DeleteMapping("/{contentId}")
    public ApiResponse<Void> delete(
            @PathVariable Long repositoryId,
            @PathVariable Long contentId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        contentService.delete(repositoryId, contentId, currentUser);
        return ApiResponse.success(null);
    }

    @Operation(summary = "重新解析文件")
    @PostMapping("/{contentId}/reparse")
    public ApiResponse<ContentResponse> reparse(
            @PathVariable Long repositoryId,
            @PathVariable Long contentId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(contentService.reparse(repositoryId, contentId, currentUser));
    }

    @Operation(summary = "下载文件（需仓库鉴权）")
    @GetMapping("/{contentId}/download")
    public ResponseEntity<Resource> download(
            @PathVariable Long repositoryId,
            @PathVariable Long contentId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) throws IOException {
        ContentService.FileDownload download = contentService.download(repositoryId, contentId, currentUser);
        byte[] bytes = Files.readAllBytes(download.path());
        String mimeType = download.mimeType() == null
                ? MediaType.APPLICATION_OCTET_STREAM_VALUE : download.mimeType();
        String encodedName = java.net.URLEncoder.encode(download.originalName(), java.nio.charset.StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(mimeType))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + encodedName)
                .body(new ByteArrayResource(bytes));
    }
}
