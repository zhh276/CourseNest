package com.coursenest.document;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 语义切块器（成员B）：把带位置锚点的文本块聚合为约 maxChars 字符的检索块。
 *
 * <p>每个输出块保留它包含的所有原文位置，写入 document_chunks.location_label，
 * 回答时据此生成引用。超长段落优先在句末标点断开，避免切断完整句子。</p>
 */
@Component
public class TextChunker {

    public static final int DEFAULT_MAX_CHARS = 800;
    public static final int DEFAULT_OVERLAP_CHARS = 120;

    public record Chunk(String text, String locationLabel, int charCount) {}

    /** 聚合文本块；重叠块的位置标签也会合并，保证引用不丢来源。 */
    public List<Chunk> chunk(List<DocumentTextExtractor.TextBlock> blocks) {
        return chunk(blocks, DEFAULT_MAX_CHARS, DEFAULT_OVERLAP_CHARS);
    }

    public List<Chunk> chunk(
            List<DocumentTextExtractor.TextBlock> blocks,
            int maxChars,
            int overlapChars
    ) {
        if (maxChars <= overlapChars || overlapChars < 0) {
            throw new IllegalArgumentException("maxChars 必须大于 overlapChars");
        }
        List<Chunk> chunks = new ArrayList<>();
        List<DocumentTextExtractor.TextBlock> current = new ArrayList<>();
        int currentLength = 0;

        for (DocumentTextExtractor.TextBlock block : blocks) {
            if (block.text() == null || block.text().isBlank()) continue;
            if (block.text().length() > maxChars) {
                if (!current.isEmpty()) {
                    chunks.add(emit(current));
                    current = new ArrayList<>();
                    currentLength = 0;
                }
                for (String part : splitLong(block.text(), maxChars)) {
                    current.add(new DocumentTextExtractor.TextBlock(
                            part, block.blockType(), block.headingPath(), block.locationLabel()));
                    chunks.add(emit(current));
                    current = new ArrayList<>();
                }
                continue;
            }
            int added = block.text().length() + (current.isEmpty() ? 0 : 1);
            if (currentLength + added > maxChars) {
                chunks.add(emit(current));
                current = overlapTail(current, overlapChars);
                currentLength = sum(current);
            }
            current.add(block);
            currentLength += added;
        }
        if (!current.isEmpty()) chunks.add(emit(current));
        return chunks;
    }

    private Chunk emit(List<DocumentTextExtractor.TextBlock> parts) {
        StringBuilder text = new StringBuilder();
        List<String> locations = new ArrayList<>();
        for (DocumentTextExtractor.TextBlock part : parts) {
            if (text.length() > 0) text.append('\n');
            text.append(part.text());
            if (part.locationLabel() != null && !part.locationLabel().isBlank()) {
                locations.add(part.locationLabel());
            }
        }
        String result = text.toString();
        return new Chunk(
                result,
                DocumentLocationFormatter.compact(String.join("；", locations)),
                result.length()
        );
    }

    private List<DocumentTextExtractor.TextBlock> overlapTail(
            List<DocumentTextExtractor.TextBlock> current,
            int overlapChars
    ) {
        List<DocumentTextExtractor.TextBlock> tail = new ArrayList<>();
        int length = 0;
        for (int i = current.size() - 1; i >= 0 && length < overlapChars; i--) {
            DocumentTextExtractor.TextBlock previous = current.get(i);
            if (length + previous.text().length() > overlapChars) break;
            tail.add(0, previous);
            length += previous.text().length() + 1;
        }
        return tail;
    }

    private static int sum(List<DocumentTextExtractor.TextBlock> blocks) {
        int total = 0;
        for (DocumentTextExtractor.TextBlock block : blocks) total += block.text().length() + 1;
        return Math.max(0, total - 1);
    }

    private static List<String> splitLong(String text, int maxChars) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + maxChars, text.length());
            if (end < text.length()) {
                int cut = -1;
                for (int i = end - 1; i > start + maxChars / 2; i--) {
                    char c = text.charAt(i);
                    if (c == '。' || c == '！' || c == '？' || c == '；' || c == '\n') {
                        cut = i + 1;
                        break;
                    }
                }
                if (cut > 0) end = cut;
            }
            parts.add(text.substring(start, end));
            start = end;
        }
        return parts;
    }
}
