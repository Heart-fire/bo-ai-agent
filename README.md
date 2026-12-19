<p align="center">
  <img src="assets/logo.svg" width="96" alt="PolicyTong logo" />
</p>

<h1 align="center">政策通 · PolicyTong</h1>

<p align="center">面向政务政策资料的智能问答与公文写作助手</p>

<p align="center">
  <a href="https://github.com/Heart-fire/policy-tong/actions/workflows/ci.yml"><img src="https://github.com/Heart-fire/policy-tong/actions/workflows/ci.yml/badge.svg" alt="CI" /></a>
  <img src="https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white" alt="Java 21" />
  <img src="https://img.shields.io/badge/Spring%20Boot-3.4-6DB33F?logo=springboot&logoColor=white" alt="Spring Boot 3.4" />
  <img src="https://img.shields.io/badge/Vue-3-4FC08D?logo=vue.js&logoColor=white" alt="Vue 3" />
  <img src="https://img.shields.io/badge/License-MIT-blue.svg" alt="License: MIT" />
</p>

> 采集政策网页与附件 → 解析与版本化入库 → 混合检索与证据编号 → 带引用的流式回答 / 公文写作。
>
> 每条回答只依据可核对的公开政策资料，尽量附上原文依据；资料没有写明的部分直接说明缺口，不自行推测。

**PolicyTong** is an open-source AI assistant for Chinese government policy Q&A and official document drafting. It crawls policy pages and attachments, parses and versions them, builds a hybrid retrieval corpus with citation tracking, and answers with streamed, evidence-backed responses.

---

## ✨ 核心能力

| 能力 | 说明 |
| --- | --- |
| **带引用的政策问答** | 快速回答与深度思考两种模式；回答按 `[E#]` 引用原文片段，支持打开原文预览并高亮引用段落；无证据时不调用模型，直接返回资料缺口 |
| **资格初核与材料清单** | 内置在问答流程中：信息不足先追问关键条件；条件充分时给出「初步符合 / 不符合 / 暂不能判断」，逐项列明条件判断和所需材料，并标注依据 |
| **公文写作** | 支持通知、请示、报告、函、会议纪要、讲话稿等文种；事实只来自用户提供的素材，缺失项明确标注 `【待补】` |
| **采集 / 解析 / 向量解耦** | 抓取服务只负责下载与写 Capture Manifest；附件解析独立服务只做解析入库；主应用按 PARSE → VECTOR 阶段任务执行分块、向量化与发布，管理后台可手动启停 |
| **可追溯的版本化入库** | 原件按内容寻址存入 MinIO；清单校验、HTML 结构化解析、附件（doc/docx/xls/xlsx/pdf/图片）本地解析 + MinerU OCR 回落；版本、片段、向量与发布指针短事务切换，重复导入幂等 |
| **混合检索** | pgvector 余弦相似度 + 关键词 IDF 加权 + 三路 RRF（改写查询 / 原问题 / 关键词）；针对短通知、资金条件类问题、文号版头版记与「上述人员 / 前款」等做条款扩展 |
| **时效与废止关联** | 支持按基准日软排序与标注；同一轮证据内可将废止通知与被废止旧文件关联，区域、文号、机关、成文/发布/实施日期等元数据随证据返回 |
| **管理后台** | 基于 Art Design Pro：概览与库容量、站点管理（新增/编辑）、附件解析、快照、存储对象、用户与运行记录；站点抓取、解析、向量导入集中控制 |
| **评测与回归** | 固定评测题集 + 脚本化自动校验 + LLM-as-judge 引用支持度评审；CI 运行后端 / 抓取 / 脚本 / 前端确定性检查 |

## 📸 界面预览

**用户端 · 政策问答**

![政策通首页，包含会话侧栏、问答输入框和示例问题](assets/screenshots/home.png)

**管理后台 · 数据概览**

![管理后台概览，包含政策数据、最近抓取批次和 AI 运行表现](assets/screenshots/admin.png)

## 🏗 系统架构

```mermaid
flowchart LR
    SRC["政策网站与附件"] --> CRAWL["policy-crawler :8124<br/>站点配置 / 限速抓取 / 原件下载"]
    CRAWL --> RAW[(MinIO<br/>raw 原件与附件)]
    CRAWL --> CRAWLDB[(PostgreSQL policy_crawl<br/>站点 / 批次 / Capture Manifest)]

    CRAWLDB --> PARSE["主应用管线任务 PARSE"]
    RAW --> PARSE
    PARSE --> PARSER["attachment-parser<br/>附件解析 worker"]
    PARSER --> PARSED[(policy_corpus<br/>PARSED 版本与片段)]

    PARSED --> VECTOR["主应用管线任务 VECTOR<br/>PolicyChunker 分块 + Embedding"]
    VECTOR --> CORPUS[(PostgreSQL + pgvector<br/>版本 / 片段 / 向量 / 发布指针)]

    USER["用户端 :5173<br/>Vue 3"] --> RET["混合检索<br/>pgvector + 关键词 + RRF<br/>证据编号 E1..En"]
    CORPUS --> RET
    RET --> LLM["DeepSeek / 通义千问"]
    LLM --> USER

    ADMIN["管理后台 :5175 /admin/<br/>Art Design Pro"] --> API["PolicyTong API :8123/api"]
    API --> CRAWL
    API --> PARSE
    API --> VECTOR
```

