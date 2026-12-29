package com.coursenest.ai;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 检索排序回归测试：覆盖「带文件名引用的问句，目录块压过正文答案块」的真实案例。
 */
class RepositoryRetrieverRankingTest {

    private static final String QUESTION =
            "关于「软件工程导论_期末开卷复习资料_第1-10章.docx」，传统软件过程模型有哪些";

    private static final String TOC_CHUNK =
            "1.1.2 典型例证（OS/360、火星火箭、联盟一号） 1.1.3 软件危机的表现（7 条） "
                    + "1.1.4 产生软件危机的原因（客观/主观） 1.1.5 消除软件危机的途径 1.1.2 软件工程 "
                    + "1.1.2.1 其他定义（NATO / IEEE） 1.1.2.2 软件工程发展的五个阶段 1.1.2.3 Boehm 七条基本原理 "
                    + "1.1.2.4 三要素：方法 / 工具 / 过程 1.1.2.5 传统方法学 vs 面向对象方法学 "
                    + "1.1.3 软件生命周期（三时期七阶段表） 1.1.4 软件过程 1.4.2 传统过程模型 1.4.2...";

    private static final String ANSWER_CHUNK =
            "…动集合。软件过程 为了获得高质量软件所需要完成的一系列活动任务的框架，它规定了完成各项任务的工作步骤；"
                    + "定义了运用方法的顺序、应交付的文档资料、为保证软件质量和协调变化所需的管理措施，"
                    + "以及标志各阶段任务完成的里程碑。1.4.2 传统软件过程模型 典型的过程模型："
                    + "瀑布模型、快速原型模型、RAD 模型，以及演化模型（增量模型、螺旋模型）。"
                    + "瀑布模型（Waterfall Model）1970 年由 W. Royce 提出，是最早的软件开发模型。";

    @Test
    @DisplayName("引号中的文件名引用不参与语义分词与核心短语提取")
    void ignoresQuotedFileNameReference() {
        assertThat(RepositoryRetriever.questionSubject(QUESTION))
                .doesNotContain("期末开卷复习资料")
                .contains("传统软件过程模型");
        assertThat(RepositoryRetriever.tokenize(QUESTION))
                .isNotEmpty()
                .doesNotContain("期末", "复习", "资料", "关于", "有哪");
        assertThat(RepositoryRetriever.keyPhrases(QUESTION))
                .contains("传统软件", "软件过程", "过程模型", "传统软件过程模型");
    }

    @Test
    @DisplayName("目录块被识别并降权，给出定义与列举的正文块得分更高")
    void answerBodyOutranksTableOfContents() {
        assertThat(RepositoryRetriever.looksLikeTableOfContents(TOC_CHUNK)).isTrue();
        assertThat(RepositoryRetriever.looksLikeTableOfContents(ANSWER_CHUNK)).isFalse();

        double tocScore = RepositoryRetriever.score(TOC_CHUNK, QUESTION);
        double answerScore = RepositoryRetriever.score(ANSWER_CHUNK, QUESTION);

        assertThat(answerScore)
                .isGreaterThan(tocScore)
                .isGreaterThanOrEqualTo(RepositoryRetriever.COVERAGE_THRESHOLD);
    }

    @Test
    @DisplayName("摘录窗口围绕核心短语，落在列举传统软件过程模型的答案句")
    void excerptCentersOnAnswerPhrase() {
        String excerpt = RepositoryRetriever.excerpt(
                ANSWER_CHUNK,
                160,
                List.of("传统软件过程模型", "软件过程", "瀑布模型", "过程模型")
        );

        assertThat(excerpt)
                .contains("传统软件过程模型")
                .contains("瀑布模型")
                .contains("快速原型模型");
    }
}
