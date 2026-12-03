# Sport API Service 1.0.0

这是 `Sport` 工程的本地后端实现。服务采用 Node.js 原生 HTTP、`node:sqlite` 和零第三方运行依赖，提供：

- 账号认证、令牌撤销、角色校验和审计；
- Sport 档案及 Android 本地 schema 2–4 状态快照同步；
- 本地 DeepSeek（Ollama 原生 API 或 OpenAI-compatible API）Agent 会话；
- 原 Rehab Android 客户端仍在使用的兼容接口；
- 数据库迁移、乐观锁、幂等写入、游标分页、关联 ID、结构化日志和健康检查。

API 详细字段见 [openapi.yaml](./openapi.yaml)，七项安全审计见 [../../docs/backend-security-audit.md](../../docs/backend-security-audit.md)。

## Android 接入状态

Sport Android 已接入 `/v1/login`、`/v1/me`、`/v1/logout`、Sport profile/state 同步以及 Agent 会话接口。登录令牌保存在 Android Keystore 保护的本地存储中；列表会继续消费 `page.next_cursor`；Agent 写入使用稳定的 `client_message_id` 重试。调试包允许连接规范的 loopback、Android 模拟器 `10.0.2.2` 和 RFC1918 私网 HTTP 地址，发布包仍要求 HTTPS。

旧本地资料首次登录后执行明确的 owner 映射，服务端始终验证快照 owner 与认证 `user.id` 一致。Rehab 客户端也完整消费分页游标，并在 AI draft 成功后重新加载 advice。

## 运行

要求 Node.js `>=22.13.0`。必须显式指定数据库文件；服务不会自动寻找线上数据库，也不会创建默认账号。

```powershell
$env:SQLITE_PATH = 'D:\private\sport-local.sqlite'
$env:HOST = '127.0.0.1'
$env:PORT = '18765'
node server.mjs
```

首次使用新库最安全。对已有库运行前应先做离线备份；启动时会执行版本化、幂等迁移，并保留旧 Rehab 表。

### 一键本地启动（推荐）

在 `Sport` 根目录运行：

```powershell
.\start-local.ps1
```

脚本会查找系统 Ollama，或使用工作区 `.codex-tools\ollama` 中的便携版本；确认 `deepseek-r1:1.5b` 可用；初始化 `runtime\sport-local.sqlite`；随后以隐藏窗口启动 Ollama 和本服务。首次建库时会交互式读取并确认 12–128 字符密码，密码仅通过短生命周期进程环境交给建档程序，不写入脚本、日志或状态文件。默认用户名为 `jingheng`。若需主动更新凭据并撤销旧令牌，显式运行：

```powershell
.\start-local.ps1 -UpdateAccountCredential
```

模拟器中的登录页把“服务地址”填为 `http://10.0.2.2:18765`；真机填写运行后端电脑的局域网地址。服务状态写入 `runtime\local-services.json`，日志位于 `runtime\logs`。正式部署不要使用此调试 HTTP 配置。

### 本地 DeepSeek

默认使用 Ollama 原生 `/api/chat`，并只允许 loopback、RFC1918 私网、IPv6 本地/ULA、`.local` 与 `host.docker.internal`：

```powershell
$env:DEEPSEEK_BASE_URL = 'http://127.0.0.1:11434'
$env:DEEPSEEK_API_MODE = 'ollama'
$env:DEEPSEEK_MODEL = 'deepseek-r1:1.5b'
$env:DEEPSEEK_TIMEOUT_MS = '120000'
$env:DEEPSEEK_MAX_CONCURRENCY = '1'
# 仅在本地服务要求鉴权时设置；不要写入 App、仓库或聊天记录。
$env:DEEPSEEK_API_KEY = 'REPLACE_FROM_SECRET_STORE'
node server.mjs
```

`start-local.ps1` 会启动本机 Ollama 并检查/拉取模型；直接运行 `server.mjs` 时则需自行先启动模型服务。若使用兼容 OpenAI Chat Completions 的其他本地服务，应设置 `DEEPSEEK_API_MODE=openai`，并按该服务要求配置 base URL。

