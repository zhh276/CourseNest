package com.coursenest.ai;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 检索质量精化的纯单元测试（成员B）。
 *
 * <p>不依赖 Spring 上下文，验证疑问虚词过滤、引用摘录窗口与句边界收尾，
 * 以及第一阶段冻结的检索参数未被改动。</p>
 */
class RepositoryRetrieverQualityTest {

    @Test
    @DisplayName("冻结的检索参数保持不变")
    void frozenContractConstantsAreUnchanged() {
        assertThat(RepositoryRetriever.TOP_K).isEqualTo(5);
        assertThat(RepositoryRetriever.COVERAGE_THRESHOLD).isEqualTo(0.35);
        assertThat(RepositoryRetriever.MAX_HITS_PER_FILE).isEqualTo(2);
    }

    @Test
    @DisplayName("分词过滤疑问虚词，仅保留携带课程语义的实词")
    void tokenizeFiltersQuestionStopWords() {
        List<String> terms = RepositoryRetriever.tokenize("牛顿第二定律是什么？如何计算？");

        assertThat(terms).isNotEmpty();
        assertThat(terms).anyMatch(t -> t.contains("牛顿"));
        assertThat(terms).anyMatch(t -> t.contains("定律"));
        assertThat(terms).doesNotContain("什么", "怎么", "如何", "是否", "请问", "吗", "呢");
    }

    @Test
    @DisplayName("纯疑问虚词不构成检索词，避免制造假覆盖")
    void pureStopWordQuestionProducesNoTerms() {
        assertThat(RepositoryRetriever.tokenize("请问是什么？")).isEmpty();
        assertThat(RepositoryRetriever.tokenize("how are you?")).isEmpty();
        assertThat(RepositoryRetriever.tokenize("   ")).isEmpty();
    }

    @Test
    @DisplayName("摘录围绕命中词开窗，而不是永远截取开头")
    void excerptCentersOnMatchedTerm() {
        String text = "第一章绪论介绍本课程的学习目标与考核方式。" +
                "第二章讲解热力学第一定律，其内容是能量守恒在热力学系统中的具体表达：" +
                "系统内能的增加等于吸收的热量减去对外做的功。" +
                "第三章进一步讨论熵增原理与可逆过程。";

        String excerpt = RepositoryRetriever.excerpt(text, 80, List.of("热力学第一定律"));

        assertThat(excerpt).doesNotStartWith("第一章");
        assertThat(excerpt).contains("热力学第一定律");
        assertThat(excerpt.startsWith("…")).isTrue();
    }

    @Test
    @DisplayName("摘录在句末标点收尾，不截断半个句子")
    void excerptPrefersSentenceBoundary() {
        String text = "牛顿第二定律的内容是力等于质量乘加速度。这一公式适用于惯性参考系中的质点运动分析。" +
                "在 non-inertial 坐标系下需要引入惯性力才能继续使用。";

        String excerpt = RepositoryRetriever.excerpt(text, 60, List.of("牛顿"));

        assertThat(excerpt).contains("牛顿第二定律");
        assertThat(excerpt.endsWith("。…") || excerpt.endsWith("。")).isTrue();
    }

    @Test
    @DisplayName("摘录优先选择命中更多关键词的窗口，避免总被目录开头占据")
    void excerptSelectsWindowWithMostMatchedTerms() {
        String text = "目录：软件工程概述与课程安排。" +
                "本节列出教材目录、章节名称和复习范围，供学习者快速定位。".repeat(5) +
                "正文：软件工程中的传统软件过程模型包括瀑布模型、增量模型、原型模型和螺旋模型。" +
                "这些模型分别适用于不同需求和风险场景。";

        String excerpt = RepositoryRetriever.excerpt(
                text,
                120,
                List.of("软件工程", "传统软件过程模型")
        );

        assertThat(excerpt)
                .contains("传统软件过程模型")
                .doesNotStartWith("目录");
    }

    @Test
    @DisplayName("短文本与空文本摘录安全返回")
    void excerptHandlesShortAndBlankText() {
        assertThat(RepositoryRetriever.excerpt("牛顿第二定律", 120, List.of("牛顿")))
                .isEqualTo("牛顿第二定律");
        assertThat(RepositoryRetriever.excerpt(null, 120, List.of())).isEmpty();
        assertThat(RepositoryRetriever.excerpt("   ", 120, List.of())).isEmpty();
    }
}
