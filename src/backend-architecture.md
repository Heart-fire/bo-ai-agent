> 历史文档：2026-11-29 起不再代表当前实现。最新组件关系见 [系统架构图](../docs/policy-agent/系统架构图.md)，调用流程见 [主流程图](../docs/policy-agent/主流程图.md)，进度见 [功能清单](../docs/policy-agent/功能清单与开发顺序.md)。以下内容保留供历史对照。

# 政策通 AI Agent 后端架构图

本文档用于说明政策通 AI Agent 的后端整体架构。项目基于 Spring Boot 3 + Spring AI 构建，核心能力包括政策问答、RAG 检索增强、SSE 流式输出、研究 Agent 工具调用、多轮会话记忆和输入安全防护。

## 1. 系统整体架构

```mermaid
flowchart TB
    User["用户<br/>浏览器 / 移动端"]
    Frontend["Vue 3 前端<br/>政策问答 / 深度分析 / 文档展示 / 报告下载"]
    Nginx["Nginx<br/>静态资源托管 / API 反向代理"]

    subgraph Backend["Spring Boot 后端服务 Port 8123"]
        Controller["PolicyController<br/>SSE 接口 / 文件下载 / 模型选择"]
        Guard["InputGuard<br/>三层输入安全防护"]
        PolicyApp["PolicyApp<br/>政策问答核心应用"]
        ResearchAgent["ResearchAgent<br/>深度研究智能体"]
        ModelRoute["ModelRouteConfig<br/>多模型路由"]
        RAG["RAG 检索增强层<br/>文档加载 / 文本切分 / 查询重写 / 向量检索"]
        Memory["Chat Memory<br/>多轮会话记忆"]
        Tools["Tools<br/>网页搜索 / 网页抓取 / PDF 生成 / 文件操作"]
    end

    subgraph ModelServices["AI 模型服务"]
        DashScope["DashScope / Qwen"]
        DeepSeek["DeepSeek"]
        BigModel["智谱 BigModel"]
    end

    subgraph Storage["数据存储"]
        PostgreSQL["PostgreSQL<br/>会话持久化 / PgVector 备用"]
        Redis["Redis<br/>本地会话缓存"]
        PolicyDocs["政策 Markdown 文档<br/>知识库原始资料"]
    end

    subgraph MCP["能力扩展"]
        ImageMcp["bo-image-search-mcp-server<br/>图片搜索 MCP 服务"]
        Pexels["Pexels API"]
    end

    User --> Frontend
    Frontend --> Nginx
    Nginx --> Controller
    Controller --> Guard
    Guard --> PolicyApp
    Guard --> ResearchAgent
    PolicyApp --> ModelRoute
    ResearchAgent --> ModelRoute
    ModelRoute --> DashScope
    ModelRoute --> DeepSeek
    ModelRoute --> BigModel
    PolicyApp --> RAG
    RAG --> PolicyDocs
    RAG --> PostgreSQL
    PolicyApp --> Memory
    Memory --> Redis
    Memory --> PostgreSQL
    ResearchAgent --> Tools
    Tools --> BigModel
    Tools --> ImageMcp
    ImageMcp --> Pexels
```

## 2. 核心模块分层

```mermaid
flowchart LR
    subgraph API["接口层"]
        PC["PolicyController"]
        SSE1["GET /api/ai/policy_app/chat/sse"]
        SSE2["GET /api/ai/research/chat"]
        FileApi["GET /api/ai/files/{filename}"]
    end

    subgraph Security["安全层"]
        InputGuard["InputGuard"]
        Keyword["KeywordBlacklistGuard"]
        Intent["IntentRecognitionGuard"]
        Cross["CrossValidationGuard"]
    end

    subgraph App["应用层"]
        PolicyApp["PolicyApp"]
        ResearchAgent["ResearchAgent"]
    end

    subgraph Agent["Agent 抽象层"]
        BaseAgent["BaseAgent"]
        ReActAgent["ReActAgent"]
        ToolCallAgent["ToolCallAgent"]
    end

    subgraph Capability["能力层"]
        RAG["RAG Advisor / VectorStore"]
        Memory["ChatMemory"]
        Tools["ToolCallback 工具集"]
        Route["多模型路由"]
    end

    PC --> SSE1
    PC --> SSE2
    PC --> FileApi
    PC --> InputGuard
    InputGuard --> Keyword --> Intent --> Cross
    InputGuard --> PolicyApp
    InputGuard --> ResearchAgent
    ResearchAgent --> ToolCallAgent --> ReActAgent --> BaseAgent
    PolicyApp --> RAG
    PolicyApp --> Memory
    PolicyApp --> Route
    ResearchAgent --> Tools
    ResearchAgent --> Route
```