**服务拆分**

| 模块 | 端口 | 职责 |
| --- | --- | --- |
| 主应用（Spring Boot） | `8123`（`/api`） | 问答、写作、检索、账号与后台 API、PARSE / VECTOR 管线任务、向量发布 |
| `policy-crawler`（Spring Boot） | `8124` | 站点抓取、调度、附件下载、Capture Manifest 落库；只提供 API |
| `attachment-parser`（Spring Boot Worker） | 无 HTTP 端口 | 定时领取 `PARSE_ATTACHMENT` 任务，解析附件并写入 `PARSED` 版本与片段，不做向量化 |
| `frontend/user`（Vue 3 + Vite） | `5173` | 用户端问答与公文写作 |
| `frontend/admin`（Vue 3 + TS + Art Design Pro） | `5175`（`/admin/`） | 管理后台 |

## 🛠 技术栈

| 层 | 技术 |
| --- | --- |
| 后端 | Java 21、Spring Boot 3.4、Spring AI 1.1、Maven |
| 数据与存储 | PostgreSQL 16 + pgvector、Redis 7、MinIO、Flyway |
| 前端 | Vue 3、Vite、Element Plus、TypeScript（管理后台）、Art Design Pro |
| 测试与评测 | JUnit 5、Mockito、Node Test Runner、SSE 评测脚本、LLM-as-judge |

## 🚀 快速开始

### 方式一：Docker Compose（推荐）

一条命令启动全栈：PostgreSQL(pgvector) + Redis + MinIO + 主应用 + 抓取服务 + 附件解析 worker + 前端（用户端与管理后台）。

**前置要求**

- Docker Desktop / Docker Engine 24+，含 Docker Compose v2
- 模型 API Key：`DASHSCOPE_API_KEY`（Embedding 与通义模型）、`DEEPSEEK_API_KEY`（默认回答模型）
- 抓取演示需能访问 `www.beijing.gov.cn`

**1. 克隆并配置环境变量**

```bash
git clone https://github.com/Heart-fire/policy-tong.git
cd policy-tong
cp .env.example .env   # .env 已被 .gitignore 忽略，请勿提交真实密钥
```

至少填写以下配置项（完整列表见 `.env.example`）：

```dotenv
DASHSCOPE_API_KEY=...
DEEPSEEK_API_KEY=...
# 主应用与抓取服务必须一致，可自行生成随机字符串
POLICY_INTERNAL_TOKEN=...
# 首次启动引导创建的管理员账号；不配置则跳过引导创建
POLICY_AUTH_DEFAULT_ADMIN_USERNAME=...
POLICY_AUTH_DEFAULT_ADMIN_PASSWORD=...
```

**2. 启动全栈**

```bash
docker compose -f deploy/docker-compose.yml up -d --build
```

**3. 访问**

| 入口 | 地址 |
| --- | --- |
| 用户端 | http://localhost:5173/ |
| 管理后台 | http://localhost:5173/admin/ |
| MinIO 控制台 | http://localhost:9001/（`policy_minio` / `policy_minio_dev`） |

**说明**

- 容器组成：`web`（nginx，统一入口并反代 `/api`）、`app`、`policy-crawler`、`attachment-parser`、`postgres`、`redis`、`minio`；数据卷为 `postgres-data` / `redis-data` / `minio-data`，重启保留数据，`down -v` 才会清空。
- Compose 会显式把容器内 DB、Redis、MinIO 地址指向内置容器，`.env` 中本机/远程的地址配置不会影响容器；`env_file` 只负责传入模型 Key、`POLICY_INTERNAL_TOKEN`、管理员引导账号等。
- 首次启动自动完成数据库初始化与迁移（含抓取独立库 `policy_crawl`）以及 MinIO bucket 惰性创建。
- 默认**不开启**定时抓取与批量向量化，空库启动不会产生 Embedding 费用；问答时仍会按需调用模型/Embedding。空库回答会给出资料缺口提示，完整演示需执行下方「真实抓取 → 解析 → 向量入库 → 问答」。
- 常用命令：

```bash
docker compose -f deploy/docker-compose.yml logs -f app   # 查看日志
docker compose -f deploy/docker-compose.yml up -d --build # 更新代码后重建
docker compose -f deploy/docker-compose.yml down          # 停止（保留数据卷）
```

