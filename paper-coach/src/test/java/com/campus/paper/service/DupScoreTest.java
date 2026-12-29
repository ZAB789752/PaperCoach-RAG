package com.campus.paper.service;

import com.campus.paper.dto.Views;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 分项评分回归测试。
 *
 * 覆盖三类容易混淆的情形：
 *   1. 只换了同义词 / 只改了个别字 —— 应判 paraphrse 且高分
 *   2. 句式模板相同但技术实体不同 —— 应判 template 且分数明显下降
 *   3. 叙述句（无技术实体）—— 综合分直接采用向量语义分
 */
class DupScoreTest {

    private static Views.SentencePair score(String mine, String other, double vec) {
        return DupCheckService.scorePair(0, 0, mine, other, vec);
    }

    private static void report(String name, Views.SentencePair p) {
        System.out.printf(
                "%-22s total=%.2f skeleton=%.2f entity=%.2f char=%.2f verdict=%-10s shared=%d mineOnly=%d otherOnly=%d%n",
                name, p.total(), p.skeletonSim(), p.entitySim(), p.charSim(), p.verdict(),
                p.sharedEntities().size(), p.mineOnlyEntities().size(), p.otherOnlyEntities().size());
    }

    @Test
    void templateWithDifferentModulesShouldBeTemplate() {
        Views.SentencePair p = score(
                "只微调最后一个编码层与分类头，",
                "只微调最后一个残差块与分类头，", 0.88);
        report("template-diff-module", p);
        assertEquals("template", p.verdict());
        assertTrue(p.total() < 0.62, "实体冲突时必须明显降分");
        assertEquals(1, p.sharedEntities().size(), "共有的应是分类头");
        assertEquals(1, p.mineOnlyEntities().size());
        assertEquals(1, p.otherOnlyEntities().size());
    }

    @Test
    void sameModuleWithSynonymShouldStayParaphrase() {
        Views.SentencePair p = score(
                "只微调最后一个编码层与分类头。",
                "仅微调最后一个编码层与分类头。", 0.9);
        report("same-module-synonym", p);
        assertEquals("paraphrase", p.verdict());
        assertTrue(p.total() >= 0.85, "实体相同、仅换同义词应保持高分");
    }

    @Test
    void backboneVsEncoderShouldBeTemplate() {
        Views.SentencePair p = score(
                "训练阶段冻结骨干网络的前三个阶段，",
                "训练阶段冻结编码器的前三个阶段，", 0.857);
        report("backbone-vs-encoder", p);
        assertEquals("template", p.verdict());
        assertTrue(p.total() < 0.62);
    }

    @Test
    void identicalSentenceShouldScoreFull() {
        Views.SentencePair p = score(
                "训练阶段冻结骨干网络的前三个阶段，",
                "训练阶段冻结骨干网络的前三个阶段，", 1.0);
        report("identical", p);
        assertEquals("paraphrase", p.verdict());
        assertTrue(p.total() >= 0.95);
    }

    @Test
    void sharedLayerDifferentObjectShouldStayParaphrase() {
        Views.SentencePair p = score(
                "数据层使用 openGauss 存储书目，",
                "数据层使用 openGauss 存储任务，", 0.892);
        report("shared-layer", p);
        assertEquals("paraphrase", p.verdict());
        assertTrue(p.total() >= 0.8, "共有结构词且无冲突时不应重罚");
    }

    @Test
    void headSharedButBackboneDiffersShouldBeTemplate() {
        Views.SentencePair p = score(
                "模型采用预训练骨干网络加分类头，",
                "模型采用预训练编码器加分类头，", 0.822);
        report("head-shared", p);
        assertEquals("template", p.verdict());
        assertTrue(p.total() < 0.62);
    }

    @Test
    void narrativeSentenceUsesSemanticScore() {
        Views.SentencePair p = score(
                "本文方法在准确率上优于现有方案。",
                "现有方案的准确率低于本文方法。", 0.9);
        report("narrative", p);
        assertTrue(!p.hasEntity());
        assertEquals(0.9, p.total(), 0.0001);
    }

    @Test
    void unrelatedTechnicalSentenceStaysLow() {
        Views.SentencePair p = score(
                "向量列可以直接建立 HNSW 索引，",
                "HNSW 通过构建多层可导航小世界图，", 0.674);
        report("unrelated-technical", p);
        assertTrue(p.total() <= 0.7, "无关技术句不应被判高");
    }

    @Test
    void businessLayerSharedShouldStayHigh() {
        Views.SentencePair p = score(
                "业务层由教材服务、",
                "业务层由任务调度、", 0.777);
        report("business-layer", p);
        assertEquals("paraphrase", p.verdict());
        assertTrue(p.total() >= 0.7);
    }

    @Test
    void rerunWithShortTemplateSentence() {
        Views.SentencePair p = score(
                "只微调最后一个编码层与分类头，",
                "只微调最后一个残差块与分类头，", 0.88);
        assertTrue(p.skeletonSim() >= 0.95, "两句骨架应几乎一致");
        assertTrue(p.entitySim() <= 0.15, "实体分应被重罚");
    }

    @Test
    void oneSidedEntityWithHighVectorShouldFallbackToSemantic() {
        Views.SentencePair p = score(
                "本文采用卷积层提取图像的局部特征。",
                "本研究利用卷积神经网络抽取影像的局部表征。", 0.874);
        report("one-sided-entity-high", p);
        assertEquals("paraphrase", p.verdict());
        assertTrue(p.total() >= 0.85, "单侧实体且向量分高时应按语义兜底");
    }

    @Test
    void oneSidedEntityWithLowVectorShouldStayLow() {
        Views.SentencePair p = score(
                "订单服务与用户服务组成，",
                "业务层由教材服务、任务调度与用户服务组成，", 0.649);
        report("one-sided-entity-low", p);
        assertEquals("paraphrase", p.verdict());
        assertTrue(p.total() < 0.6, "向量分不足 0.70 时不启用语义兜底");
    }
}
