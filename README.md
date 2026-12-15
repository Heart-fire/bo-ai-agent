# 政策通 · 北京政策问答与写作助手

基于 Java 21、Spring Boot 3、Spring AI、PostgreSQL + pgvector、Redis、MinIO 和 Vue 3 的政策问答与公文写作应用。

## 功能特性

- **快速回答**：游客可用，基于已入库政策资料检索（pgvector 向量 + 关键词 RRF + 条款补充），回答附 `[E#]` 引用，可打开原文面板查看摘录、官方链接与追溯信息；无证据时不调用模型。
- **深度思考**：登录后使用，基于同一知识库做条件、材料与风险分析；不调用联网搜索或通用工具循环，避免不可控输出。
- **公文写作**：工具栏「写作」技能与文种选择（通用公文、通知、请示、报告、函、会议纪要、讲话稿），按公文规范起草，事实仅来自用户素材，缺失项标注【待补】。
- **账号与会话安全**：PBKDF2 密码哈希、登录/注册 Redis Lua 限流、认证审计、CSRF 确认头、Spring Session Redis 分布式会话、路径登录拦截与游客/账号记忆隔离。
- **模型路由**：配置驱动模型清单（通义千问系列 + DeepSeek），支持每请求模型切换，不修改共享默认配置。
- **数据链路**：政策网页与附件限速采集、内容哈希原件写入 MinIO、清单校验、HTML 结构化解析、附件（docx/doc/xlsx/xls/文本/扫描 PDF/正文图片）解析与 MinerU OCR、版本/片段/向量发布指针事务与并发任务队列。
- **运维基础**：Redis 互斥/并发名额/租约的运行控制、SSE 超时取消、traceId 日志与 Redis 运行指标、固定评测基线脚本。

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

在项目根目录创建 `.env`（不要提交到 Git），参考需要：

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

## 测试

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
```

## 项目结构

```text
src/main/java/com/xinhuo/boaiagent/
  app/             PolicyApp 三模式 Skill 路由与流式回答
  controller/      PolicyController / AuthController / ObservabilityController
  config/          模型注册表、写作类型、访问拦截、CORS
  policy/
    auth/          账号、密码哈希、限流、审计、会话过滤
    conversation/  对话记忆与归属隔离
    document/      对象存储（MinIO/本地）、资料库访问
    ingestion/     采集、清单校验、导入与 CLI
    parsing/       HTML 解析与 MinerU 适配
    retrieval/     证据检索与混合召回
    runtime/       Redis 运行控制与 SSE 协调
    observability/ 运行指标记录
bo-ai-agent-frontend/  Vue 3 前端（首页问答、引用面板、写作模式）
src/main/resources/
  skills/         内置 Prompt Skill（问答/分析/公文写作）
  db/             PostgreSQL 迁移脚本
eval/             固定评测题集
scripts/          评测脚本
```

## 说明与边界

- 历史办事准备模块保留后端接口与数据，前端入口已撤下。
- 登录会话与运行指标依赖 Redis；本地生成文件与日志在 `tmp/`（已忽略）。
- 模型效果、OCR 解析与多租户权限仍在持续完善，不承诺生产级 SLA。
- 第三方公文写作行业包不随仓库分发；如需商用请自行确认相应许可。
