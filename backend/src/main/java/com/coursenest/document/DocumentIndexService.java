package com.coursenest.document;

import com.coursenest.common.exception.ApiException;
import com.coursenest.ai.entity.DocumentChunk;
import com.coursenest.ai.mapper.DocumentChunkMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.util.List;

/**
 * 文档解析入库编排（成员B）。
 *
 * <p>单文件失败只标记该文件 FAILED，不抛出异常中断同批其他文件；
 * 解析成功后按语义块切分并逐块写入 document_chunks，块携带 location_label 供引用回溯。</p>
 */
@Service
public class DocumentIndexService {

    private static final int MAX_LOCATION_LABEL_LENGTH = 255;

    private final DocumentTextExtractor extractor;
    private final TextChunker chunker;
    private final DocumentChunkMapper chunkMapper;

    public DocumentIndexService(
            DocumentTextExtractor extractor,
            TextChunker chunker,
            DocumentChunkMapper chunkMapper
    ) {
        this.extractor = extractor;
        this.chunker = chunker;
        this.chunkMapper = chunkMapper;
    }

    public record IndexOutcome(String status, String message, int chunkCount) {}

    /**
     * 解析文件并把切块写入数据库；返回写入后的状态与说明，由调用方更新 contents.parse_status。
     *
     * <p>幂等保护：先清理该内容已有切块再写入，事务内完成，避免重复索引或重解析产生重复切块；
     * 解析失败时不保留旧块，与 FAILED 状态一致。</p>
     */
    @Transactional
    public IndexOutcome index(Path storedFile, String originalName, Long contentId) {
        DocumentTextExtractor.ExtractResult result = extractor.extract(storedFile, originalName);
        if (!result.success()) {
            deleteChunksOf(contentId);
            return new IndexOutcome("FAILED", result.message(), 0);
        }
        if (result.emptyText() || result.blocks().isEmpty()) {
            deleteChunksOf(contentId);
            return new IndexOutcome("FAILED", "未抽取到文本，疑似扫描件，需 OCR 后重试", 0);
        }

        List<TextChunker.Chunk> chunks = chunker.chunk(result.blocks());
        deleteChunksOf(contentId);
        for (TextChunker.Chunk chunk : chunks) {
            DocumentChunk entity = new DocumentChunk();
            entity.setContentId(contentId);
            entity.setLocationLabel(limitLocationLabel(chunk.locationLabel()));
            entity.setTextContent(chunk.text());
            entity.setEmbedding(null); // 由成员A 的模型网关异步填充
            chunkMapper.insert(entity);
        }
        return new IndexOutcome("SUCCESS", result.message(), chunks.size());
    }

    /** 删除某个内容下的所有切块，供软删除 / 重新解析使用。 */
    public void deleteChunksOf(Long contentId) {
        chunkMapper.delete(com.baomidou.mybatisplus.core.toolkit.Wrappers.<DocumentChunk>lambdaQuery()
                .eq(DocumentChunk::getContentId, contentId));
    }

    private String limitLocationLabel(String locationLabel) {
        if (locationLabel == null
                || locationLabel.length() <= MAX_LOCATION_LABEL_LENGTH) {
            return locationLabel;
        }
        return locationLabel.substring(0, MAX_LOCATION_LABEL_LENGTH - 1) + "…";
    }

    /** 解析状态非法时统一抛出 400。 */
    public static void requireValidStatus(String status) {
        if (status == null || !(status.equals("PENDING") || status.equals("PARSING")
                || status.equals("SUCCESS") || status.equals("FAILED"))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "解析状态不合法");
        }
    }
}
