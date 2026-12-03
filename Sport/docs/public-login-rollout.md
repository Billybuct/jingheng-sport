# 竞衡 APK 公网登录上线手册

## 结论与当前状态（2026-11-27）

公网服务器式登录已经启用。因 `api.yangzihao-treehole.cn` 在腾讯云大陆 CVM 上尚未完成 ICP 备案，当前会被平台备案页拦截；Sport 1.1.1（versionCode 10）临时内置 CloudBase HTTPS 地址 `https://myobalance-duo-d1g8u7yyg03e9b2c8-1437600415.ap-shanghai.app.tcloudbase.com`，`LOCAL_DEMO=false`。数据库 readiness、登录、Token、档案、状态同步、退出与真实 DeepSeek Agent 均已通过该公网链路冒烟。

CloudBase 默认域名仅适合当前小批量开发测试，存在频率与稳定性限制。完成 ICP 备案后应把 APK 入口恢复到 `https://api.yangzihao-treehole.cn`，移除临时 CloudBase 转发并关闭 CVM 的 18765 公网入口。

要让分发账号可直接登录，必须同时满足：

1. 独立公网 HTTPS API 域名或 CloudBase 服务地址；
2. 容器运行 `backend/api-service`，并将持久存储挂载到 `/data`；
3. 在该持久数据库中批量初始化账号；
4. 用公网地址跑完登录冒烟；
5. 用同一地址重新构建并分发 Sport APK。

官网和 API 最好使用两个 origin，例如 `www.example.com` 与 `api.example.com`。不要再把官网 origin 当作 API origin。

## 已落地的安全措施

- Android 在发送密码前先请求 `/v1/health/ready`，只在响应明确为 `status=ok`、`service=sport-api`、`database=ready` 时继续登录。
- `SPORT_CLOUD_URL` 可通过 Gradle 属性或同名环境变量注入，无需修改 Kotlin 源码。
- `provision-batch.mjs` 可一次生成或导入最多 50 个分发账号，服务层以单个事务写入整批账号。
- 账号密码使用随机 salt + scrypt 保存；后端数据库不保存明文密码。
- 生成模式的账号交付文件使用“仅新建、不覆盖”，避免误覆盖唯一的明文交付清单。
- `smoke-login.mjs` 会验证健康、登录、当前用户、Sport 档案、Sport 状态和退出，不打印密码或 Token。

## 生成首批账号

以下命令在目标持久数据库上运行。`DUO_BATCH_OUTPUT` 应放在项目外的受控目录；不要放进镜像、代码仓库或聊天记录。

```powershell
cd backend\api-service
$env:SQLITE_PATH = 'D:\secure-data\sport.sqlite'
$env:DUO_BATCH_GENERATE_COUNT = '5'
$env:DUO_BATCH_ID_PREFIX = 'ATH-PILOT-'
$env:DUO_BATCH_USERNAME_PREFIX = 'jingheng'
$env:DUO_BATCH_NAME_PREFIX = '竞衡体验用户'
$env:DUO_BATCH_OUTPUT = 'D:\secure-handoff\pilot-accounts.json'
node provision-batch.mjs
```

若需将已审核的账号清单导入数据库，JSON 根对象格式为 `{ "accounts": [...] }`，每项包含 `id`、`username`、`password`、`name`、`role`。然后运行：

```powershell
$env:SQLITE_PATH = 'D:\secure-data\sport.sqlite'
$env:DUO_BATCH_FILE = 'D:\secure-handoff\approved-accounts.json'
node provision-batch.mjs
```

重复导入会更新凭据并撤销对应账号的旧 Token。不要把重复导入当作无副作用的健康检查。

## 公网部署必检项

- 使用 `backend/api-service/Dockerfile` 构建镜像；公网平台入口转发到容器端口 `18765`。
- 将持久卷挂载到 `/data`，确认 `SQLITE_PATH=/data/mobile.sqlite`。没有持久卷时，容器重建会丢失账号与训练数据。
- 保持单实例运行；当前 SQLite 方案不支持多实例共享写入。
- 平台负责可信 HTTPS 证书和 TLS 终止；不要向公网暴露明文 HTTP。
- 设置 DeepSeek 相关环境变量和密钥。即使模型暂不可用，登录、档案和训练状态仍应正常；Agent 会单独返回可诊断错误。
- 部署后先访问 `/v1/health/ready`，必须收到 JSON 且 `service` 为 `sport-api`、`database` 为 `ready`。
- 备份数据库时停止 API，或同时保留 SQLite 主文件、WAL 和 SHM；不要只复制正在运行的主文件。

## 公网端到端冒烟

```powershell
cd backend\api-service
$env:SPORT_API_URL = 'https://myobalance-duo-d1g8u7yyg03e9b2c8-1437600415.ap-shanghai.app.tcloudbase.com'
$env:DUO_BATCH_FILE = 'D:\secure-handoff\pilot-accounts.json'
node smoke-login.mjs
```

成功输出只含账号 ID、角色和检查列表，不含密码或 Token。若公网地址返回 HTML、跳转、404 或错误服务标识，冒烟会立即失败。

## 构建可直接登录的 APK

```powershell
cd Sport
$env:SPORT_CLOUD_URL = 'https://myobalance-duo-d1g8u7yyg03e9b2c8-1437600415.ap-shanghai.app.tcloudbase.com'
.\gradlew.bat :frontend:android-app:testSportDebugUnitTest :frontend:android-app:assembleSportDebug
```

生成 APK 后仍需在未配置过旧 endpoint 的干净手机上验证一次。旧安装可能在 SharedPreferences 中保留手工服务地址；若需要覆盖测试，先在登录页打开“服务地址”核对，或在确认无数据保留要求后清除旧应用数据。

## 首批账号分发规则

- 每位体验者使用独立账号，不共享密码，便于停用、审计和数据隔离。
- 账号文件通过受控的一对一渠道分发，不随 APK 一起公开发布。
- 首批建议 5–20 人；当前后端是单进程 SQLite，不按公测高并发设计。
- 遗失或泄露时重新建档同一 ID 可轮换密码并撤销旧 Token；不要直接修改数据库摘要字段。
- 账号上线后应保留每日备份和异常登录日志，但日志不得记录密码、Bearer Token 或请求正文。

## 本次本机 pilot 资产

- 数据库：`runtime/pilot.sqlite`
- 5 个账号的受控交付清单：`private/pilot-accounts-2026-11-24.json`

二者都已由 `.gitignore` 排除。正式服务器已保留原账号并导入 5 个体验账号；本机已通过 CloudBase HTTPS 回退链路完成 `ready → login → me → profile → state → logout`，且 Agent 返回 `deepseek-flash` 的非空真实响应。账号清单仍不得随 APK 分发或提交到代码仓库。
