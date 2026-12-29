package com.campus.paper.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** 桌面端访问本机 Spring Boot 接口的轻量客户端。 */
public class ApiClient {

    private final String base;
    private static String auth(){
        String user=System.getenv().getOrDefault("PAPER_USER","local-admin");
        String pass=System.getenv().getOrDefault("PAPER_PASSWORD","");
        return "Basic "+java.util.Base64.getEncoder().encodeToString((user+":"+pass).getBytes(StandardCharsets.UTF_8));
    }
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();

    public ApiClient() {
        String env = System.getenv("PAPER_API");
        this.base = (env == null || env.isBlank()) ? "http://127.0.0.1:8081" : env;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public String base() {
        return base;
    }

    public ObjectMapper mapper() {
        return json;
    }

    public JsonNode get(String path) {
        return send("GET", path, null);
    }

    public JsonNode post(String path, Object body) {
        return send("POST", path, body);
    }

    public JsonNode put(String path, Object body) {
        return send("PUT", path, body);
    }

    public JsonNode delete(String path) {
        return send("DELETE", path, null);
    }

    public byte[] bytes(String path) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(base + path)).header("Authorization",auth())
                    .timeout(Duration.ofSeconds(120))
                    .GET()
                    .build();
            HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() >= 300) {
                throw new RuntimeException("导出失败，接口返回 " + res.statusCode());
            }
            return res.body();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("连接后端失败：" + e.getMessage(), e);
        }
    }

    private JsonNode send(String method, String path, Object body) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("Authorization",auth())
                    .timeout(Duration.ofSeconds(300))
                    .header("Accept", "application/json");
            if ("GET".equals(method)) {
                b.GET();
            } else if ("DELETE".equals(method)) {
                b.DELETE();
            } else {
                byte[] data = body == null ? new byte[0] : json.writeValueAsBytes(body);
                b.header("Content-Type", "application/json");
                b.method(method, HttpRequest.BodyPublishers.ofByteArray(data));
            }
            HttpResponse<String> res = http.send(b.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() >= 300) {
                throw new RuntimeException("接口返回 " + res.statusCode() + "：" + clip(res.body()));
            }
            if (res.body() == null || res.body().isBlank()) {
                return NullNode.getInstance();
            }
            return json.readTree(res.body());
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("连接后端失败：" + e.getMessage(), e);
        }
    }

    private static String clip(String s) {
        if (s == null) {
            return "";
        }
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() <= 180 ? t : t.substring(0, 180) + "…";
    }
}
