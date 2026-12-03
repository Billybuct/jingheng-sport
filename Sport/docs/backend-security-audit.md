# Sport 后端七项审计与修复记录

审计对象：`Sport/backend/api-service` 1.0.0；对照项目：`02_肌衡Sport工程_0.5.1`。最后核对：2026-11-17（Asia/Shanghai）。

## 结论

当前 OpenAPI 共 23 个 path、28 个 operation。Sport Android 已接入服务端登录、`/v1/me` 会话恢复、档案/状态同步、Agent 会话分页与发送；Rehab Android 保留兼容接口并完成分页、版本前置条件和 AI 草稿回显。此前记录的 3 个 Sport **BLOCKING** 均已解除。

后端语法检查和 50 项自动化测试全部通过。已暴露端点未发现残留 **BLOCKING**、**P0** 或 **P1**；仍有同步 SQLite、整体快照、单实例迁移和生产监控等 **P2** 约束。真实本地 `deepseek-r1:1.5b` 冒烟证明调用链可用，但小模型输出的动作相关性不足，不能把“返回非空”当作内容质量或专业安全验收。

## 已解除的前端契约阻塞

1. **云端地址与状态同步已接入。** `SportVault.endpoint()` 使用保存地址或 `BuildConfig.CLOUD_URL`；调试版仅允许 loopback/RFC1918 明文 HTTP，Release 仍要求 HTTPS。`SportCloudModel.initialSync/sync` 并行读取并以 `expected_version` 写入 `/v1/sport/profile` 与 `/v1/sport/state`。
2. **登录已改为服务端认证。** `SportCloudModel.login` 调用 `/v1/login`，用 Android Keystore 加密保存 token；启动时调用 `/v1/me` 恢复身份。角色来自服务端，客户端不能自行选择权限。Sport 正式入口为复刻界面 `ModernPreviewApp`，登录页底部入口可配置服务地址；旧工作台仍保留在源码中，但不替换 APK 主界面。
3. **Agent UI 已连接。** `sendAgent` 调用 `/v1/agent/chat`；同一待发送消息保留稳定 `client_message_id`，重试不会重复调用模型。会话和消息页遍历全部 `next_cursor`，并对游标循环和页数设置上限。
4. **本地 owner 已迁移。** 首次绑定认证用户时只迁移可证明属于 `sport-local`/旧 owner 的本机数据；冲突时停止同步，不用客户端 owner 绕过服务端归属检查。

API 35 模拟器上的 `ModernAppSmokeTest` 已从复刻登录页完成真实登录、Agent 回复和训练报告保存；Sport connected tests 共 43 项，全部通过。

## 1. 契约一致性

### 已修复

- `backend/api-service/openapi.yaml` 明确字段名、类型、可空性、枚举、分页、版本条件、幂等键和错误 envelope；服务版本、健康响应和包版本统一为 1.0.0。
- 新增并接通 `/v1/sport/profile`、`/v1/sport/state`、`/v1/agent/conversations`、`/v1/agent/conversations/{conversationId}` 与 `/v1/agent/chat`。
- Rehab 客户端实际使用的认证、患者、档案、处方、会话、建议、复核和管理端点继续保留；所有列表返回 `page.limit/has_more/next_cursor`，客户端有界消费全部页面。
- `/v1/patients/{patientId}` 仅为 GET profile 兼容别名。运行时曾错误地让裸路径 PUT 也调用档案写入；现已限定只有 `/v1/patients/{patientId}/profile` 接受 PUT，裸路径 PUT 返回 404，并有回归测试。
- Sport 请求/响应解析覆盖 `expected_version`、`replayed`、会话/消息 DTO 以及 401/409/428/502/503/504 等稳定错误。

### 证据

- 后端契约回归：`service.test.mjs`、`sport-service.test.mjs`、`sport-domain.test.mjs`。
- Android 契约回归：`SportCloudContractTest.kt`、`PortalRulesTest.kt`。
- 机器可读契约：23 个 path、28 个 operation；运行时未保留 OpenAPI 之外的 patient 写别名。

### 当前状态

未发现残留 **BLOCKING**。修改路由或 DTO 时必须同时更新 OpenAPI、Android 解析和回归测试。

## 2. 服务端授权

