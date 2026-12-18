# 政策通 · 政策问答与写作助手

基于 Java 21、Spring Boot 3、Spring AI、PostgreSQL + pgvector、Redis、MinIO 和 Vue 3 的政策智能问答与公文写作应用。  
**面向多城市政策资料**：采集政策网页与附件 → 解析并版本化入库 → 混合检索与证据编号 → 带引用的流式回答 / 公文写作。当前已入库语料为北京及海淀政策，地区、来源与发布清单均为配置化数据，不绑定单一城市。

## 界面预览

### 问答与公文写作首页

![政策通首页，包含会话侧栏、问答输入框和示例问题](assets/screenshots/home.png)

### 管理后台

![管理后台概览，包含政策数据、最近抓取批次和 AI 运行表现](assets/screenshots/admin.png)

## 解决什么问题

- 办事人需要从政策原文和附件中快速确认申请条件、所需材料与政策新旧变化，而不是拿到一段无法核对的生成文本。
- 管理员需要知道每份回答依据的是哪个版本、哪个片段、哪份原件，以及采集/解析/发布链路是否可靠。
- 开发者需要可回归的评测基线，而不是只凭“看起来能答”判断改动是否有效。

## 核心链路

```mermaid
flowchart LR
    SRC["政策网页与附件"] --> CAP["限速采集<br/>原件 SHA-256 写 MinIO<br/>Capture Manifest v1/v2"]
    CAP --> VAL["清单校验<br/>持久任务队列"]
    VAL --> PARSE["HTML 结构化解析<br/>附件解析 docx/doc/xlsx/xls/pdf/图片<br/>MinerU OCR 回落"]
    PARSE --> VER["版本 / 片段 / 向量<br/>短事务 + 发布指针切换"]
    VER --> PG[(PostgreSQL + pgvector)]
    Q["用户提问"] --> RET["混合检索<br/>pgvector 余弦 + IDF 关键词 + RRF<br/>条款扩展 / 版头版记 / 文号机关日期"]
    PG --> RET
    RET --> EVI["证据编号 E1..En<br/>预算 18,000 字符<br/>无证据不调用模型"]
    EVI --> LLM["DeepSeek / 通义千问"]
    LLM --> OUT["SSE 流式回答 + [E#] 引用<br/>sources 事件透出可追溯字段"]
```

## 功能与技术亮点