如确需使用公网模型地址，必须由部署者显式设置 `DEEPSEEK_ALLOW_REMOTE=true`；请求参数不能改变模型地址。默认拒绝带 URL 凭据、query、fragment 以及伪装成本地域名的公网主机。

Ollama 模式请求发送到同源 `/api/chat`，显式使用非流式响应并只读取 `message.content`，不会把 `message.thinking` 返回客户端；OpenAI 模式请求发送到 `/chat/completions`。API key 仅由后端从环境变量读取，不返回 Android、不写日志、不进入健康响应。模型调用设有排队上限、并发上限、超时、请求/响应大小限制，并再次移除 `<think>...</think>` 标记内容。

Agent 的唯一系统提示词来源是仓库中的 [`Agent Prompt.md`](./Agent%20Prompt.md)。服务启动时读取并校验该文件；缺失、为空、包含 NUL 或超过 64 KiB 时直接失败，不会静默回退到旧提示词。Docker 镜像也会复制该文件。

Agent 的固定安全边界包括：疼痛或明显异常不适时停止训练并寻求现场专业评估；不诊断；不虚构肌电、代偿、对称性或疲劳结论；区分普通、模拟和真实采集；一般营养信息不冒充个体处方。Rehab AI 建议始终先保存为 `draft`，患者看不到，须医生另行审核和批准。

### USB 本地演示

当天无域名演示使用根目录的 `start-usb-demo.ps1`。后端只在设置 `SPORT_LOCAL_DEMO_USER_ID` 时开放 `/v1/local-demo/session`，并强制请求来源为回环地址。配合 `adb reverse` 后，APK 无需内置账号密码，训练和 Agent 数据写入电脑的 `runtime/usb-demo.sqlite`。详见 [`docs/usb-local-demo.md`](../../docs/usb-local-demo.md)。

### 主要配置

| 环境变量 | 默认值 | 服务端约束 |
|---|---:|---|
| `SQLITE_PATH` | 无 | 启动必填 |
| `HOST` / `PORT` | `127.0.0.1` / `18765` | 端口 1–65535 |
| `TOKEN_TTL_MS` | `28800000` | 1 分钟–30 天 |
| `BODY_LIMIT_BYTES` | `524288` | 1 KiB–1 MiB |
| `LOGIN_RATE_LIMIT` | `8` | 1–100 |
| `LOGIN_WINDOW_MS` | `900000` | 10 秒–24 小时 |
| `DEEPSEEK_BASE_URL` | `http://127.0.0.1:11434/v1` | HTTP(S)，禁止 URL 凭据、查询和 fragment |
| `DEEPSEEK_API_MODE` | `ollama` | `ollama` 或 `openai` |
| `DEEPSEEK_MODEL` | `deepseek-r1:7b` | 最长 128 字符 |
| `DEEPSEEK_TIMEOUT_MS` | `30000` | 1–120 秒 |
| `DEEPSEEK_MAX_CONCURRENCY` | `4` | 1–32 |
| `DEEPSEEK_MAX_QUEUE` | `32` | 0–10000 个等待请求 |
| `DEEPSEEK_QUEUE_TIMEOUT_MS` | `10000` | 100 ms–120 秒 |
| `DEEPSEEK_MAX_REQUEST_BYTES` | `131072` | 1 KiB–8 MiB |
| `DEEPSEEK_MAX_RESPONSE_BYTES` | `262144` | 1 KiB–8 MiB |
| `DEEPSEEK_ALLOW_REMOTE` | `false` | 公网地址须显式设为 `true` |
| `AGENT_HISTORY_LIMIT` | `12` | 0–50 条 |
| `AGENT_MAX_INPUT_CHARS` | `4000` | 1–20000 字符 |
| `AGENT_MAX_OUTPUT_TOKENS` | `1000` | 64–8192 |

## 建档与授权

没有公开注册端点。账号只能通过机构侧命令行建档，密码必须为 12–128 字符。支持角色：

- Sport：`athlete`、`coach`；
- Rehab 兼容：`patient`、`doctor`；
- 平台：`admin`、预留的 `moderator`。