### 已修复

- Bearer token 每次请求均联表确认账号仍为 active；账号停用会撤销既有 token。
- Rehab：患者只能访问本人；医生必须存在明确 `mobile_assignments`；管理员不自动获得临床资料权限。
- Sport profile/state 的 owner 完全取自 token 主体，请求不能指定数据库 owner；快照中的 profile、report、assignment 和 membership owner 会再次校验。
- Agent 会话列表和单会话查询均按 `owner_id` 限定，传入会话 ID 时执行显式归属检查。
- 管理查询和变更在服务端强制 `admin` 角色；管理员不能停用自身。
- coach/grant 表已建立，但本版本没有暴露教练计划或报告路由，因此不存在“已登录即有教练权限”的接口。未来开放时必须同时核对 athlete、coach、gym、active 和 plans/reports 独立授权。

### 当前状态

已暴露端点未发现残留 **P0**。越权矩阵覆盖患者本人/他人、负责医生/非负责医生、管理员和 Sport 跨账号会话。

## 3. 写操作安全

### 已修复

- `lib/database.mjs` 提供 `BEGIN IMMEDIATE` 与嵌套 savepoint；登录成功、登出、Sport profile/state、Rehab profile/prescription/advice/review、管理员账号/任务均有事务边界。
- Sport profile/state、Rehab profile/review、管理员 accounts/tasks 强制 `expected_version`：缺失为 428，陈旧版本为 409。
- Sport profile/state、Rehab profile/review 和管理状态写入支持同内容安全重放；重放返回 `replayed=true`，不重复递增版本或写审计。
- Prescription 使用更新时间与版本条件更新；并发变化返回 409。
- Agent 以 `(owner_id, client_message_id)` 唯一约束实现幂等，模型调用前后都检查重放；同 key 不同消息或会话返回 409，保留的 `:assistant` 后缀不能由客户端使用。
- Advice 幂等键绑定 doctor、patient 和 request hash；同键不同患者/负载不误重放，关联 session 必须属于目标患者。

### 当前状态

未发现残留 **P1** 写端点。客户端防抖只改善体验，不承担正确性。

## 4. 输入边界

### 已修复

- 写请求必须为 `application/json`；请求先检查 `Content-Length`，读取时再次流式计数，默认上限 512 KiB。
- `lib/validation.mjs` 集中校验字符串、整数、有限数、枚举、日期、资源 ID、strict keys 和 cursor。
- Sport profile/state 校验根字段白名单、最大深度 12、节点数 20000、数组/字符串边界、原型污染 key、剂量、报告和模式。
- Timeline 元素严格限制字段且分钟总和必须一致；分页在服务端设置 50/100/200 的硬上限。
- SQL 使用参数绑定；固定管理 kind 由路由枚举决定，未发现外部输入拼接 SQL 或命令。

### 当前状态

原 **P1** 输入问题已收口。整体快照仍受 body 与复杂度双重上限，不能通过客户端校验绕开。

## 5. 响应与泄漏

### 已修复

- user、profile、prescription、session、advice、review、artifact 和 Agent 均由显式 DTO/字段投影生成；业务查询无 `SELECT *`。
- 账号列表不返回 salt、digest、token；API 错误只返回稳定 code/details/request ID，不返回堆栈。
- Sport 快照写入前和读取时都执行白名单结构校验；损坏存储返回稳定错误。
- Agent 上下文只包含级别、目标、场景、分钟、草稿动作数、报告数和模式，不发送身份、身高、体重、性别或营养明细。
- `Agent Prompt.md` 是唯一系统提示词来源；文件缺失、空、含 NUL 或超过 64 KiB 时启动失败。`.dockerignore` 已加入该文件白名单，Dockerfile 的 COPY 不再被忽略规则阻断。
- Ollama 原生模式使用 `/api/chat`、`think:false` 并只读取 `message.content`；`message.thinking` 不进入 API DTO。兼容模式读取 OpenAI Chat Completions；两种模式都会剥离内容中的 `<think>` 块。
- 结构化日志不记录请求正文、密码、token 或 API key。

### 当前状态

原 **P1** 泄漏问题已收口。真实模型冒烟确认后端响应未包含 Ollama `thinking` 字段。