- **可追溯的采集入库链路**：内容寻址原件（MinIO + SHA-256）、清单校验（兼容 v1/v2）、HTML 结构化解析、附件（doc/docx/xls/xlsx/文本/正文图片）本地解析与 MinerU OCR 回落；抓取解析按标题/发文机关提取区级 `region`，并可从正文“自印发/发布之日起施行”条款结合成文/发布日期推断缺省实施日期；版本、片段、向量与发布指针在短事务内切换，重复导入幂等。
- **混合检索与证据约束**：pgvector 余弦阈值 + 关键词 IDF 加权 + 三路 RRF（改写查询语义 + 原问题语义 + 关键词）；短通知（≤10 片段且无“第X条”）命中补齐全文，资金/条件类问题补相邻条款，文号/印发/施行意图补版头版记片段，命中“上述人员/前款”自动补上一条；证据总预算 18,000 字符并编号 `[E#]`，无证据时直接返回资料缺口、不调用模型；同一轮证据内按基准日把被废止旧文件关联为 `ABOLISHED`。
- **版本元数据进入回答链路**：`document_no / issuing_organs / region / category / written_date / publish_date / implementation_date / abolition_date / validity_status` 从清单入库并随检索返回；证据上下文区分成文/印发日期与网页发布日期；内部字段与效力枚举不直接暴露给用户，仅在明确提问时用自然语言作答。
- **后台向量更新与发布核验闭环**：管理后台「触发向量更新」与 CLI `apply-update` 共用 `PolicyUpdateService`，按批次 `changes.json` 只导入 NEW/CHANGED，逐条回查 `found/indexed/metadataMatches`；抓取服务仅在主应用 `verified=true` 时记 `SUCCESS`，核验明细写入 `crawl_run.vector_result`（Flyway V4），批次详情展示目标条目、发布状态与失败原因。
- **三种模式**：快速回答（游客可用）、深度思考（登录后，按证据缺口在知识库内补查，最多三轮检索）、公文写作（文种白名单，事实只取用户素材，缺失项标【待补】）。
- **深度思考的查证流程**：首轮检索后，模型按证据缺口决定直接作答或生成一条更具体的库内查询；最多补查两轮，合并证据后统一编号。SSE 的 `research_step` 事件记录检索轮次、新增片段和停止原因。
- **运行治理与安全**：Redis Lua 会话互斥/全局并发/租约，SSE 有界线程池、超时与断连取消；PBKDF2 密码哈希、登录注册 Redis 限流、认证审计、CSRF 确认头、Spring Session Redis；`traceId=runId` 日志与 Redis 运行指标。
- **资格初核与材料清单内置于现有回答模式**：快速回答与深度思考共用同一套资格初核规则（不单独设模式）——信息不足先追问会改变结论的条件；条件足够时先给“初步符合/不符合/暂不能判断”初核结论，再逐项列条件（满足/不满足/无法判断 + `[E#]`），最后按证据给材料清单（必需/条件性 + `[E#]`）；材料不超出原文，初核不代表官方认定。
- **评测与回归**：43 道固定评测题覆盖材料、资格、资格初核与材料清单、资格追问、新旧政策、资料缺失、跨区、附件取证、时效、废止前后、地区适用范围、适用性追问、深度分析、公文写作等类目；脚本解析 SSE 校验完成状态、关键词组、禁用结论、引用合法性与来源/时效状态，并配套 LLM-as-judge 引用支持度评审（Rubric v1）。后端 `policy-checks` 全量 188 项（含 8 项环境依赖跳过）。

## 评测结果（2026-12-17，`deepseek-flash`）

- 评测集：**43 题**（v4，含 P1 9 道适用性用例 + P2 3 道资格初核用例：缺信息追问并给材料、条件齐全初核+材料、深度思考初核）。
- P2 资格初核 3 题真实模型：**3/3 通过**（快速回答 2 题 + 深度思考 1 题，均含引用）。
- P1 适用性 9 题真实模型：**连续两轮 9/9 通过**（2026-12-17）。
- 全量 43 题真实模型一轮：**41/43 通过**，2 题失败均为同义表述漏判（`享受至原核定期满`、`次日/无法确认`），已补充同义表述并单题复测通过；旧 31 题全量基线为 2026-12-16 的 30/31（1 题研究模式需登录跳过）。
- 引用支持度评审（Rubric v1，2026-12-16 旧基线，judge=`deepseek-chat`）：28 道问答 / **127 条结论**，`supported=123`、`partially_supported=2`、`unsupported=0`、`contradicted=0`、`uncited=2`；`supportedRate=96.9%`，`groundedRate=98.4%`，`unsupportedRate=0.0%`（P1 新题尚未重跑 judge）。
- 说明：机械校验按关键词组、禁用结论、`[E#]` 引用合法性与来源/时效状态判定，对同义表述敏感，已补充同义词但语义仍以人工抽检与 judge 报告为准；judge 与回答模型同源，仅作回归参考。

## 技术栈

| 层 | 技术 |
| --- | --- |
| 后端 | Java 21、Spring Boot 3、Spring AI、Spring Session Redis |
| 存储 | PostgreSQL 16 + pgvector、Redis 7、MinIO |
| 前端 | Vue 3、Vite、Axios、marked、DOMPurify |
| 测试 | JUnit 5、Mockito、Node Test Runner |

## 本地启动（干净环境可复现路径）

