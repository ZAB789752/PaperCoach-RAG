# PaperCoach RAG · 引用原文核验

A Java 21 demonstration of passage retrieval, optional local generation and quote validation. A separate exercise illustrates BM25 and reciprocal rank fusion with synthetic vectors.

给定一句论文论断和一份有权使用的原文，检索最相关的三个片段，生成核验提示词。可选的本地模型给出判断后，程序逐字核对引文，并返回原文片段编号。

本仓库根据 PaperCoach 课程项目最终提交版的算法流程独立编写。团队源码的再发布授权尚未确认，因此仅提供可单独运行的算法演示。没有学校材料、用户数据、数据库快照、模型权重或原应用安装包。

## 运行

需要 JDK 21，在仓库根目录执行。默认离线运行，无需数据库、额外 Java 依赖或 API 密钥。

```sh
javac -encoding UTF-8 PaperCoach.java Evaluation.java
java PaperCoach
java PaperCoach "夜间灌溉减少用水量" source.txt
java Evaluation
```

示例应将第 3 段排在首位。自定义文件使用 UTF-8，按行分段。引用句最多 1200 个 UTF-16 单元，原文最多 30000 个。终端会打印检索到的原文，请避免输入敏感材料。

### 可选生成

演示使用 Ollama CLI 作为独立适配器。仅在已安装并启动本机 Ollama、确认使用本地服务和本地权重后运行。先用 `ollama list` 确认模型名，避免触发下载。在 PowerShell 中执行以下命令，输入已安装的模型名。

```powershell
$env:PAPER_MODEL = Read-Host "Local model name"
java PaperCoach
Remove-Item Env:PAPER_MODEL
```

配置见 `.env.example`，程序只读取环境变量。未设置时只展示提示词。模型进程失败会报错，格式错误、摘录不足 4 或超过 160 个 UTF-16 单元、引文未命中均返回“证据不足”。模型进程没有超时保护，可用 Ctrl+C 中止。

## 本仓库的数据流

```mermaid
flowchart TD
    A[引用句与授权原文] --> B[按行切分 800 码点 重叠 80]
    B --> C[不同词项交集大小排序]
    C --> D[前三段与提示词]
    D --> E[默认打印]
    D --> F[可选 Ollama]
    F --> G[三行解析与逐字检查]
    G --> H[片段编号与判断 或 证据不足]
    I[独立评估语料] --> J[BM25]
    K[合成向量] --> L[余弦排名]
    J --> M[RRF]
    L --> M
```

## 对照原系统

原应用采用 Java / Spring Boot 和 openGauss。最终提交版有三条不同的处理路径。

| 路径 | 原系统 | 本仓库 |
| --- | --- | --- |
| 原文核验 | AiService 从本次粘贴的原文选段，将引用句、题名与片段交给模型，校验返回引文 | PaperCoach.retrieve 与 verify 复现选段和逐字检查，省略题录、章节绑定和持久化 |
| 查重候选 | WritingDao 通过段落词频表计算 BM25，另一路按 BGE-M3 向量距离排序。DupCheckService 每路最多取 20 条，按 RRF 融合。向量缺失时仍可文字召回 | hybrid 用内存语料计算 BM25，k1=1.2，b=0.75。每路从第 1 名起累加 1/(60+名次)。可传入向量或仅用文字 |
| 引用语义初筛 | CitationService 比较引用句和文献题录向量，默认余弦阈值 0.35，缺向量时标记无法核验 | cosine 仅演示数值计算，不加载 BGE-M3 |

原系统的混合查重排名没有直接送入原文核验提示词。演示简化了分词、长文本采样和候选去重，使用汉字二元组及英文数字串。分数相同保留输入顺序，即使零重合也可能进入前三。摘录存在只证明文字出现过，无法证明论断成立，仍需人工检查语境和模型理由。

## 复现评估

运行 `java Evaluation`。四条合成查询各有一个相关段落，按预设段号检查前 K 名是否包含目标。四条查询都与目标有明显字面重合。

| 方法 | Hit@1 | Hit@3 |
| --- | --- | --- |
| 词项交集 | 4/4 | 4/4 |
| BM25 单路 | 4/4 | 未测 |

另有固定二维向量的融合排序、正交向量、有效与虚构引文、跨切片命中检查。断言失败时进程非零退出。以上仅为合成回归测试，未评估真实论文、模型生成质量、BGE-M3 召回率或数据库性能。
