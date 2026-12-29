package com.campus.paper.desktop;

import com.fasterxml.jackson.databind.JsonNode;

/** 无界面冒烟测试：验证桌面端与后端接口的连通与 JSON 结构。 */
public class SmokeTest {

    public static void main(String[] args) {
        ApiClient api = new ApiClient();
        JsonNode topics = api.get("/api/topics");
        System.out.println("topics=" + topics.size());
        if (topics.isEmpty()) {
            return;
        }
        long id = topics.get(0).path("topicId").asLong();
        JsonNode detail = api.get("/api/topics/" + id);
        System.out.println("title=" + detail.path("title").asText());
        System.out.println("sections=" + detail.path("sections").size());
        System.out.println("refs=" + detail.path("references").size());
        System.out.println("versions=" + detail.path("versions").size());
        System.out.println("outline=" + api.get("/api/topics/" + id + "/outline").size());
        System.out.println("feedback=" + api.get("/api/topics/" + id + "/feedback").size());
        System.out.println("ok");
    }
}