前置：JDK 21、Node.js 20+、Docker，以及可用的模型 API Key（`DASHSCOPE_API_KEY` 用于 Embedding 与通义模型，`DEEPSEEK_API_KEY` 用于默认回答模型）。抓取演示还需要能访问 `www.beijing.gov.cn`。

### 1. 启动依赖服务

```bash
docker compose -f deploy/compose.policy-local.yml up -d
```

包含 PostgreSQL（`127.0.0.1:55432`）、Redis（`127.0.0.1:56379`）、MinIO（`127.0.0.1:9000`，控制台 `9001`）。

### 2. 配置环境变量

```bash
cp .env.example .env   # .env 已被忽略，不要提交
```

至少填写：

```text
DASHSCOPE_API_KEY=...
DEEPSEEK_API_KEY=...
# 两个服务必须相同；可用 openssl rand -hex 16 生成
POLICY_INTERNAL_TOKEN=...
# 本地演示的管理员账号（首次启动自动创建/更新）
POLICY_AUTH_DEFAULT_ADMIN_USERNAME=...
POLICY_AUTH_DEFAULT_ADMIN_PASSWORD=...
```

### 3. 启动主应用（8123）

Git Bash 示例：

```bash
export JAVA_HOME=/e/JDK21   # Windows 本机路径按实际调整
set -a; . ./.env; set +a
./mvnw -q -Dmaven.test.skip=true spring-boot:run \
  -Dspring-boot.run.profiles=local,policy-local
```

首次启动会自动建 `policy_corpus` 表并执行已登记迁移（幂等），并校验 `t_embedding_profile`；账号/会话表按既有逻辑自动建表。后端地址：`http://127.0.0.1:8123/api`。

### 4. 启动抓取服务（8124）

另开终端，在仓库根目录执行（同样加载 `.env`，确保 `POLICY_INTERNAL_TOKEN` 与主应用一致）：

```bash
export JAVA_HOME=/e/JDK21
set -a; . ./.env; set +a
./mvnw -q -f policy-crawler/pom.xml spring-boot:run
```

抓取服务启动时由 Flyway 自动迁移 `policy_crawl`。如修改了抓取服务默认配置，也可通过 `POLICY_CRAWL_JDBC_URL`、`POLICY_AGENT_BASE_URL` 覆盖。

### 5. 启动前端

用户端（5173）：

```bash
cd frontend/user
npm install
npx vite --host 0.0.0.0 --port 5173 --strictPort
```

打开 `http://127.0.0.1:5173/`。

管理后台（5175，Art Design Pro，访问 `http://127.0.0.1:5175/admin/`，开发态也可通过用户端 `/admin` 代理访问）：

```bash
cd frontend/admin
npm install
npx vite --host 127.0.0.1 --port 5175 --strictPort
```

### 6. 演示：真实抓取 → 向量更新 → 发布核验 → 问答

干净环境资料库为空，先抓一批北京政策（抓取会写入 `policy_crawl` 与 MinIO 清单，向量更新才写入 `policy_corpus`）：

- **页面方式**：登录管理员 → 管理后台 → 数据采集 → 站点 `bjpolicy` → 开始抓取（建议 limit 10–15）→ 等待批次完成 → 在批次详情点击「触发向量更新」→ 查看「向量发布核验」中逐条 `PUBLISHED` 与摘要 `verified=true` → 回到首页询问该批次政策内容并查看引用。
- **脚本方式**（同一流程，退出码 0 表示抓取完成且发布核验通过）：

```bash
set -a; . ./.env; set +a
node evaluation/scripts/demo-vector-update.mjs --limit 10
```

脚本会打印 `runId`、抓取统计、`vectorStatus`、`publicationSummary` 与逐条目标核验结果；核心判据是主应用返回 `status=VERIFIED/verified=true`，而不是接口 HTTP 2xx。

## 测试与评测

