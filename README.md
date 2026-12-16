# 政策通 · 政策问答与写作助手

基于 Java 21、Spring Boot 3、Spring AI、PostgreSQL + pgvector、Redis、MinIO 和 Vue 3 的政策智能问答与公文写作应用。  
**面向多城市政策资料**：采集政策网页与附件 → 解析并版本化入库 → 混合检索与证据编号 → 带引用的流式回答 / 公文写作。当前已入库语料为北京及海淀政策，地区、来源与发布清单均为配置化数据，不绑定单一城市。

## 界面预览

### 问答与公文写作首页

![政策通首页，包含会话侧栏、问答输入框和示例问题](screenshots/home.png)

### 管理后台

![管理后台概览，包含政策数据、最近抓取批次和 AI 运行表现](screenshots/admin.png)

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

- **可追溯的采集入库链路**：内容寻址原件（MinIO + SHA-256）、清单校验（兼容 v1/v2）、HTML 结构化解析、附件（doc/docx/xls/xlsx/文本/正文图片）本地解析与 MinerU OCR 回落；版本、片段、向量与发布指针在短事务内切换，重复导入幂等。
- **混合检索与证据约束**：pgvector 余弦阈值 + 关键词 IDF 加权 + RRF 融合；针对文号/印发意图补版头版记片段，命中“上述人员/前款”自动补上一条；证据总预算 18,000 字符并编号 `[E#]`，无证据时直接返回资料缺口、不调用模型。
- **版本元数据进入回答链路**：`document_no / issuing_organs / region / category / written_date / publish_date / implementation_date / abolition_date / validity_status` 从清单入库并随检索返回；内部字段与效力枚举不直接暴露给用户，仅在明确提问时用自然语言作答。
- **三种模式**：快速回答（游客可用）、深度思考（登录后、仅基于已入库资料分析）、公文写作（文种白名单，事实只取用户素材，缺失项标【待补】）。
- **运行治理与安全**：Redis Lua 会话互斥/全局并发/租约，SSE 有界线程池、超时与断连取消；PBKDF2 密码哈希、登录注册 Redis 限流、认证审计、CSRF 确认头、Spring Session Redis；`traceId=runId` 日志与 Redis 运行指标。
- **评测与回归**：31 道固定评测题覆盖材料、资格、资格追问、新旧政策、资料缺失、跨区、附件取证、时效、深度分析、公文写作等类目；脚本解析 SSE 校验完成状态、关键词组、禁用结论、引用合法性与来源/时效状态，并配套 LLM-as-judge 引用支持度评审（Rubric v1）。后端 `policy-checks` 全量 164 项（含 59 项环境依赖跳过）。

## 一次改动案例（可作为面试讲解主线）

**问题**：问某通知的文号、发文机关或发布日期时，回答只能给出标题，或把效力一律当成 `UNKNOWN`。

**排查**：检索 SQL 只返回正文片段与标题，版本表已有信息未被查询带出；`evidenceDocument` 中两处硬编码 `UNKNOWN` 掩盖了真实元数据。

**改动**：
1. 新增 `V003__version_metadata.sql`，补充版本元数据列并回填存量；附件版本继承父政策的地区/机关/日期/效力（不继承文号）。
2. 5 条检索/扩展 SQL 统一带出版本元数据，移除硬编码；`PolicyApp` 的 `sources` SSE 同步透出。
3. Skill 收紧用户侧措辞：只回答用户问到的内容，不带内部字段名、原始枚举和未询问的免责话术。

**验证**：真实问答复现文号、机关与发布日期；集成测试覆盖元数据入库与检索透出。

## 评测结果（2026-12-16，`deepseek-flash`）

- 语料快照：本机 191 篇已发布文档 / 10,317 个片段 / 90 个已索引附件。
- 机械校验：**30 / 31 通过，0 失败，1 跳过**（研究模式需登录），覆盖材料、资格、资格追问、新旧政策、资料缺失、跨区、附件取证、时效等类目；时效类目 5/5 通过。
- 说明：机械校验按关键词组、禁用结论、`[E#]` 引用合法性与来源/时效状态判定，对同义表述敏感；本轮全量运行中曾出现语义正确但同义词未收录的误判，已补充词表。
- 引用支持度评审（Rubric v1，judge=`deepseek-chat`）：28 道问答 / **127 条结论**，`supported=123`、`partially_supported=2`、`unsupported=0`、`contradicted=0`、`uncited=2`；`supportedRate=96.9%`，`groundedRate=98.4%`，`unsupportedRate=0.0%`。
  - 此前基线的 2 条引用编号错配（`qa-approval-process` 的 E9、`qa-maxed-period` 的 E13）已通过证据去重、引用规则收紧与确定性引用修正修复，`unsupported` 从 2 降为 0。
  - 2 条 `partially_supported` 为回答表述略强于所引证据；2 条 `uncited` 为过渡安排等说明性结论未挂引用。
  - Judge 与回答模型同源，结果用于回归参考，语义准确性仍需结合报告人工抽检。

