package com.coursenest.document;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentLocationFormatterTest {

    @Test
    @DisplayName("连续段落位置压缩为范围")
    void compactsContinuousParagraphLocations() {
        String compact = DocumentLocationFormatter.compact(
                "第 1 段；第 2 段；第 3 段；第 4 段；第 5 段；第 6 段"
        );

        assertThat(compact).isEqualTo("第 1-6 段");
    }

    @Test
    @DisplayName("混合位置只保留代表项并显示总数")
    void compactsMixedLocations() {
        String compact = DocumentLocationFormatter.compact(
                "第 1 段；第 2 段；第 3 段；第 4 段；表 8 第 1 行第 2 列"
        );

        assertThat(compact)
                .startsWith("第 1 段")
                .contains("等5处");
        assertThat(compact.length()).isLessThan(40);
    }

    @Test
    @DisplayName("切块器写入数据库的位置不包含几百个段落编号")
    void chunkerStoresCompactLocation() {
        List<DocumentTextExtractor.TextBlock> blocks = new ArrayList<>();
        for (int index = 1; index <= 50; index++) {
            blocks.add(new DocumentTextExtractor.TextBlock(
                    "课程知识点",
                    "PARAGRAPH",
                    "",
                    "第 " + index + " 段"
            ));
        }

        TextChunker.Chunk chunk = new TextChunker().chunk(blocks).getFirst();

        assertThat(chunk.locationLabel()).isEqualTo("第 1-50 段");
        assertThat(chunk.locationLabel().length()).isLessThanOrEqualTo(255);
    }
}
