package com.campus.paper;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 课程论文与报告写作协作管理系统。
 *
 * 功能：段落级查重自查、引用智能校验、著录格式检查、结构诊断、
 *       版本快照与成稿导出。
 */
@SpringBootApplication
public class PaperCoachApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaperCoachApplication.class, args);
    }
}
