# 竞衡 1.0 · 构建与质量记录

最后核对：2026-11-17（Asia/Shanghai）。本文只记录当前源码和本轮实际执行结果；旧 APK、旧模拟器日志和保留工程的结果不作为当前构建背书。

## 1. 交付对象

| 项目 | 值 |
|---|---|
| APK | `dist/竞衡-1.0.0-debug.apk` |
| applicationId | `com.myobalance.duosport.preview` |
| 应用标签 | `竞衡` |
| versionCode / versionName | `8` / `1.0.0` |
| minSdk / targetSdk | 26 / 35 |
| 启动 Activity | `com.myobalance.duo.MainActivity` |
| 签名 | Android Debug，APK Signature Scheme v2 验证通过 |
| zipalign | 验证通过 |
| 文件大小 | 35,563,505 bytes |
| SHA-256 | `d1e6ee36ea0a7187a14bde4a8d4d76cfd18ef8e605550253306e4001f3d594bf` |

源 APK 与 `dist` 交付 APK 的 SHA-256 一致；`dist/SHA256SUMS.txt` 记录同一摘要。Debug 签名可直接侧载安装，但不是应用商店正式发行签名。

## 2. 自动化结果

### 2.1 后端

在 `backend/api-service` 执行：

```powershell
npm run check
npm test
```

结果：

- Node 语法检查全部通过；
- 50 tests，50 pass，0 fail，0 skipped；
- 覆盖配置本地域名边界、6 级数据库迁移、嵌套事务、提示词加载、Ollama/OpenAI 两种协议、超时/并发/队列、授权矩阵、输入限制、DTO、版本冲突、幂等重放与关联日志；
- 新增回归确认裸 `/v1/patients/{patientId}` 的 PUT 返回 404，只有 `/profile` 路径可写。

### 2.2 Android JVM

| Gradle task | suites | tests | failures/errors/skipped |
|---|---:|---:|---:|
| `testSportDebugUnitTest` | 5 | 68 | 0 / 0 / 0 |
| `testRehabDebugUnitTest` | 4 | 43 | 0 / 0 / 0 |

共享协议测试会分别进入两个 flavor；表中为 Gradle 当前 XML 报告的实际执行数，不把同一共享测试描述成两个不同算法用例。

Sport 重点覆盖：

- endpoint 安全策略与 Debug 私网 HTTP 边界；
- `/v1/login`、`/v1/me`、profile/state DTO 与 `expected_version`；
- owner 迁移与冲突停止；
- 会话/消息完整 cursor 分页和游标循环保护；
- Agent 稳定 `client_message_id` 重试；
- 训练、饮食、社区和普通/模拟/设备模式领域规则。

Rehab 重点覆盖：

- 登录、角色、患者归属和三端隔离；
- patient/session/advice/admin 全量 cursor 分页；
- profile/prescription/review/admin 写入当前版本；
- AI draft 成功后重新加载 advice；
- report、导出、四模式和损坏/未来存储保护。

### 2.3 Assemble 与 Lint

本轮执行：

```powershell
.\gradlew.bat `
  testSportDebugUnitTest testRehabDebugUnitTest `
  assembleSportDebug assembleRehabDebug `
  lintSportDebug lintRehabDebug
