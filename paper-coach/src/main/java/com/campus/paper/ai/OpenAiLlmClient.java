package com.campus.paper.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

/**
 * 百炼北京兼容接口，密钥仅发送到固定地址。
 *
 * 使用 ai.model 选择百炼模型。
 *   百炼：https://dashscope.aliyuncs.com/compatible-mode/v1 + qwen-plus / deepseek-v3
 * API Key 从环境变量读取（百炼用 DASHSCOPE_API_KEY），不写进配置文件，
 * 避免把密钥提交到仓库或在答辩投屏时泄露。
 */
@Component
@ConditionalOnProperty(name = "ai.mode", havingValue = "api", matchIfMissing = true)
public class OpenAiLlmClient implements LlmClient {

    private final RestClient client;
    private final String apiKey;
    private final String model;
    private final String label;

    public OpenAiLlmClient(RestClient.Builder builder,
                           @Value("${ai.provider:bailian}") String provider,
                           @Value("${ai.base-url}") String baseUrl,
                           @Value("${ai.api-key:}") String apiKey,
                           @Value("${ai.model}") String model,
                           @Value("${ai.timeout-ms:90000}") int timeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(timeoutMs);
        if(!"https://dashscope.aliyuncs.com/compatible-mode/v1".equals(baseUrl))
            throw new IllegalArgumentException("本版只使用百炼北京兼容接口");
        this.client = builder
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
        this.apiKey = apiKey;
        this.model = model;
        this.label = provider + ":" + model;
    }

    @Override
    public String chat(String system, String user) {
        // 延迟到调用时校验：没有 Key 也能启动服务，只是 AI 按钮会给出明确提示
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "未配置 API Key，请设置环境变量 DASHSCOPE_API_KEY 后重启服务");
        }

        try {
            ChatResponse resp = client.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .body(Map.of(
                            "model", model,
                            "messages", List.of(
                                    Map.of("role", "system", "content", system),
                                    Map.of("role", "user", "content", user)),
                            "temperature", 0.2,
                            "enable_thinking",false,"max_tokens",900,
                            "stream", false))
                    .retrieve()
                    .body(ChatResponse.class);

            if (resp == null || resp.choices() == null || resp.choices().isEmpty()
                    || resp.choices().get(0).message() == null) {
                throw new IllegalStateException("模型返回为空（" + label + "）");
            }
            String answer=resp.choices().getFirst().message().content();
            if(answer==null || answer.isBlank()) throw new IllegalStateException("百炼未返回有效内容");
            return answer;
        } catch (RestClientResponseException e) {
            throw new IllegalStateException("百炼请求失败，HTTP "+e.getStatusCode().value());
        } catch(org.springframework.web.client.RestClientException e) {
            throw new IllegalStateException("百炼连接异常或响应超时");
        }
    }

    @Override
    public String model() {
        return label;
    }

    record ChatResponse(List<Choice> choices) {
    }

    record Choice(Message message) {
    }

    record Message(String content) {
    }
}
