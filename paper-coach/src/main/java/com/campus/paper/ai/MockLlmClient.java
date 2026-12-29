package com.campus.paper.ai;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 离线兜底实现：不联网，按 system 中的任务标记返回预置 JSON。
 *
 * 用途只有两个：答辩现场网络不可用时保证界面能演示；
 * 前端联调时不必反复消耗线上额度。内容为固定样例，
 * 不得当作真实诊断结果写入文档或用于评测。
 */
@Component
@ConditionalOnProperty(name = "ai.mode", havingValue = "mock")
public class MockLlmClient implements LlmClient {

    @Override
    public String chat(String system, String user) {
        if(system.contains("文献原文核验员"))
            return """
                    {"verdict":"证据不足","quote":"","reason":"离线演示未调用大模型，请人工核查。"}
                    """;
        if (system.contains("结构")) {
            return """
                    {"score":78,
                     "missing":["缺少对研究方法的独立说明，实验设计只散落在结果描述中"],
                     "logic":["第2章综述与第4章系统实现之间缺少需求分析的过渡，读者无法判断功能取舍依据"],
                     "suggestions":["在第3章开头补一段需求分析，列出功能优先级与取舍理由",
                                    "把第4章的模块划分与第2章的同类系统对比对齐，说明差异点",
                                    "结论部分补充局限性说明，避免只写成果"]}
                    """;
        }
        if (system.contains("润色")) {
            return """
                    {"suggestions":[
                      {"original":"这个功能用起来挺方便","rewritten":"该功能便于使用","reason":"离线样例，仅调整措辞"}]}
                    """;
        }
        return """
                {"verdict":"存疑","reason":"离线兜底样例：引用句讨论的是检索融合策略，文献题录侧重数据库存储优化，主题存在偏移"}
                """;
    }

    @Override
    public String model() {
        return "mock:offline";
    }
}
