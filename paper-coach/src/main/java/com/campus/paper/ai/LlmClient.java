package com.campus.paper.ai;

/**
 * 大模型调用抽象。
 *
 * 两种实现由 application.yml 的 ai.mode 选择：
 *   api  —— 调用 OpenAI 兼容接口（阿里云百炼 / DeepSeek 官方），模型由 ai.model 指定
 *   mock —— 离线兜底，返回预置建议，仅用于断网演示
 */
public interface LlmClient {

    /** 单轮对话：system 设定角色与输出格式，user 放业务上下文。 */
    String chat(String system, String user);

    /** 返回当前使用的模型标识，落库时记录，便于复现与写文档。 */
    String model();
}
