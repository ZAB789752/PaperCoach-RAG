package com.campus.paper.embedding;

/**
 * 文本向量生成器。段落入库、查重比对、引用校验都依赖它。
 *
 * 两种实现由 check.embedding.mode 选择：
 *   hash —— 无模型时的确定性伪向量，仅用于联调
 *   http —— 调用本地 bge-m3 服务（默认）
 */
public interface EmbeddingClient {

    /** 返回已 L2 归一化的向量。 */
    float[] embed(String text);
}
