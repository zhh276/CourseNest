package com.coursenest.ai;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 同义术语与功能字去噪的检索回归测试（成员B）。
 *
 * <p>复现「关于「xxx.docx」项目的三要素有哪些」而资料写作「项目性能（质量）三元素」的场景：
 * 过去因字面不一致且跨边界二元词拉低覆盖率，得分低于 0.35 导致误判未覆盖、不调用大模型。</p>
 */
class RepositoryRetrieverSynonymTest {

    private static final String QUESTION =
            "关于「软件项目管理课程复习提纲v4.docx」项目的三要素有哪些";

    @Test
    @DisplayName("文件名引用与功能字跨边界组合不进入检索词")
    void tokenizeRemovesFileReferenceAndFunctionCharNoise() {
        List<String> terms = RepositoryRetriever.tokenize(QUESTION);

        assertThat(terms).contains("项目", "要素", "元素");
        assertThat(terms).doesNotContain("的三", "素有", "目的");
    }

    @Test
    @DisplayName("核心短语生成等价术语变体")
    void keyPhrasesIncludeSynonymVariants() {
        assertThat(RepositoryRetriever.keyPhrases(QUESTION)).contains("三要素", "三元素");
    }

    @Test
    @DisplayName("问「三要素」能命中资料里的「三元素」正文并达到覆盖阈值")
    void synonymQuestionMatchesBodyTextAboveThreshold() {
        String body = "（二）考点 2 项目性能（质量）三元素。项目目标由范围、成本、日程三个基本元素构成。"
                + "范围指为交付规定功能与特性必须完成的工作；质量不是独立的第四个元素，而是三者平衡的结果。"
                + "三者相互制约：扩大范围需要追加资源或延长时间；压缩工期通常抬高成本或牺牲质量；"
                + "削减成本往往减少评审与测试投入，缺陷后移使维护成本上升。复习提示：常见错误是把质量列为第四个元素。";

        double score = RepositoryRetriever.score(body, QUESTION);

        assertThat(score).isGreaterThanOrEqualTo(RepositoryRetriever.COVERAGE_THRESHOLD);
    }

    @Test
    @DisplayName("同义问法下正文答案块仍排在目录块之前")
    void bodyOutranksTableOfContentsForSynonymQuestion() {
        String toc = "表 1 考点清单与掌握要求 1.1 软件项目的特点 理解并应用 1.2 项目性能（质量）三元素 掌握 "
                + "1.3 项目管理的知识体系 理解 1.4 迭代开发与原型开发 理解并辨析 1.5 项目管理过程 掌握并应用 "
                + "1.6 甘特图与网络图 掌握 1.7 风险管理步骤与常见风险 掌握并应用 1.8 需求开发 理解";
        String body = "（二）考点 2 项目性能（质量）三元素。项目目标由范围、成本、日程三个基本元素构成。"
                + "范围指为交付规定功能与特性必须完成的工作；质量不是独立的第四个元素，而是三者平衡的结果。"
                + "三者相互制约：扩大范围需要追加资源或延长时间；压缩工期通常抬高成本或牺牲质量；"
                + "削减成本往往减少评审与测试投入，缺陷后移使维护成本上升。复习提示：常见错误是把质量列为第四个元素。";

        assertThat(RepositoryRetriever.score(body, QUESTION))
                .isGreaterThan(RepositoryRetriever.score(toc, QUESTION));
    }
}
