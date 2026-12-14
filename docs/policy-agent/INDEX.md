# 北京政策研究与办事准备 Agent：实施入口

最新页面为首页即问答。游客可咨询并查看引用，临时对话刷新清空；已支持账号注册/登录/退出，登录后放开深度分析。收藏、反馈、政策匹配、账号历史与组织多租户尚待实现，当前状态以[功能清单](功能清单与开发顺序.md)和[验证记录](验证记录.md)为准。

**先看这三份**：[启动流程](启动流程.md)（怎么起本地环境）、[数据存储与表结构](数据存储与表结构.md)（PG/向量/Redis/文件表结构与内容链路）、[变更记录](变更记录.md)（改过什么）。

2026-11-30：[当前项目介绍与业务图](当前项目介绍.md)；[引用／追溯页面修复](页面修复与验证.md)。页面默认展示标题、原文和官方链接，技术定位折叠；具体状态以最新验证记录为准。

更新：2026-11-29。**主工程就是当前 bo-ai-agent**，原有基线 `da6fedf`。保留 Java 21／Spring Boot／Spring AI／Vue 3。Ragent 仅作设计参考；不把其现成检索、Skill、状态恢复或确认功能算作本工程已实现。

**每轮先看 [系统架构图](系统架构图.md)、[主流程图](主流程图.md)和[功能清单](功能清单与开发顺序.md)**：分别说明组件关系、执行顺序和完成状态。后续按图选节点、改代码、验证并同步，避免代码与文档各说一套。采集格式、表和运行见 [数据采集与入库](数据采集与入库.md)。OCR见 [文档解析选型](OCR与文档解析选型.md)，可选扩展见 [远程MCP接入](远程MCP接入.md)。

用户直接询问北京政策、办理材料与个人资格。系统基于官方资料回答，对影响结论的缺失条件追问，正文引用打开原文面板和官网。个人系统不代替官方受理或资格认定。覆盖就业补贴／社保／企业开办，先每类一个事项；约 1,000–3,000 份资料起步，最多约 5,000 份，足够则更少。

```mermaid
flowchart LR
    A[采集原件＋manifest] --> B[验收：已新增]
    B --> C[持久验收任务：已实现]
    C --> P[HTML快照／版本／结构块：已实现]
    P --> D[6片段／真实Embedding／PG发布：首条通过]
    D --> E[真实通知问答与来源：首条通过]
    E --> F[自然语言答复／必要追问／原文面板]
    F --> G[评测与有限多 Agent：待做]
    classDef done fill:#dcfce7,stroke:#16a34a,color:#14532d;
    classDef todo fill:#dbeafe,stroke:#2563eb,color:#1e3a8a;
    class A,B,C,P,D,E done;
    classDef pending fill:#fef3c7,stroke:#d97706,color:#78350f;
    class F pending;
    class G todo;
```

| 位置 | 当前状态和下一步 |
| --- | --- |
| `policy/ingestion/CorpusManifestValidator.java` | 新增纯本地验收；不调用模型／数据库／网页，详见 [采集验收](采集验收.md) |
| `policy/ingestion/IngestTaskRepository.java`、`ManifestValidationWorker.java` | 已实现持久验收任务、幂等提交、有限重试、续租与过期恢复；详见 [运行与 MQ 取舍](持久任务与MQ取舍.md) |
| `policy/ingestion/PolicyIngestionCli.java` | 显式 init／submit／work／status；不启动 Spring，不连接原有应用数据源 |
| `rag/PolicyDocumentLoader.java` | 原有 classpath Markdown 加载，后续由外部采集入库链路替代 |
| `rag/PolicyVectorStoreConfig.java` | 原有 SimpleVectorStore，默认旧内存；PolicyCorpusConfiguration可显式切CorpusVectorStore，旧PgVector配置仍仅作历史 |
| `controller/PolicyController.java`、`policy/runtime/` | 已改真实问答／研究入口，Redis负责会话互斥、全局名额、租约与短期运行状态，有界工作线程执行 |
| `app/PolicyApp.java`、`policy/retrieval/` | 已改问答主链：重写仅检索、原始问题进入会话、证据编号与来源流事件、无证据停止生成；检索后端可显式选PG，来源事件保留chunk／version／capture／原件哈希 |
| `agent/`、`policy/skills/`、`resources/skills/` | 已改研究主链：按需加载Skill并解锁少量工具，独立取消／错误／步数上限，PDF变为可选；尚无多Agent与持久运行恢复 |
| `policy/preparation/`、`controller/PreparationController` | 生成Skill草稿、状态与引文校验、确认事务、浏览器所有者隔离、任务与进度；见 [准备闭环](准备任务闭环.md) |
| `bo-ai-agent-frontend/` | 已对接来源列表和正常DONE，研究请求传稳定会话ID；已接办事准备表单、引文、确认、任务查询与勾选进度，浏览器点击未验收 |

新增独立 `compose.policy-local.yml`：PostgreSQL 16＋pgvector 0.8.1、Redis 7.4.2已本机启动验证。Java／Vue保持本机运行，新增policy-local配置片段。本轮MinerU接口适配和模拟验证已完成，真实Token／结果结构化与持久解析任务待接。HTML快照／版本／片段／PG检索已实现并接通问答；首条真实站点采集、通知向量化与模型问答已通过，PDF／图片闭环和系统效果评测待做。见 [首条真实验证](首条真实政策验证.md)。

验证命令和实际结果见 [验证记录](验证记录.md)。真实模型已做首条通知问答；搜索／OCR效果、旧测试全量和完整浏览器联调仍未验证，不以框架测试替代业务效果。

完整设计：[架构入口](C:/Users/Fen91/Documents/政策Agent架构/INDEX.md)、[实施顺序与目标表](C:/Users/Fen91/Documents/政策Agent架构/05-本机部署与首版边界.md)、[采集契约](C:/Users/Fen91/Documents/政策Agent架构/01-采集范围与数据契约.md)。设计、源码存在、联调通过和效果实测分别记录；当前不修改简历为未完成的个人成果。