```powershell
$env:SQLITE_PATH = 'D:\private\sport-local.sqlite'
$env:DUO_ACCOUNT_ID = 'ATH-001'
$env:DUO_ACCOUNT_USERNAME = 'athlete001'
$env:DUO_ACCOUNT_NAME = '测试运动者'
$env:DUO_ACCOUNT_ROLE = 'athlete'
$env:DUO_ACCOUNT_PASSWORD = 'REPLACE_WITH_UNIQUE_PASSWORD'
node provision.mjs
```

对已有 user ID 更新凭据不会静默改变角色，并会撤销该账号的现有令牌。

### 小批量体验账号

`provision-batch.mjs` 支持一次性生成或导入账号，并通过单个数据库事务写入。生成的明文交付文件必须放在受控目录，不得提交到项目或随 APK 发布。公网部署、批量建档、登录冒烟和 APK 地址注入的完整步骤见 [公网登录上线手册](../../docs/public-login-rollout.md)。

```powershell
$env:SQLITE_PATH = 'D:\secure-data\sport.sqlite'
$env:DUO_BATCH_GENERATE_COUNT = '5'
$env:DUO_BATCH_OUTPUT = 'D:\secure-handoff\pilot-accounts.json'
node provision-batch.mjs

$env:SPORT_API_URL = 'https://api.example.com'
$env:DUO_BATCH_FILE = 'D:\secure-handoff\pilot-accounts.json'
node smoke-login.mjs
```

Rehab 医患负责关系：

```powershell
$env:DUO_DOCTOR_ID = 'DOC-001'
$env:DUO_PATIENT_ID = 'PAT-001'
node provision.mjs
```

Sport 教练授权记录（当前仅建立数据关系；本版本尚未开放教练计划/报告业务路由）：

```powershell
$env:SPORT_ATHLETE_ID = 'ATH-001'
$env:SPORT_COACH_ID = 'COACH-001'
$env:SPORT_GYM_ID = 'GYM-001'
$env:SPORT_ALLOW_PLANS = 'true'
$env:SPORT_ALLOW_REPORTS = 'false'
node provision.mjs
```

## HTTP 约定

- 除健康检查和登录外均使用 `Authorization: Bearer <token>`。
- 所有 `POST`、`PUT`、`PATCH` 请求都必须发送 JSON（空操作也发送 `{}`）。默认请求体上限为 512 KiB。
- 每个响应都有 `X-Request-ID`，JSON 对象响应还含 `request_id`。客户端可发送 8–128 字符的 `X-Request-ID`；非法值会被替换。
- 错误结构为 `{ "error": "稳定错误码", "details": {...}?, "request_id": "..." }`，不返回堆栈。
- 浏览器 `Origin` 请求会被拒绝；此服务面向原生客户端，不提供 CORS 网页接口。正式部署仍必须使用 HTTPS 和可信反向代理。
- 列表使用 `limit` 和 `cursor`；响应统一含 `page.limit`、`page.has_more`、`page.next_cursor`。除 `/v1/patients` 使用最后一个 patient ID 作为兼容 cursor 外，其余 cursor 为不透明 base64url 值。Agent conversations 默认/上限 20/50，conversation messages 50/100，advice 100/100，patients、sessions 和 admin 均为 200/200。
- Sport `PUT /profile` 和 `PUT /state` 强制 `expected_version`：首次创建传 `0`；相同内容重试返回 `replayed=true` 且不重复递增版本；陈旧版本携带不同内容时返回 `409`。
- Agent `POST /chat` 强制 `client_message_id`；同一账号重试相同 ID 返回原结果，不重复调用模型。
- Rehab advice 接受 `Idempotency-Key` 请求头或 `client_request_id`；无显式键时使用兼容指纹去重。

## 实际端点

### 基础与认证

- `GET /v1/health/live`
- `GET /v1/health`、`GET /v1/health/ready`
- `POST /v1/login`
- `GET /v1/me`
- `POST /v1/logout`

### Sport 与 Agent