### 方式二：本地开发

前置要求：JDK 21、Node.js 20+、Docker（仅用于启动本地依赖）。

**1. 启动本地依赖（PostgreSQL 55432 / Redis 56379 / MinIO 9000、控制台 9001）**

```bash
docker compose -f deploy/compose.policy-local.yml up -d
```

**2. 配置环境变量**

```bash
cp .env.example .env   # 填写模型 Key、POLICY_INTERNAL_TOKEN、管理员引导账号等
```

本地开发使用 `local,policy-local` profile，数据源与 Redis 已固定指向 `compose.policy-local.yml` 暴露的本机端口，无需在 `.env` 填写 `DB_URL` / `REDIS_HOST`。抓取库需手动创建一次：

```bash
docker exec bo-policy-local-postgres-1 psql -U policy_dev -d postgres -c "CREATE DATABASE policy_crawl"
```

**3. 启动主应用（8123）**

```bash
set -a; . ./.env; set +a
./mvnw -q -Dmaven.test.skip=true spring-boot:run \
  -Dspring-boot.run.profiles=local,policy-local
```

首次启动会自动初始化 `policy_corpus` 相关表与迁移。后端地址：`http://127.0.0.1:8123/api`。

**4. 启动抓取服务（8124）**

另开终端，在仓库根目录执行（同样加载 `.env`，确保 `POLICY_INTERNAL_TOKEN` 一致）：

```bash
set -a; . ./.env; set +a
./mvnw -q -f policy-crawler/pom.xml spring-boot:run
```

抓取服务启动时由 Flyway 自动迁移 `policy_crawl` 库。

**5. 启动附件解析服务**

另开终端：

```bash
set -a; . ./.env; set +a
./mvnw -q -f attachment-parser/pom.xml spring-boot:run
```

> Windows Git Bash 下请按实际路径设置 `JAVA_HOME`；Windows 原生命令行可使用 `mvnw.cmd`。

**6. 启动前端**

**用户端（5173）**

```bash
cd frontend/user
npm install
npm run dev -- --host 0.0.0.0 --port 5173 --strictPort
```

打开 `http://127.0.0.1:5173/`。

**管理后台（5175）**

```bash
cd frontend/admin
npm install
npm run dev -- --host 127.0.0.1 --port 5175 --strictPort
```

打开 `http://127.0.0.1:5175/admin/`；开发态也可通过用户端 `http://127.0.0.1:5173/admin/` 代理访问。

### 演示：真实抓取 → 解析 → 向量入库 → 问答

- **页面方式**：登录管理员 → 管理后台 → 数据采集 → 站点 `bjpolicy` → 开始抓取 → 等待批次完成 → 在站点详情依次点击「开始解析」「开始向量导入」→ 完成后回首页提问并查看引用原文。
- **脚本方式**（退出码 0 表示抓取完成且发布核验通过）：

```bash
set -a; . ./.env; set +a
node evaluation/scripts/demo-vector-update.mjs --limit 10
```

## 🔧 主要配置项

所有敏感配置只通过环境变量或本地 `.env` 注入，仓库仅保留 `.env.example`。

| 配置键 | 说明 |
| --- | --- |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | 主应用 PostgreSQL 连接 |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | Redis 连接与会话 / 运行治理 |
| `DASHSCOPE_API_KEY` / `DASHSCOPE_MODEL` | Embedding 与通义模型 |
| `DEEPSEEK_API_KEY` / `DEEPSEEK_BASE_URL` / `DEEPSEEK_MODEL` | 默认回答模型 |
| `POLICY_INTERNAL_TOKEN` | 主应用与抓取服务内部触发接口共享令牌 |
| `POLICY_AUTH_DEFAULT_ADMIN_USERNAME` / `POLICY_AUTH_DEFAULT_ADMIN_PASSWORD` | 首次启动引导管理员账号 |
| `POLICY_CRAWL_JDBC_URL` / `POLICY_AGENT_BASE_URL` | 抓取服务数据库与主应用地址覆盖 |
| `MINIO_ENDPOINT` / `MINIO_ACCESS_KEY` / `MINIO_SECRET_KEY` | MinIO 原件存储 |
| `MINERU_API_TOKEN` | 可选，扫描件 OCR 外部解析 |

## 🧪 测试与评测

```bash
# 后端测试（policy-checks；设置 POLICY_INGEST_TEST_DB=true 可启用本机测试库集成用例）
./mvnw -q -Ppolicy-checks test

# 抓取模块测试
./mvnw -q -f policy-crawler/pom.xml test

# 前端测试与构建
cd frontend/user
node --test src/api/*.test.js src/utils/*.test.js
npm run build

# 管理后台构建
cd ../admin
npx vite build

# 固定评测基线（需后端已启动；可追加 --cases id1,id2 / --model 指定子集）
cd ../..
node evaluation/scripts/policy-eval.mjs --model deepseek-flash

# 引用支持度评审（需先生成评测报告）
node evaluation/scripts/judge-citations.mjs --report evaluation/reports/<report>.json
```