## 3. 政策问答链路

政策问答是项目的主流程，重点解决“用户提出政策问题后，如何结合知识库和上下文生成可靠回答”。

```mermaid
sequenceDiagram
    participant U as 用户
    participant F as Vue 前端
    participant C as PolicyController
    participant G as InputGuard
    participant A as PolicyApp
    participant Q as QueryRewriter
    participant R as RAG / VectorStore
    participant M as ChatModel
    participant CM as ChatMemory

    U->>F: 输入政策问题
    F->>C: SSE 请求 /policy_app/chat/sse
    C->>G: 输入安全检查
    G-->>C: SAFE / BLOCKED
    alt 输入被拦截
        C-->>F: SSE 返回拦截提示
    else 输入安全
        C->>A: doChatByStream(message, chatId, model)
        A->>CM: 读取历史会话
        A->>Q: 查询重写
        Q-->>A: 改写后的检索问题
        A->>R: 检索政策知识库
        R-->>A: 相关政策片段
        A->>M: 携带上下文生成回答
        M-->>A: 流式 token
        A-->>C: Flux 流式内容
        C-->>F: SSE 实时返回
        A->>CM: 保存本轮会话
    end
```

## 4. 深度研究 Agent 链路

研究 Agent 用于处理更复杂的调研任务。它不只是回答问题，还会通过工具完成搜索、抓取、整理和报告生成。

```mermaid
flowchart TB
    Start["用户提出研究任务"]
    Controller["PolicyController<br/>/research/chat"]
    Guard["InputGuard 安全检查"]
    Agent["ResearchAgent"]
    Plan["ReAct 推理循环<br/>思考 -> 行动 -> 观察"]
    Search["WebSearchTool<br/>搜索资料"]
    Scrape["WebScrapingTool<br/>抓取网页正文"]
    FileTool["FileOperationTool<br/>整理中间文件"]
    Pdf["PDFGenerationTool<br/>生成研究报告"]
    Terminate["TerminateTool<br/>结束任务"]
    SSE["SSE 流式返回<br/>过程 + 结果 + 报告地址"]

    Start --> Controller --> Guard --> Agent
    Agent --> Plan
    Plan --> Search
    Plan --> Scrape
    Plan --> FileTool
    Plan --> Pdf
    Plan --> Terminate
    Search --> Plan
    Scrape --> Plan
    FileTool --> Plan
    Pdf --> SSE
    Terminate --> SSE
```

## 5. 输入安全防护架构

政策问答场景需要防止 Prompt Injection、越权诱导和系统提示词泄露。项目采用三层输入防护：先快筛，再用模型判断，最后对可疑输入做交叉验证。

```mermaid
flowchart TB
    Input["用户输入"]
    Keyword["第一层<br/>关键词黑名单<br/>正则匹配<br/>耗时约 0ms"]
    Intent["第二层<br/>AI 意图识别<br/>判断是否为注入/越权诱导"]
    Decision{"是否可疑"}
    Cross["第三层<br/>多模型交叉验证<br/>DashScope + DeepSeek<br/>30s 超时保护"]
    Safe["放行业务处理"]
    Block["阻断并返回友好提示"]

    Input --> Keyword
    Keyword -->|命中恶意规则| Block
    Keyword -->|未命中| Intent
    Intent -->|明确安全| Safe
    Intent -->|明确恶意| Block
    Intent -->|可疑| Decision
    Decision --> Cross
    Cross -->|安全| Safe
    Cross -->|不安全| Block
```

## 6. RAG 检索增强架构

RAG 层负责把政策文档转成可检索知识库，并在回答时召回相关政策片段，降低大模型幻觉。

