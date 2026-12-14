# 持久任务：当前实现与 MQ 取舍

更新：2026-11-29。实现位于 `policy/ingestion`。新增HTML导入见 [数据采集与入库](数据采集与入库.md)，按原清单幂等重跑，尚未纳入持久worker。**本文件的任务表**当前类型仅 `VALIDATE_MANIFEST`，尚不解析政策、创建 chunk 或调用 embedding；`SUCCEEDED` 仅表示清单和文件验收通过。

## 1. 为什么首版不用 MQ

**判断依据是工作负载与服务边界，不是“资料少于 5,000 份就不能用 MQ”。** 当前一个 Java 应用在本机按批次处理资料，暂无多个独立消费者，也没有高频外部事件投递需求。真正需要的是任务不丢、有限重试、限并发与可查结果，数据库任务表能够直接承担。

| 需求 | 当前实现 | MQ 还不能替代的部分 |
| --- | --- | --- |
| 异步执行 | 先登记持久任务，再显式运行 worker | 任务业务状态和处理结果仍需落库 |
| 防止重复工作 | operation_key 唯一，同键不同输入拒绝 | MQ 至少一次投递仍可能重复消费 |
| 进程中断 | 租约过期后下次 work 可重新领取，attempts 有上限 | 消息重投不等于任意外部动作可重复执行 |
| 控制处理速度 | 每次只领取可执行的数量，1–4 个并发工作位 | MQ 的消费者数量、预取和下游限流仍需配置 |
| 检查失败 | 数据库保留 REJECTED／FAILED、错误分类和验收报告 | 进入死信队列后仍需人工或程序处理 |

**代价也明确：** 数据库承担领取和轮询压力；当前 worker 按批次运行，不是独立常驻消费服务。任务堆积和处理耗时达到实际瓶颈时，要测量后再决定扩展，不能把数据库队列称作通用 MQ 替代品。当前也未做高并发容量压测。

## 2. 当前执行链路

```mermaid
flowchart TD
    S[提交 operation_key＋输入路径／哈希／配方] --> K{同键是否已存在}
    K -->|同输入| O[返回既有任务]
    K -->|不同输入| X[拒绝提交]
    K -->|不存在| P[(PENDING：提交即持久化)]
    P --> C[按空闲工作位领取，生成租约 token]
    C --> R[RUNNING：验收文件，定期续租]
    R -->|验收通过| D[SUCCEEDED＋报告]
    R -->|输入变更／清单不合格| J[REJECTED＋原因]
    R -->|临时 IO 故障| T{达到尝试上限？}
    T -->|否| W[RETRY_WAIT：到期后可再领]
    W --> C
    T -->|是| F[FAILED]
    R -->|进程退出| E[租约过期]
    E --> A{还有尝试次数？}
    A -->|是| C
    A -->|否| F
    classDef input fill:#dbeafe,stroke:#2563eb,color:#1e3a8a;
    classDef work fill:#ede9fe,stroke:#7c3aed,color:#4c1d95;
    classDef done fill:#dcfce7,stroke:#16a34a,color:#14532d;
    classDef error fill:#fef3c7,stroke:#d97706,color:#78350f;
    class S,K,P input;
    class C,R work;
    class O,D done;
    class X,J,T,W,F,E,A error;
```

领取是数据库单条原子语句，使用行锁跳过已被领取的任务；只有该短操作持锁。文件处理不在事务内。完成／重试／续租都核对 task_id＋本次 token＋未过期时间；旧执行者即使恢复运行也不能覆盖新结果。

默认租约两分钟、约每 40 秒续租；IO 错误等待 30 秒后可重试，最多 3 次领取尝试。突然退出也消耗一次尝试。最后一次执行后退出的任务，在后续领取扫描中会进入 FAILED，不永久停在 RUNNING。

输入记录包括真实路径、manifest SHA-256 和验收配方版本。验收前后检查清单哈希；清单变更时拒绝，原件内容则按清单的文件哈希检查。原件仍需遵守不可覆盖约定，这一步不是全目录的原子快照。修正失败数据后使用新的 operation_key；不会篡改历史报告。

## 3. 运行方式

