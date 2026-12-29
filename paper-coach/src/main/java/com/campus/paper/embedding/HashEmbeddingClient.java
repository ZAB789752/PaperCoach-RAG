package com.campus.paper.embedding;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 开发自测用的伪嵌入：按词哈希到固定维度，不含语义信息。
 */
@Component
@ConditionalOnProperty(name = "check.embedding.mode", havingValue = "hash", matchIfMissing = true)
public class HashEmbeddingClient implements EmbeddingClient {

    private static final int DIM = 1024;

    @Override
    public float[] embed(String text) {
        float[] v = new float[DIM];
        String s = (text == null) ? "" : text;
        for (String tok : s.split("\\s+")) {
            if (tok.isBlank()) {
                continue;
            }
            v[Math.floorMod(tok.hashCode(), DIM)] += 1.0f;
        }
        return l2Normalize(v);
    }

    /** L2 归一化。漏掉它，L2 距离与余弦的换算关系不成立。 */
    public static float[] l2Normalize(float[] v) {
        double sum = 0.0;
        for (float x : v) {
            sum += (double) x * x;
        }
        double norm = Math.sqrt(sum);
        if (norm == 0.0) {
            v[0] = 1.0f;
            return v;
        }
        for (int i = 0; i < v.length; i++) {
            v[i] = (float) (v[i] / norm);
        }
        return v;
    }
}