```bash
# 后端测试（policy-checks；可选 POLICY_INGEST_TEST_DB=true 启用本机测试库集成用例）
cd policy-tong
export JAVA_HOME=/e/JDK21
./mvnw -q -Ppolicy-checks test

# 抓取模块测试（可选 POLICY_CRAWL_TEST_DB=true 启用本机 policy_crawl_test 集成用例）
./mvnw -q -f policy-crawler/pom.xml test

# 前端测试与构建
cd frontend/user
node --test src/api/*.test.js src/utils/*.test.js
npm run build

# 固定评测基线（需后端已启动；可加 --cases id1,id2 / --model 指定子集）
cd ..
node evaluation/scripts/policy-eval.mjs --model deepseek-flash

# 引用支持度评审（需先生成评测报告；Judge 参数可用 JUDGE_* 覆盖）
export DEEPSEEK_API_KEY=...
node evaluation/scripts/judge-citations.mjs --report evaluation/reports/<报告>.json

# 政策变更定向回归（读取 changes.json / apply-update 结果报告）
node evaluation/scripts/policy-update-eval.mjs --changes <changes.json>
```

CI（`.github/workflows/ci.yml`）只运行确定性检查：后端 `policy-checks`（含 pgvector service 集成测试）、抓取模块单元测试、脚本单测、前端测试与构建。真实模型评测与 judge 因需要外部 API 凭据与费用，保持手动执行。

## 项目结构

```text
src/main/java/io/github/heartfire/policytong/
  app/             PolicyApp 三模式 Skill 路由与流式回答
  controller/      PolicyController / AuthController / AdminController / ObservabilityController
  config/          模型注册表、写作类型、访问拦截、CORS
  policy/
    auth/          账号、密码哈希、限流、审计、会话过滤
    conversation/  对话记忆与归属隔离
    document/      对象存储（MinIO/本地）、资料库访问
    ingestion/     采集、清单校验、导入与 CLI
    parsing/       HTML 解析、附件解析与 MinerU 适配
    retrieval/     证据检索与混合召回
    runtime/       Redis 运行控制与 SSE 协调
    observability/ 运行指标记录
frontend/
  user/            用户端（Vue 3 + Vite：政策问答、公文写作）
  admin/           管理后台（Vue 3 + TypeScript + Art Design Pro：问答管理 / 数据采集）
policy-crawler/    独立政策抓取服务（站点抓取、调度、向量触发 API，管理界面统一在 frontend/admin）
deploy/            部署文件（Dockerfile、docker-compose）
evaluation/        固定评测题集与评测脚本（含 demo-vector-update.mjs 端到端演示脚本）
assets/            文档截图等静态资源
src/main/resources/
  skills/         内置 Prompt Skill（问答/深度思考/公文写作）
  db/             PostgreSQL 迁移脚本
```

## 边界与后续方向

- 当前语料以北京及区级政策为主；多城市扩展依赖来源清单与 `region` 字段，尚未实现按地区强过滤与完整历史版本检索。时效支持按 `asOf` 基准日软排序与标注，废止通知可在同一轮证据内关联被废止旧文件，但历史存量文档的 `region`/实施日期元数据未自动回填（新抓取生效），多数文档仍标为「库内未收录明确时效信息」。
- 评测包含机械校验与 LLM-as-judge 引用支持度脚本（Rubric v1），尚未接入多模型 A/B 与 CI 真实模型评测门禁；CI 只覆盖确定性检查，机械关键词判定对同义表述敏感，报告需结合人工抽检。
- 游客对话记忆为单实例进程内 30 分钟滑动窗口（重启后丢失）；登录账号每轮从 PostgreSQL 加载最近 20 条并持久化。多实例游客记忆、多租户、RBAC、生产级 SLA、Prometheus/告警、真实 token 成本统计未实现。
- 历史办事准备模块保留后端接口与数据，前端入口已撤下。
- 第三方公文写作行业包不随仓库分发；如需商用请自行确认相应许可。

## 许可证

[MIT](LICENSE)