```mermaid
flowchart LR
    Docs["政策 Markdown 文档"]
    Loader["PolicyDocumentLoader<br/>加载文档"]
    Splitter["MyTokenTextSplitter<br/>文本切分"]
    Enricher["MyKeywordEnricher<br/>关键词增强"]
    VectorStore["PolicyVectorStore<br/>SimpleVectorStore<br/>PgVector 备用"]
    Rewriter["QueryRewriter<br/>查询重写"]
    Retriever["PolicyRagCustomAdvisorFactory<br/>构建 RAG Advisor"]
    LLM["ChatModel<br/>结合上下文生成回答"]

    Docs --> Loader --> Splitter --> Enricher --> VectorStore
    Rewriter --> Retriever
    VectorStore --> Retriever
    Retriever --> LLM
```

## 7. 会话记忆架构

本地开发环境使用 Redis + PostgreSQL 混合记忆；生产环境可以切换为纯 PostgreSQL，降低部署依赖。

```mermaid
flowchart TB
    PolicyApp["PolicyApp"]
    Advisor["MessageChatMemoryAdvisor"]

    subgraph Local["local profile"]
        PgRedis["PgRedisChatMemory"]
        Redis["Redis<br/>快速缓存 / TTL"]
        PostgreSQL1["PostgreSQL<br/>持久化存储"]
        Kryo["Kryo 序列化"]
    end

    subgraph Prod["prod profile"]
        PgOnly["PgChatMemory"]
        PostgreSQL2["PostgreSQL<br/>纯持久化记忆"]
    end

    PolicyApp --> Advisor
    Advisor --> PgRedis
    Advisor --> PgOnly
    PgRedis --> Kryo
    PgRedis --> Redis
    PgRedis --> PostgreSQL1
    PgOnly --> PostgreSQL2
```

## 8. SSE 超时与资源释放

项目中的政策问答和研究 Agent 都使用 SSE 流式返回。为了避免连接断开后后台任务继续运行，后端对超时、异常断开和正常完成都做了资源释放。

```mermaid
flowchart TB
    Sse["SseEmitter"]
    Timeout["onTimeout<br/>连接超时"]
    Error["onError<br/>客户端断开 / 网络异常"]
    Complete["onCompletion<br/>正常完成"]
    Cancel["取消任务 / 取消 Flux 订阅"]
    Cleanup["safeCleanup<br/>AtomicBoolean 保证只清理一次"]
    End["释放资源"]

    Sse --> Timeout
    Sse --> Error
    Sse --> Complete
    Timeout --> Cancel
    Error --> Cancel
    Complete --> Cancel
    Cancel --> Cleanup --> End
```

## 9. 部署拓扑

```mermaid
flowchart TB
    User["用户"]
    Nginx["Nginx<br/>前端静态资源 + /api 反向代理"]

    subgraph Docker["Docker / Docker Compose"]
        App["bo-ai-agent<br/>Spring Boot / JDK 21<br/>Port 8123"]
        Redis["Redis<br/>Port 6379<br/>local 可用"]
    end

    PostgreSQL["PostgreSQL<br/>外部数据库或独立容器<br/>会话 / 向量数据"]
    Models["外部模型服务<br/>DashScope / DeepSeek / BigModel"]
    MCP["MCP Server<br/>图片搜索等扩展能力"]

    User --> Nginx
    Nginx --> App
    App --> Redis
    App --> PostgreSQL
    App --> Models
    App --> MCP
```

## 10. 对外接口

| 接口 | 方法 | 说明 | 返回方式 |
| --- | --- | --- | --- |
| `/api/ai/policy_app/chat/sse` | GET | 政策问答，支持多轮会话和模型选择 | SSE |
| `/api/ai/research/chat` | GET | 深度研究 Agent，自动搜索、抓取并生成报告 | SSE |
| `/api/ai/files/{filename}` | GET | 下载生成的 PDF 报告或其他文件 | Binary |

常用参数：

- `message`：用户输入内容，必填。
- `chatId`：会话 ID，可选；为空时后端生成 UUID。
- `model`：模型选择，可选；默认使用 DashScope。
