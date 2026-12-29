package com.campus.paper.embedding;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/**
 * 调用本地嵌入服务（serve_embedding.py）生成向量。
 *
 * POST /embed  {"text": "..."} -> {"embedding": [...], "dim": 1024, "backend": "bge-m3"}
 * 返回向量在此处再做一次 L2 归一化，保证与库内向量同一量纲。
 */
@Component
@ConditionalOnProperty(name = "check.embedding.mode", havingValue = "http")
public class HttpEmbeddingClient implements EmbeddingClient {

    private final RestClient client;
    private final String url;

    public HttpEmbeddingClient(RestClient.Builder builder,
                               @Value("${check.embedding.url}") String url) {
        var factory=new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(30000);
        this.client=builder.requestFactory(factory).build();
        this.url = url;
    }

    @Override
    public float[] embed(String text) {
        EmbedResponse resp = client.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("text", text == null ? "" : text))
                .retrieve()
                .body(EmbedResponse.class);

        if (resp == null || resp.embedding() == null || resp.embedding().size()!=1024 || !"bge-m3".equals(resp.backend())) {
            throw new IllegalStateException("嵌入服务返回为空：" + url);
        }
        float[] v = new float[resp.embedding().size()];
        for (int i = 0; i < v.length; i++) {
            v[i] = resp.embedding().get(i).floatValue();
        }
        return HashEmbeddingClient.l2Normalize(v);
    }

    public record EmbedResponse(List<Double> embedding,String backend) {
    }
}
