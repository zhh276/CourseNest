package com.coursenest.content;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/**
 * 本地文件存储（成员B）。
 *
 * <p>不暴露静态文件地址，下载一律走带鉴权的接口，由 Controller 用
 * filesystemPath 读取后返回，避免绕过仓库权限。文件名只保留原始名用于展示，
 * 实际落盘用 contentId + UUID，防止路径穿越和同名覆盖。</p>
 */
@Service
public class FileStorageService {

    /** 演示版单文件上限 50MB。 */
    public static final long MAX_FILE_SIZE = 50L * 1024 * 1024;

    private final Path root;

    public FileStorageService(@Value("${coursenest.storage.root:./data/uploads}") String rootPath) {
        this.root = Path.of(rootPath).toAbsolutePath().normalize();
    }

    /** 保存文件并返回相对于 root 的相对路径（写入数据库）。 */
    public String save(Long contentId, MultipartFile file) throws IOException {
        Files.createDirectories(root);
        String extension = extensionOf(file.getOriginalFilename());
        String storedName = contentId + "-" + UUID.randomUUID().toString().replace("-", "") + extension;
        Path target = root.resolve(storedName).normalize();
        if (!target.startsWith(root)) {
            throw new IOException("非法的文件路径");
        }
        try (var input = file.getInputStream()) {
            Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return storedName;
    }

    /** 根据相对路径取绝对路径；路径越界直接拒绝。 */
    public Path resolve(String relativePath) {
        Path target = root.resolve(relativePath).normalize();
        if (!target.startsWith(root) || !Files.isRegularFile(target)) {
            throw new IllegalStateException("文件不存在或路径非法");
        }
        return target;
    }

    public void deleteQuietly(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) return;
        try {
            Files.deleteIfExists(resolve(relativePath));
        } catch (Exception ignored) {
            // 清理失败不影响主流程，文件由运维定期回收。
        }
    }

    private static String extensionOf(String originalName) {
        if (originalName == null) return "";
        int dot = originalName.lastIndexOf('.');
        if (dot < 0 || dot == originalName.length() - 1) return "";
        String extension = originalName.substring(dot).toLowerCase(java.util.Locale.ROOT);
        return extension.matches("\\.[a-z0-9]{1,10}") ? extension : "";
    }
}
