package com.coursenest.ai.dto;

/** 回答引用：文件名、上传者、位置、摘录，全部来自当前仓库原文。 */
public record CitationResponse(
        Long chunkId,
        Long contentId,
        String fileName,
        String uploader,
        String position,
        String quote
) {
}
