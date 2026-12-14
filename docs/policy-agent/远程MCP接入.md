# MCP：保留远程扩展，移除本地图片服务

更新：2026-11-29。本地 `bo-image-search-mcp-server` 不在当前主工程依赖和问答／研究调用链中，已完整移出工程。原文件归档于 `C:/Users/Fen91/outputs/policy-agent-implementation/2026-11-29/archived-bo-image-search-mcp-server`，可恢复；不是删掉主工程的搜索或官方网页读取能力。

## 当前状态

- 默认 Maven 构建不包含 MCP 客户端，应用不会因此启动本地 MCP 子进程。
- 需要远程服务时，使用 Maven profile `remote-mcp` 纳入客户端，使用 Spring profile `mcp-remote` 加载配置片段。
- 远程连接还需显式设置 `POLICY_REMOTE_MCP_ENABLED=true`，默认关闭。
- 当前没有配置真实远程地址或凭据，也没有将远程工具接入任何 Skill；**不宣称已经联调通过**。
- 原来未跟踪的 `mcp-servers.json` 是旧本地进程配置，默认构建和新远程配置不读取它；本轮保留用户文件。

## 选定服务后接入

1. 确认服务提供的能力、工具名称、输入输出、鉴权、超时，以及是否读写外部数据。
2. 仅将服务地址和凭据放在本机环境或外部配置，不提交密钥。
3. 构建时启用 `-Premote-mcp`，运行时增加 `mcp-remote` 配置；配置模板见 [application-mcp-remote.yml](../../src/main/resources/application-mcp-remote.yml)。
4. 连接使用 HTTP 流式协议，分别设置基础地址 `POLICY_REMOTE_MCP_BASE_URL` 和路径 `POLICY_REMOTE_MCP_ENDPOINT`。当前不自动适配旧 SSE 服务、鉴权或不同工具参数。
5. 先验证工具发现、正常结果、超时与错误，再显式映射到相关 Skill 的服务端允许范围。

Skill 描述业务流程；本地工具或远程 MCP 执行具体操作。加载 Skill 不能自动授予所有远程工具权限。远程服务即使同名，也需核对参数与返回格式，不能直接替换后宣称可用。

当前政策研究已可使用本地搜索适配、官方网页阅读和报告工具，不需要为图片搜索额外维护一个服务。