## 技术栈

| 层 | 技术 |
| --- | --- |
| 后端 | Java 21、Spring Boot 3、Spring AI、Spring Session Redis |
| 存储 | PostgreSQL 16 + pgvector、Redis 7、MinIO |
| 前端 | Vue 3、Vite、Axios、marked、DOMPurify |
| 测试 | JUnit 5、Mockito、Node Test Runner |

## 本地启动

### 1. 启动依赖服务

```bash
docker compose -f compose.policy-local.yml up -d
```

包含 PostgreSQL（`127.0.0.1:55432`）、Redis（`127.0.0.1:56379`）、MinIO（`127.0.0.1:9000`，控制台 `9001`）。

### 2. 配置环境变量

复制 `.env.example` 为 `.env`（不要提交到 Git），填写模型 API Key：

```bash
cp .env.example .env
```

```text
DASHSCOPE_API_KEY=...
DEEPSEEK_API_KEY=...
```

可选账号安全配置：`POLICY_AUTH_REGISTER_ENABLED`、`POLICY_AUTH_LOGIN_MAX_FAILURES`、`POLICY_AUTH_LOCK_MINUTES`、`POLICY_AUTH_REGISTER_MAX_PER_HOUR`。

默认管理员账号通过本地配置项 `policy.auth.default-admin-username` / `policy.auth.default-admin-password`（或环境变量 `POLICY_AUTH_DEFAULT_ADMIN_USERNAME` / `POLICY_AUTH_DEFAULT_ADMIN_PASSWORD`）提供，不写入仓库与文档；未配置时启动引导跳过。

### 3. 启动后端

Git Bash 示例：

```bash
cd bo-ai-agent
export JAVA_HOME=/e/JDK21   # Windows 本机路径按实际调整
set -a; . ./.env; set +a
./mvnw -q -Dmaven.test.skip=true spring-boot:run \
  -Dspring-boot.run.profiles=local,policy-local
```

后端地址：`http://127.0.0.1:8123/api`。

### 4. 启动前端

```bash
cd bo-ai-agent-frontend
npm install
npx vite --host 0.0.0.0 --port 5173 --strictPort
```

打开 `http://127.0.0.1:5173/`。

## 测试与评测

```bash
# 后端核心测试（可选启用真实测试库/Redis/MinIO 集成）
cd bo-ai-agent
export JAVA_HOME=/e/JDK21
./mvnw -q -Ppolicy-checks test

# 前端测试与构建
cd bo-ai-agent-frontend
node --test src/api/*.test.js src/utils/*.test.js
npm run build

# 固定评测基线（需后端运行）
cd ..
node scripts/policy-eval.mjs --model deepseek-flash

# 引用支持度评审（需先生成评测报告；Judge 参数可用 JUDGE_* 覆盖）
export DEEPSEEK_API_KEY=...
node scripts/judge-citations.mjs --report eval/reports/<报告>.json
```

## 项目结构

```text
src/main/java/com/xinhuo/boaiagent/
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
bo-ai-agent-frontend/  Vue 3 前端（首页问答、引用面板、写作模式、只读管理后台）
policy-crawler/    独立政策抓取模块
src/main/resources/
  skills/         内置 Prompt Skill（问答/深度思考/公文写作）
  db/             PostgreSQL 迁移脚本
eval/              固定评测题集
scripts/           评测脚本
```

## 边界与后续方向

- 当前语料以北京/海淀政策为主；多城市扩展依赖来源清单与 `region` 字段，尚未实现按地区强过滤与历史版本检索。时效已支持按 `asOf` 基准日软排序与标注，但库内多数文档缺少实施/废止日期，只能标为「库内未收录明确时效信息」。
- 评测包含机械校验与 LLM-as-judge 引用支持度脚本（Rubric v1），尚未接入多模型 A/B 与 CI 评测门禁（CI 仅运行后端测试与前端测试/构建）。
- 游客对话记忆为单实例进程内 30 分钟滑动窗口（重启后丢失）；登录账号每轮从 PostgreSQL 加载最近 20 条并持久化。多实例游客记忆、多租户、RBAC、生产级 SLA、Prometheus/告警、真实 token 成本统计未实现。
- 历史办事准备模块保留后端接口与数据，前端入口已撤下。
- 第三方公文写作行业包不随仓库分发；如需商用请自行确认相应许可。

## 许可证

[MIT](LICENSE)