- `GET|PUT /v1/sport/profile`：仅当前 `athlete` 或兼容 `patient` 的本人档案。
- `GET|PUT /v1/sport/state`：仅当前主体的 schema 2–4 快照；服务器重验根字段、剂量、报告、模式、复杂度和所有者。
- `GET /v1/agent/conversations`
- `GET /v1/agent/conversations/{conversationId}`
- `POST /v1/agent/chat`

Agent 会话所有权完全由 Bearer token 推导；客户端不能指定其他 owner。传入会话 ID 时，服务端再次验证归属。

### Rehab 兼容

- `GET /v1/patients`
- `GET /v1/patients/{patientId}`（profile 的兼容别名）
- `GET|PUT /v1/patients/{patientId}/profile`
- `GET|PUT /v1/patients/{patientId}/prescription`
- `GET /v1/patients/{patientId}/sessions`
- `GET|POST /v1/patients/{patientId}/advice`
- `POST /v1/patients/{patientId}/advice-draft`
- `GET /v1/sessions/{sessionId}`
- `PUT /v1/sessions/{sessionId}/review`

患者只能访问本人；医生只能访问 `mobile_assignments` 明确分配的患者；管理员没有临床读取权限。profile、review 与管理状态写入均强制 `expected_version`；相同内容重试返回 `replayed=true`，陈旧版本返回 409，缺少版本返回 428。

### 管理

- `GET /v1/admin/accounts|devices|tasks|audit`
- `PATCH /v1/admin/accounts`
- `PATCH /v1/admin/tasks`

全部管理路由在服务端要求 `admin`。停用账号会在同一事务中更新状态、撤销令牌并写审计；管理员不能停用自己。

## 健康检查、日志与 Docker

`/v1/health/live` 仅证明进程可响应；`/v1/health` 与 `/v1/health/ready` 会执行 SQLite 查询并返回迁移版本。健康检查不主动调用 DeepSeek，避免模型暂时繁忙导致主服务被错误重启。

请求日志是一行一个 JSON，包含时间、级别、事件、request ID、method、path、status、耗时、主体 ID 和稳定错误码，不记录密码、Bearer token、请求正文或 DeepSeek key。

```powershell
docker build -t sport-api:1.0.0 .
docker run --rm -p 18765:18765 `
  -v sport-data:/data `
  -e DEEPSEEK_BASE_URL=http://host.docker.internal:11434 `
  -e DEEPSEEK_API_MODE=ollama `
  -e DEEPSEEK_MODEL=deepseek-r1:7b `
  sport-api:1.0.0
```

镜像以非 root 用户运行并包含 `/v1/health/ready` 的 `HEALTHCHECK`。在容器中，`127.0.0.1` 指向容器自身；如果 Ollama 在宿主机，应按平台配置 `host.docker.internal` 或明确的内网地址。

## 测试

```powershell
npm test
```

测试使用内存 SQLite 与模拟 DeepSeek，不读取业务库、不依赖真实模型，覆盖旧库迁移、旧接口回归、越权矩阵、版本冲突、相同内容重放、资源绑定幂等、DTO 泄漏、分页上限、关联 ID、Sport 快照边界、DeepSeek 私网限制、Ollama 响应映射以及 Agent 超时/并发/思维链隔离。自动测试不替代真实模型联调。

专用 Rehab 模拟器夹具仍可启动：

```powershell
$env:DUO_TEST_FIXTURE = '1'
$env:DUO_TEST_PASSWORD = 'TEST-ONLY-UNIQUE-PASSWORD'
node fixture.mjs
```

固定监听 `127.0.0.1:18765`，数据只存在内存。测试数据不能作为真实患者证据。

## 范围与限制

- Sport 教练计划、报告共享、社区、媒体上传、营养云同步尚无独立细粒度业务端点；当前 `/v1/sport/state` 是本人快照同步边界。
- 没有真实训练控制、原始 ADC 上传、原生算法移植或历史逐点波形 API。
- SQLite 同步驱动适合本地联调和小规模单实例，不是高并发横向扩展数据库。
- 本地启动脚本面向开发和演示环境，不替代生产 HTTPS、密钥管理、数据库备份恢复、正式签名、真机和真实硬件验收。
