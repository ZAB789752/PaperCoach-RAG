# PaperCoach · 论文协作与引用原文核验

PaperCoach is a Java 21 writing workspace with source-grounded citation review, hybrid similarity search and versioned collaboration. It combines Spring Boot, JavaFX, openGauss and an optional local BGE-M3 service.

写论文时，一条引用可能与题名相关，却没有原文证据。PaperCoach 从正文定位引用句，在用户提供的文献原文中挑选片段，要求模型返回判断与逐字摘录，再在候选片段中验证摘录。写作者可回看建议、对照原文和恢复历史版本。

本仓库以课程设计最终源码版为基础，包含桌面端、浏览器界面、后端、数据库结构、模型服务和合成演示数据。已移除个人路径、开场媒体及预编译文件。早期的 [纯 Java 小实验](examples/offline/) 可独立运行，其 Ollama 适配器仅用于该实验。

## 三条处理路径

```mermaid
flowchart TD
  UI[JavaFX 或 Web] --> API[Spring Boot API · 身份与权限]
  API --> DB[(openGauss · 章节 / 文献 / 版本)]
  API --> A[引用句与用户粘贴的授权原文]
  A --> B[分段与词项交集 · Top 3]
  B --> C[离线模拟或百炼模型]
  C --> D[校验判断与连续引文]
  D --> E[建议记录]
  E --> DB
  API --> F[查重]
  F --> G[倒排表 BM25]
  F --> H[段落向量近邻]
  G --> I[RRF 融合]
  H --> I
  I --> J[文字重合与语义证据]
  API --> K[引用语义初筛]
  M[本机 BGE-M3] --> H
  M --> K
```

- **原文核验 RAG** · [AiService](paper-coach/src/main/java/com/campus/paper/service/AiService.java) 按章节、文献号与出现次序找出引用句。原文上限 30000 个 Java 字符，按行切为最长 800、重叠 80 的片段。同分按原顺序，最多选三段。模型返回支持、矛盾或证据不足。支持或矛盾须有 4–160 字的连续原文，否则降为证据不足。原文由使用者提供，系统不会自动下载论文。
- **跨文档查重** · [WritingDao](paper-coach/src/main/java/com/campus/paper/dao/WritingDao.java) 在 openGauss 计算 BM25 并检索归一化向量。[DupCheckService](paper-coach/src/main/java/com/campus/paper/service/DupCheckService.java) 每路取 20 个候选，按各路 1/(60 + 名次) 求和，默认保留 5 个进一步比对。RRF 用于候选排序，重复字数另由文字重合计算。
- **引用语义初筛** · [CitationService](paper-coach/src/main/java/com/campus/paper/service/CitationService.java) 比较引用句与题录向量的余弦相似度，默认阈值 0.35。题录相似不能证明原文支持论断，摘录命中也不能排除断章取义。

写作流程还支持章节分工、评论、版本快照与回滚、格式检查、Word 和 PDF 导出。云端建议需人工审阅。

## 从源码启动 · Windows PowerShell

准备 JDK 21、Maven 3.9、Python 3.10+（含 py 启动器）。首次构建由 Maven 下载 Spring Boot 3.3.5、Windows JavaFX 21.0.5、Jackson、PostgreSQL JDBC、OpenPDF 和测试依赖。

```powershell
git clone https://github.com/ZAB789752/PaperCoach-RAG.git
cd PaperCoach-RAG
mvn -f paper-coach/pom.xml package
mvn -f paper-coach-desktop/pom.xml package
```

**数据库前提** · 启动 Docker Desktop 的 Linux 引擎。从可信的 openGauss 发行渠道准备带 vector、HNSW、omm 用户和 gsql 的 6.0.5 镜像，须支持 GS_PASSWORD 和 GS_NODENAME。原项目依赖本地标签 `opengauss:6.0.5`，仓库未分发镜像，也没有验证同名公共镜像。若已有兼容镜像，可将 `$env:PAPER_DB_IMAGE` 设为其完整标签。启动器使用 1 GB 共享内存和 SYS_RESOURCE、SYS_NICE、IPC_LOCK、SYS_PTRACE 能力，请先审查镜像来源。