在项目根目录启动独立本机环境，首轮只需 PostgreSQL：

```powershell
docker compose -f compose.policy-local.yml up -d postgres
```

该Compose与原docker-compose.yml独立。数据库绑定 `127.0.0.1:55432`，库 `policy_agent_local`，用户 `policy_dev`；本机默认开发密码 `policy_local_dev`，可通过 `POLICY_INGEST_DB_PASSWORD` 设置。首次初始化启用pgvector，数据库文件放命名卷。后续已启动Redis并用于在线问答／研究的运行控制；这里的离线验收任务仍不依赖Redis，最新分工见 [主流程图](主流程图.md)。

在 IDEA 运行 `PolicyIngestionCli.main`，使用以下程序参数，依次运行：

```text
init
submit bj-pilot-001 D:/datasets/beijing-policy-corpus batches/bj-pilot-001/manifest.jsonl
work 100 1
status <submit返回的任务UUID>
```

路径有空格时，给该程序参数加引号。CLI 不启动 Spring、不读取应用现有生产／本地数据源，只连接专用本机库。可通过 `POLICY_INGEST_JDBC_URL` 修改本机端口、`POLICY_INGEST_DB_USER`／`POLICY_INGEST_DB_PASSWORD` 修改凭据；当前 CLI 明确限定 loopback 地址与 `policy_agent_local` 库名。不要把 API 账号放进输入清单。

`work 100 1` 最多尝试处理 100 个当前可领取任务，使用一个工作位；没有就退出，不等待未来重试时间，也不是持续驻留服务。若出现 RETRY_WAIT，等到记录的重试时间后再运行 work。进程退出后的恢复也需要再次启动 worker；常驻调度尚未接入主应用。`committed` 包括成功写入数据库的验收通过、拒绝和重试状态，不等于“资料入库成功数”。

显式 init 创建独立 schema `policy_ingestion`，V001 带 checksum 和迁移记录，可重复执行。不会在普通应用启动时自动修改表。当前仅建立任务表；政策文档／版本／来源快照等领域表仍待后续实现。

## 4. 怎样验证

普通文件验收测试无需数据库：

```powershell
.\mvnw.cmd -f verification/policy-ingestion/pom.xml test
```

数据库集成测试只在显式设置开关后运行，使用独立 `policy_agent_local_test`，并清空该测试库的任务表，绝不清空正式本机任务库。首次创建测试库：

```powershell
docker compose -f compose.policy-local.yml exec -T postgres psql -U policy_dev -d policy_agent_local -c 'CREATE DATABASE policy_agent_local_test'
$env:POLICY_INGEST_TEST_DB = 'true'
.\mvnw.cmd -f verification/policy-ingestion/pom.xml test
```

已经存在测试库时不重复创建。集成测试里的“中断恢复”通过使租约过期模拟执行者失联；不宣称覆盖所有机器断电或文件系统故障。验证工程直接编译本仓库实际源码，不维护第二份实现；它只验证这部分，不代表全量旧测试通过。

## 5. 什么时候引入 MQ

| 出现的实际需求 | MQ 可能带来的价值 |
| --- | --- |
| 采集、PDF 解析、索引需要独立部署和扩缩容 | 跨进程投递与按消费者能力分配工作 |
| 内容就绪后，索引、更新通知、统计都要独立订阅 | 事件扇出与消费者隔离 |
| 突发写入持续超过处理能力，任务表领取／轮询造成可测数据库压力 | 缓冲与投递卸载；仍要限制下游消费速率 |
| 需要多机消费、回放或更丰富的消息运维能力 | 用成熟 broker 能力减少自建工作；具体语义取决于所选产品 |

“以后要用 MQ”不等于现在预装一个空 broker。扩展时保留任务账本，在一个 PostgreSQL 事务内写业务状态＋Outbox，relay 发送至 MQ，消费者按业务动作键幂等执行。relay 在发送后、标记已发前退出可能导致重复投递，因此仍按至少一次语义设计，不能承诺端到端恰好一次。

本机原件路径无法自动供另一台机器访问。分离解析服务时还需共享原件访问协议／对象存储、权限与文件生命周期；单加 MQ 不会解决这些边界。