```

最终结果：`BUILD SUCCESSFUL`，105 actionable tasks。

| flavor | APK 组装 | Lint errors | Lint warnings |
|---|---|---:|---:|
| Sport Debug | 通过 | 0 | 20 |
| Rehab Debug | 通过 | 0 | 70 |

本轮修复了 Rehab 缺失的 9 条中文翻译和 `ReportExport.kt` 的中间 BOM。仍保留的 warning 主要是依赖版本、资源/文案和静态建议；不以升级依赖或改变算法来伪造“零 warning”。

### 2.4 API 35 模拟器与复刻界面端到端

测试设备：`JingHeng_API35`（Android 15 / API 35）。

- `connectedSportDebugAndroidTest`：43 tests，43 pass，0 fail；
- 定向 `ModernAppSmokeTest`：从复刻登录页打开服务地址设置，使用服务端账号登录并进入复刻首页；
- Agent 页面实际调用本地 DeepSeek，收到 assistant 回复；
- 训练页面创建真实训练流、记录组次并保存报告；
- 冷安装后应用标签为“竞衡”，启动后显示与 `UI-GALLERY.html` 对应的手掌背景、玻璃登录卡片和原复刻布局。

## 3. 契约核验

- OpenAPI：23 个 path、28 个 operation；
- Sport Android 的每个在线调用均存在对应后端端点：认证 3 个、Sport 4 个、Agent 3 个；
- Rehab Android 调用的认证、患者、档案、处方、会话、建议、复核和管理端点继续存在；
- 列表统一消费 `page.has_more/next_cursor`，客户端有 100 页/20000 条硬上限并检测游标循环；
- Sport profile/state、Rehab profile/review/admin 强制当前 `expected_version`；相同内容重试返回 `replayed=true`；
- 运行时未保留 OpenAPI 未声明的裸 patient PUT；
- Agent Prompt 的唯一来源为 `backend/api-service/Agent Prompt.md`，Docker 白名单已包含该文件。

当前静态和自动化核验未发现 **BLOCKING** 契约缺口。

## 4. 真实本地 DeepSeek 冒烟

环境：便携 Ollama 0.40.14、`deepseek-r1:1.5b`、原生 `/api/chat` 模式，后端单并发、120 秒超时。

实测结果：

1. `/v1/health/ready` 返回 200、数据库 ready、migration version 6；
2. 本地运动员账号登录成功，`/v1/me` 返回服务端角色；
3. Sport profile 与 state 首次写入均得到 version 1；以相同 `expected_version=0` 重试均返回 `replayed=true` 且版本不增加；
4. `/v1/agent/chat` 返回 201、非空 assistant content、模型名、usage 与 finish reason；端到端约 31 秒；
5. 后端响应未包含 Ollama `message.thinking`，也不回传 `<think>` 内容；
6. 相同 `client_message_id` 的协议级幂等由自动测试覆盖。

限制：本次 1.5B 模型生成内容出现目标动作相关性不足。该结果证明模型服务、认证、最小上下文、超时、解析、持久化和幂等链路工作，不证明生成建议专业正确。正式使用前仍需更强模型、固定安全/相关性基准集和人工抽检。

## 5. 安全与运维核验

- token 使用 Android Keystore 加密保存；登出清除本地 token，服务端撤销 token；
- Release endpoint 只允许 HTTPS；Debug 明文 HTTP 仍由代码限制为 loopback/RFC1918/`.local`；
- 服务端对患者、Sport owner、Agent conversation 和管理角色执行独立授权；
- 写端点有事务、条件更新或唯一幂等约束，不依赖前端防抖；
- DTO 不返回密码摘要、token、数据库实体或堆栈；日志不记录请求正文和秘密；
- `start-local.ps1` 通过 PowerShell AST 语法检查；密码由 SecureString 交互读取，不写入脚本、日志或状态文件；
- `.dockerignore` 已允许 `Agent Prompt.md`，但当前机器没有 Docker CLI，未执行真实镜像构建。

## 6. 尚未完成的环境验证

以下项目没有用当前构建取得最终通过记录，因此本文不声称已完成：

1. Rehab connected Android tests 本轮未在 API 35 模拟器重跑；Rehab 的 JVM、assemble 和 Lint 已通过。
2. 实体手机上的覆盖升级、系统字体、Android 12+ 蓝牙权限、HC-05/SPP、Wi-Fi 板卡、断线/后台、功耗和长时间运行。
3. 真实肌电采集、静息/参考校准、算法对拍和临床有效性；当前 `realTrainingControl=false`，不得把模拟或手工记录解释成真实测量。
4. 正式签名、应用商店发行、Docker 镜像实构建、生产数据库、备份恢复和监控告警。

## 7. 最终复验命令

后端：

```powershell
Set-Location backend\api-service
npm run check
npm test
```

Android（中文路径环境使用已经建立的 ASCII junction）：

```powershell
$env:JAVA_HOME = 'D:\codex-jdk21'
$env:GRADLE_USER_HOME = 'D:\codex-gradle-home'
Set-Location D:\codex-sport
.\gradlew.bat testSportDebugUnitTest testRehabDebugUnitTest `
  assembleSportDebug assembleRehabDebug lintSportDebug lintRehabDebug
```

本地服务：

```powershell
Set-Location D:\比赛—项目\卓璞智康产品\Sport
.\start-local.ps1
```

首次运行会提示设置本地账号密码。在复刻登录页点击底部“竞衡 · 智能运动康复”打开服务地址设置；Android 模拟器使用 `http://10.0.2.2:18765`，实体设备使用同一局域网内电脑地址并确保防火墙只开放受信网络。

## 8. 判定规则

- 后端、JVM、assemble 或 Lint 任一失败：不得重新封包；
- OpenAPI 与运行时/Android 任一字段不一致：标为 **BLOCKING**；
- 缺服务端资源归属或角色校验：标为 **P0**；
- 缺事务、条件更新、幂等或服务端输入边界：标为 **P1**；
- APK 哈希、包名、版本、标签或签名与本文不一致：停止交付并重新核验；
- 模拟器/实体设备未实跑的项目只能写“未验证”，不能引用旧记录替代。