```powershell
docker image inspect opengauss:6.0.5 --format '{{.Id}}'
.\run.bat --verify --no-model
.\run.bat --no-model
```

第二条命令在临时库中验收后退出，第三条打开桌面工作台。打开“校园图书推荐中的语义检索”并进入查重，演示脚本预期两处命中、51 个重复字。也可单独执行 `.\run.bat --web --no-model`，使用终端给出的一次性登录信息，按回车结束。双人演示使用 `--team`，账户中心使用 `--accounts`。

**演示库在退出后清除**。每次新建独立容器，自动执行 [建表脚本](ddl_writing.sql) 和 [合成样本](demo.sql)。默认仅在本机开放数据库 25436、API 18086、模型 18006。端口冲突时使用 `--db-port`、`--api-port` 或 `--model-port`。故障日志位于 logs/。异常退出后通过 docker ps 确认本次 pc-demo- 容器再处理。

## 向量与生成配置

[.env.example](.env.example) 列出变量，启动器读取进程环境，不自动加载文件。

1. 从 [BAAI/bge-m3](https://huggingface.co/BAAI/bge-m3) 按模型许可取得完整权重，放到 models/bge-m3 或设置 PAPER_MODEL_DIR。用同一 Python 环境执行 `py -3 -m pip install torch sentence-transformers`，再运行 `.\run.bat`。本机服务向 /embed 返回 1024 维归一化向量。模型缺失时仍可进行文字查重，缺向量的语义核验受限。
2. 默认离线模拟生成，原文核验返回证据不足。要使用真实模型，在本机安全设置 DASHSCOPE_API_KEY 与账户可用的 AI_MODEL，再启动 `.\run.bat --cloud`。该选项会向百炼北京接口发送相关文本并可能计费，仅使用获授权材料。不要把密钥写入仓库。
3. 已有库模式只适用于已准备好相同结构的 writing_db 与 app_user。设置 PAPER_DB_PASSWORD 和 PAPER_ACCOUNTS（账号=口令，多组用英文分号分隔，含 local-admin），执行 `.\run.bat --existing --no-model`，数据库默认端口 15432。已有库模式下 AI_MODE=api 也会开启云调用。不要在已有库执行 demo.sql 或整库建表脚本。旧版升级脚本仅供 V3 备份副本一次性迁移。

## 检索评估和测试

| 入口 | 可检查内容 |
| --- | --- |
| `mvn -f paper-coach/pom.xml test` | 文字重合、查重评分、证据、口令与原文检索边界 |
| `.\run.bat --verify --no-model` | 临时库、查重统计、权限隔离、协作、版本及模拟建议 |
| `.\run.bat --verify-users` | 账户流程，需 Edge、Node.js 与 npm install --no-save playwright |
| `.\run.bat --benchmark` | 需 py -3 -m pip install pg8000，对比旧版 SQL 与当前 BM25 |

[评估脚本](tools/compare.py) 从 [合成样本](tools/cases.py) 生成复制、术语、短词、改写及负例，记录前五命中、MRR@10、重复候选、均值和 P95。检查 results/comparison.json 与 results/queries.json，可按查询查看目标段落和名次。比较延迟时应保持镜像、硬件、样本量和缓存条件一致。这项评估仅比较关键词检索，不能推断向量召回或生成准确率。

本次发布验证使用 JDK 21 与 Maven 3.9.16。两个模块完成打包，后端 38 个测试通过，Python 脚本通过编译检查。验收机的 Docker Linux 引擎不可用，整库验收、桌面交互、浏览器、真实向量、云生成与性能评估尚未实测。