CI（`.github/workflows/ci.yml`）只运行确定性检查：后端 `policy-checks`（含 pgvector 集成测试）、抓取模块单元测试、脚本单测、前端测试与构建。真实模型评测与 judge 需要外部 API 凭据与费用，保持手动执行。

当前评测基线（2026-12-17，`deepseek-flash`）：43 题真实模型全量 41/43 通过；引用支持度评审（旧基线，Rubric v1）`supportedRate=96.9%`、`unsupportedRate=0.0%`。机械校验对同义表述敏感，结果需结合人工抽检与 judge 报告。

## 📁 项目结构

```text
.
├── src/main/java/io/github/heartfire/policytong/
│   ├── app/              PolicyApp 三模式路由与流式回答
│   ├── controller/       问答 / 认证 / 管理后台 / 可观测性接口
│   ├── policy/
│   │   ├── admin/        管理后台聚合服务与抓取服务客户端
│   │   ├── auth/         账号、密码哈希、限流、审计与会话
│   │   ├── chat/         会话、收藏、反馈
│   │   ├── chunking/     PolicyChunker 分块策略
│   │   ├── conversation/ 对话记忆与归属隔离
│   │   ├── document/     对象存储、资料库访问、版本与发布
│   │   ├── ingestion/    管线任务、清单校验、导入与 CLI
│   │   ├── parsing/      HTML / 附件解析与 MinerU 适配
│   │   ├── preparation/  历史办事准备模块（接口保留）
│   │   ├── retrieval/    混合检索与证据服务
│   │   └── runtime/      Redis 运行控制与 SSE 协调
│   └── rag/              向量库与 RAG 配置
├── src/main/resources/
│   ├── skills/           内置 Prompt Skill（快速回答 / 深度思考 / 公文写作）
│   └── db/               PostgreSQL 迁移脚本
├── policy-crawler/       独立抓取服务（站点抓取、调度、Manifest API）
├── attachment-parser/    独立附件解析服务（定时 worker，仅解析入库）
├── frontend/
│   ├── user/             用户端（Vue 3 + Vite）
│   └── admin/            管理后台（Vue 3 + TS + Art Design Pro）
├── evaluation/           固定评测题集、评测脚本与演示脚本
├── deploy/               Dockerfile、nginx 配置、全栈 docker-compose 与本地依赖 compose
└── assets/               README 截图与 logo
```

## 🗺 Roadmap & 已知边界

- [x] 采集 / 解析 / 向量三阶段解耦，支持页面与任务启停
- [x] 版本化资料库、混合检索、证据编号与原文预览
- [x] 资格初核与材料清单内置到问答模式
- [x] 管理后台统一站点、附件、快照与存储管理
- [ ] 更多城市/站点抓取适配器与按地区强过滤
- [ ] 历史存量文档 `region` / 实施日期元数据自动回填
- [ ] 多模型 A/B 与真实模型评测门禁
- [ ] 多实例游客记忆、多租户、RBAC、Prometheus/告警与 token 成本统计

已知限制：
- 当前语料以北京及区级政策为主，多城市扩展依赖配置化来源清单；时效支持按基准日软排序与标注，废止通知可关联同轮证据内被废止文件。
- 游客对话记忆为单实例进程内 30 分钟滑动窗口（重启后丢失）；登录账号每轮从 PostgreSQL 加载最近 20 条并持久化。
- 历史办事准备模块保留后端接口与数据，前端入口已撤下。
- 第三方公文写作行业包不随仓库分发；如需商用请自行确认相应许可。

## 🤝 贡献指南

欢迎提交 Issue 与 Pull Request：

1. Fork 本仓库并创建功能分支，例如 `feat/site-adapter-xxx` 或 `fix/retrieval-xxx`。
2. 保持改动聚焦；涉及后端/抓取/前端时请补充或更新对应测试。
3. 提交前在本地运行相关测试与构建，并确认不提交 `.env`、密钥或本地个人数据。
4. 在 PR 中说明问题背景、复现路径、改动点与验证结果。

## 🙏 致谢

- 管理后台基于开源模板 [Art Design Pro](https://github.com/Daymychen/art-design-pro)（MIT）改造。
- 分块策略设计参考了 [WeKnora](https://github.com/Tencent/WeKnora) 的分块设计思路。
- 使用 Spring Boot、Spring AI、PostgreSQL + pgvector、Redis、MinIO、Element Plus、Vue 等开源项目。

## 📄 License

本项目基于 [MIT License](LICENSE) 开源。
