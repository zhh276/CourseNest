package com.coursenest.document;

import com.coursenest.common.exception.ApiException;
import com.coursenest.document.entity.DocumentChunk;
import com.coursenest.document.mapper.DocumentChunkMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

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

    /** 解析文件并把切块写入数据库；返回写入后的状态与说明，由调用方更新 contents.parse_status。 */
    public IndexOutcome index(Path storedFile, String originalName, Long contentId) {
        DocumentTextExtractor.ExtractResult result = extractor.extract(storedFile, originalName);
        if (!result.success()) {
            return new IndexOutcome("FAILED", result.message(), 0);
        }
        if (result.emptyText() || result.blocks().isEmpty()) {
            return new IndexOutcome("FAILED", "未抽取到文本，疑似扫描件，需 OCR 后重试", 0);
        }

        List<TextChunker.Chunk> chunks = chunker.chunk(result.blocks());
        for (TextChunker.Chunk chunk : chunks) {
            DocumentChunk entity = new DocumentChunk();
            entity.setContentId(contentId);
            entity.setLocationLabel(chunk.locationLabel());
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

    /** 解析状态非法时统一抛出 400。 */
    public static void requireValidStatus(String status) {
        if (status == null || !(status.equals("PENDING") || status.equals("PARSING")
                || status.equals("SUCCESS") || status.equals("FAILED"))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "解析状态不合法");
        }
    }
}
