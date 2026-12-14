# OCR 与文档解析：首选 MinerU，保留本地替代

核对日期：2026-11-29。这里的业务目标是把官方 PDF／扫描件变成可核查的条文、表格与来源位置。**识别出文字只是其中一步，不能丢掉表头、金额单位、脚注或页码后再宣称解析正确。**

## 1. 当前选择

| 方案 | 使用位置 | 取舍 |
| --- | --- | --- |
| **MinerU 托管精准解析 API，v4＋vlm** | 首版复杂 PDF／扫描件／含表格附件 | 本机不用部署大模型；提供 Markdown、JSON、图片等产物，适合保留布局与证据。需要账号Token、服务可用性与样本验证 |
| PaddleOCR／PP-Structure 本地服务 | 后续确有离线需求或服务不可用时评估 | 不依赖外部上传，但需Python运行环境、资源与运维；普通OCR和完整表格／版面恢复不是同一能力 |
| HTML 原件本地解析 | 普通政策网页 | 优先从HTML抽正文、标题、表格，不为普通网页额外调用OCR |

官方资料：

- [MinerU API 管理与接口文档](https://mineru.net/apiManage/docs)：可以先在这里查看账号、Token、额度与接口。
- [MinerU 解析产物说明](https://opendatalab.github.io/MinerU/reference/output_files/)：查看 Markdown、内容列表与布局 JSON 的含义。
- [MinerU 官方项目](https://github.com/opendatalab/MinerU)：开源部署与托管服务版本不要混为同一协议。
- [PaddleOCR PP-Structure 使用说明](https://www.paddleocr.ai/latest/en/version3.x/pipeline_usage/PP-StructureV3.html)。

本轮实际读取了 MinerU 官方API页、官方仓库README和PaddleOCR说明页。未创建账号、调用真实解析或上传资料，也不把官方宣传当本项目的实测效果。

## 2. 已落代码与调用顺序

```mermaid
sequenceDiagram
    participant W as 持久解析任务（待接）
    participant C as MineruClient（已适配）
    participant M as MinerU服务
    participant S as 上传存储
    W->>C: requestUpload(文件名, dataId)
    C->>M: POST /api/v4/file-urls/batch
    M-->>C: batch_id＋临时上传URL
    C-->>W: UploadTicket
    Note over W: 先持久化batch_id，恢复时不要盲目重新提交
    W->>C: upload(ticket, localFile)
    C->>S: PUT文件字节，不携带MinerU Token
    W->>C: poll(batchId)
    C->>M: GET /api/v4/extract-results/batch/{batchId}
    M-->>C: waiting-file／pending／running／done／failed
    C-->>W: 状态＋完成时结果ZIP链接
    Note over W: 下载、结构化解析与质量检查待接
```

代码：[MineruClient](../../src/main/java/com/xinhuo/boaiagent/policy/parsing/MineruClient.java)。申请上传、流式上传和状态查询分开，方便后续按持久任务阶段恢复；不会在一次HTTP请求内一直轮询直到完成。**目前只有接口适配和模拟验证，尚未接进持久入库任务。**

使用真实服务时从本机环境读取 `MINERU_API_TOKEN`，再构造 `new MineruClient(token)`；当前不会自动读取Token并发起调用。不要把Token、带签名上传URL和完整结果URL写进普通日志。只有公开测试资料进入首次联调。

当前官方页写明精准解析单文件不超过200MB／200页；本实现先限制文件字节数，页数仍需本地预检或按服务端错误分类。官方总览与具体批量端点的数量说明存在不同口径，当前适配每次只申请一个文件，不依赖批量上限。上传链接文档说明有效期24小时。额度和收费以你账号页面为准；“1000页最高优先级”不能解释成无限免费或可承诺的延迟。

## 3. 下一步按主流程图推进

1. 固定真实样本：文字PDF、扫描PDF、跨页表格各取几份，保留人工核对的金额、材料、单位、脚注和页码。
2. 将batch_id／输入哈希／解析配方／阶段写入PG持久解析任务，Redis控制解析并发，不能依靠会话缓存恢复任务。
3. 下载ZIP时限制大小、总解压量和路径；保留原始产物，不只取full.md。读取内容列表／layout并核对页码与坐标口径。
4. 标准化为document.json＋可读Markdown＋资产清单；金额、否定条件、表头／脚注丢失时进入待修复，不发布检索。
5. 比较实际解析耗时、失败原因和人工对照结果，再决定是否增加本地PDF快速通道或PaddleOCR。

当前没有为OCR新增Docker镜像；如果后续需要本地解析镜像，会先说明名称、用途和预计下载／磁盘占用。