## 6. 性能硬伤

### 已修复

- 为 token、患者分配、session/advice 排序、审计、Sport 和 Agent 查询增加组合索引。
- 所有对外列表有上限并使用 keyset cursor；患者详情的 profile/prescription/sessions/advice 在 Android 端并行加载，未发现循环内数据库查询。
- DeepSeek 有单次超时、请求/响应字节上限、最大并发、有限队列和排队超时；本地启动脚本对 1.5B 模型默认使用 120 秒、单并发。

### 剩余项

- **P2 — 同步 SQLite/DatabaseSync。** 同步查询会占用 Node 事件循环；当前适合本地、小规模、单实例使用，高并发时需迁移到异步连接池和服务端数据库。
- **P2 — 整体 Sport 快照。** `/v1/sport/state` 每次校验并重写完整 JSON；长历史最终应拆成增量资源。
- **P2 — 本地模型容量与延迟。** `deepseek-r1:1.5b` 在本机完整提示词冒烟约 31 秒。链路可用不代表语义正确；本次生成内容出现目标动作相关性不足，正式场景需更强模型、基准问题集和人工安全评审。

## 7. 可运维底线

### 已修复

- `/v1/health/live` 提供 liveness；`/v1/health` 和 `/v1/health/ready` 实际查询 SQLite，并返回迁移版本及 `agent.reachable=unchecked`。
- 每个响应含 `X-Request-ID` 和 JSON `request_id`；每个请求输出结构化 JSON 日志。
- 配置集中外部化并校验 token TTL、body、登录限流、DeepSeek 模式/URL/model/key/timeout/concurrency/队列和 Agent 上限。默认拒绝公网模型地址，显式 `DEEPSEEK_ALLOW_REMOTE=true` 才能放行。
- 数据库当前有 6 级幂等迁移、foreign keys、busy timeout、WAL 和 `synchronous=NORMAL`。
- 容器使用非 root 用户并有 readiness HEALTHCHECK；进程处理 SIGINT/SIGTERM，先停止接收请求再关闭数据库。
- `start-local.ps1` 安全交互创建本地账号、检查 Ollama/模型、隐藏启动服务、外置数据库与日志；密码不写入脚本、日志或状态文件。

### 实测

- `npm run check && npm test`：50/50 通过。
- 真实 Ollama `deepseek-r1:1.5b`：readiness 返回迁移版本 6；登录成功；Sport profile/state 首写版本 1，相同请求重放均为 `replayed=true`；`POST /v1/agent/chat` 返回 201、非空 content、model/usage/finish reason，约 31 秒；响应没有 thinking。
- 上述实模结果只证明 transport、认证、事务、幂等和响应映射，不证明生成内容专业正确。

### 剩余项

- **P2 — 生产运维体系。** 尚无指标端点、集中追踪、自动备份/恢复演练、告警规则或多实例迁移锁。
- **P2 — readiness 深度。** 当前数据库检查是只读查询，不能提前发现磁盘只读/空间耗尽；模型连通性有意标为 unchecked，避免模型繁忙触发主服务重启。
- **P2 — 容器实构建。** 本机没有 Docker CLI，本轮只验证了 Dockerfile/.dockerignore 静态闭包，未执行镜像构建。

## 风险总表

| 等级 | 当前项 | 处置 |
|---|---|---|
| BLOCKING | 已暴露契约未发现残留 | OpenAPI、Android 与路由回归必须同步 |
| P0 | 已暴露端点未发现残留 | 持续运行资源归属和角色越权矩阵 |
| P1 | 已暴露写端点未发现残留 | 持续运行版本、事务、幂等和输入边界回归 |
| P2 | 同步 SQLite、整体快照 | 控制规模；生产化时拆分资源并迁移数据库 |
| P2 | 小模型延迟与回答质量 | 建立基准集；升级模型；保留人工安全审核 |
| P2 | 监控、备份、告警、多实例迁移锁、可写性探针 | 生产部署前补齐 |

最终判断：五项前端契约阻塞及后端残余高优先级问题已收口，自动化与真实模型链路均可复现。当前剩余项均为明确记录的 P2 生产化或模型质量工作，不得把模型“能返回内容”描述为专业建议已经验收。
