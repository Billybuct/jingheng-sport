# 项目开发文档

## 1. 定位

本文面向技术部的工程人员。内容覆盖：

- 产品边界与总体架构；
- Android 前端的模块、状态、关键类与函数；
- Node.js 后端的端点、DTO、授权、事务和幂等机制；
- SQLite 表、索引与迁移；
- 本地 Ollama 与 DeepSeek 官方 API 两种 Agent 链路；
- 构建、运行、测试、发布和故障排查；

## 2. 项目目标

### 2.1 目标

竞衡是一套前后端分离的 Android 训练应用，核心目标如下：

- 在 Android 端提供个人训练、动作内容、训练记录、饮食记录、社区内容、设备连接及离线工作区；
- 使用独立 API 服务完成账号认证、Sport 档案与状态同步、Agent 会话及 Rehab 业务兼容；
- 通过本地 Ollama 或 DeepSeek 官方 API 提供训练辅助 Agent；
- 对资源归属、角色权限、并发更新、重复请求、输入边界和敏感字段实施服务端约束；

### 2.2 边界说明

- 当前真实肌电训练控制未开放，`LIVE` 仅保留领域状态。
- Agent 不能执行诊断、处方、设备控制或数据库写操作。
- Android Debug 构建可连接回环地址、模拟器宿主地址和 RFC1918 私网 HTTP；Release 构建只接受 HTTPS 云服务，设备自身 `192.168.4.1` 通道由设备网络安全配置单独处理。
- 在线 Sport 账号只接受 `athlete` 或 `patient` 角色。教练、场馆和运营工作区目前还没增加。
- 后端采用单进程、单 SQLite 数据库的本地部署模型，目前不是多实例高吞吐集群方案，后续适配高并发调整。

## 3. 总体架构

```mermaid
flowchart LR
    U[Android 用户] --> A[竞衡 Sport / Rehab APK]
    A --> L[本机状态与检查点\nSharedPreferences + JSON]
    A --> D[设备传输层\nSport: BLE / WiFi\n保留历史 SPP]
    A -->|HTTPS 或 Debug 私网 HTTP| API[Node.js API Service :18765]
    API --> DB[(SQLite WAL)]
    API -->|Ollama native /api/chat| DS[本地 DeepSeek-R1]
    API -->|可选 HTTPS /chat/completions| CLOUD[DeepSeek 官方 API]
    API --> LOG[结构化 JSON 日志]
    A -->|当前 Sport 1.1.1 默认 HTTPS| EDGE[CloudBase edge proxy :3000]
    EDGE -->|仅转发 /v1| API
    D --> HW[DuoSport 设备]
```

### 3.1 主要数据流

1. `MainActivity` 创建共享 `DeviceModel` 并调用 flavor 内的 `ProductEntry`；Sport 的 `ProductEntry` 进入与 `UI.html` 对齐的复刻界面 `ModernPreviewApp`，Rehab 则进入独立门户。
2. 登录成功后，客户端并行读取 `/v1/sport/profile` 和 `/v1/sport/state`。
3. 本机 `sport-local` 所有权数据迁移到服务端用户 ID；跨账号临床/训练数据拒绝迁移。
4. 本机状态变化经 1.5 秒防抖后，以 `expected_version` 写入服务端；写入响应丢失时，相同内容可安全重放。
5. Agent 页面读取游标分页会话和消息；发送时使用稳定的 `client_message_id`，网络结果不确定时保留原 ID 重试。
6. 后端构造系统提示词、最小化训练上下文和历史消息，按配置调用本地 Ollama 或 DeepSeek 官方 API；思考字段不会返回给客户端。官方调用会将这些输入发送至模型服务，测试应使用不含真实健康隐私的内容。
7. USB 演示构建可在 `LOCAL_DEMO=true` 时调用 `/v1/local-demo/session`，通过 `adb reverse` 访问电脑回环地址；该端点默认关闭，不是公网免密登录能力。

## 4. 统一开发技术栈

|  | 技术栈 | 当前设置 |
|:-:|---|---|
| Android | Kotlin、Jetpack Compose、Material 3 | `compileSdk 35`、`targetSdk 35`、`minSdk 26` |
| Android 构建 | Gradle 8.11.1、AGP 8.9.2、Kotlin 2.1.20 | 最低 JDK 17，字节码目标 Java 17；本次交接在 JDK 21 复验通过 |
| Android 状态 | `AndroidViewModel`、`StateFlow`、`SharedPreferences`、JSON | 云 Token 使用 Android Keystore AES-GCM |
| 后端 | Node.js 原生 HTTP、ESM | Node.js `>=22.13.0`，推荐 Node 24 |
| 数据库 | `node:sqlite` 的 `DatabaseSync` | SQLite、WAL、`busy_timeout=5000` |
| Agent | 本地 Ollama / DeepSeek 官方 API | 默认仍为本地 `/api/chat`；官方模式使用 `https://api.deepseek.com/chat/completions`，需单独配置并真实验收 |
| 接口规范 | OpenAPI 3.1 | `backend/api-service/openapi.yaml` |
| 后端测试 | Node.js Test Runner | 2026-12-03：API 93/93、CloudBase proxy 3/3 通过；不包含真实付费模型调用 |
| Android 测试 | JUnit4、AndroidX Test、Compose UI Test | 2026-12-03 JVM：Sport 224/224、Rehab 113/113 通过；本次未跑 connected/实物测试 |

## 5. 目录结构

```text
Sport/
├─ build.gradle.kts                 # 根 Gradle 插件声明
├─ settings.gradle.kts              # 仓库与模块声明
├─ gradle.properties                # Gradle/JVM 与路径兼容设置
├─ gradlew / gradlew.bat            # Gradle Wrapper
├─ README.md                        # 项目快速说明
├─ start-local.ps1                  # 本地 Ollama、账号和 API 一键启动
├─ start-deepseek.ps1               # DeepSeek 官方 API 安全密钥配置与本机后端启动
├─ start-usb-demo.ps1               # USB 演示后端、ADB reverse 与可选 APK 安装
├─ stop-usb-demo.ps1                # 仅停止脚本登记的 USB 演示服务并移除 reverse
├─ backend/
│  ├─ api-service/
│     ├─ Agent Prompt.md            # Agent 系统提示词唯一来源
│     ├─ server.mjs                 # 服务入口、优雅关闭与导出
│     ├─ provision.mjs              # 账号、医生关系、Sport 授权初始化
│     ├─ fixture.mjs                # 测试/样例数据工具
│     ├─ openapi.yaml               # 完整 HTTP 契约
│     ├─ Dockerfile                 # Node 24 容器定义
│     ├─ package.json               # check/test/start 脚本
│     ├─ lib/
│     │  ├─ auth.mjs                # 密码、Token、角色与患者归属
│     │  ├─ config.mjs              # 环境变量解析与安全校验
│     │  ├─ database.mjs            # 表、迁移、事务、审计
│     │  ├─ deepseek.mjs            # 提示词加载、并发闸门、模型客户端
│     │  ├─ service.mjs             # DTO、业务函数、路由与错误处理
│     │  ├─ sport-domain.mjs        # Sport 输入/快照验证和 DTO 投影
│     │  └─ validation.mjs          # 通用输入与分页校验
│  │  └─ *.test.mjs                 # 配置、数据库、Agent、服务与领域测试
│  └─ cloudbase-proxy/              # 公网 CloudBase 边缘转发，仅代理 /v1，不保存业务数据
├─ frontend/
│  └─ android-app/
│     ├─ build.gradle.kts           # flavor、依赖、包名、版本和应用名
│     └─ src/
│        ├─ main/                   # 两个 flavor 共用的设备、协议和 Activity
│        ├─ sport/                  # 竞衡 Sport 领域、UI、云同步和资源
│        ├─ rehab/                  # Rehab 领域、门户、报告导出和资源
│        ├─ debug/                  # Debug 私网明文网络配置
│        ├─ rehabDebug/             # Rehab Debug 网络配置
│        ├─ testSport/              # Sport JVM 单元测试
│        ├─ testRehab/              # Rehab JVM 单元测试
│        ├─ androidTestSport/       # Sport 设备/模拟器测试
│        └─ androidTestRehab/       # Rehab 设备/模拟器测试
├─ dist/                            # 当前及历史 Debug APK；当前常规体验包为 Sport.apk
├─ Figures/                         # Sport 动作媒体与内容素材
├─ docs/                            # 安全审计、质量与 UI 审计资料
├─ runtime/                         # 本机数据库、WAL/SHM、日志和进程状态；敏感且不应交付
├─ private/                         # 受控账号材料；敏感且不应提交或公开分发
└─ tools/scripts/                   # 内容同步、审计、预览、设备测试、打包脚本
```

## 6. Android APP

| 变体 | 应用名 | applicationId | 版本 | 入口特点 |
|---|---|---|---|---|
| `sportDebug` | 竞衡 | `com.myobalance.duosport.preview` | `1.1.1` / 10 | 复刻界面、云登录、Sport 训练与 Agent；默认 CloudBase HTTPS 入口 |
| `rehabDebug` | 肌衡 Rehab 内测 | `com.myobalance.duorehab.preview` | `0.6.0-task-journey` / 6 | 患者/医生/管理员门户与本机演示 |

`MainActivity` 调用各 flavor 提供的同名 `ProductEntry`。Sport 的 `ProductEntry` 委托给 `ModernPreviewApp`，这是 APK 的正式启动界面；Rehab 的 `ProductEntry` 委托给原有门户 `ProductApp`。因此两个 flavor 可以共享 Activity，同时保持入口与业务状态隔离。

## 7. Android 共享层

### 7.1 入口与权限

`MainActivity.kt`

- `onCreate()`：创建 `DeviceModel`，设置 Compose 内容，并向 flavor 内的 `ProductEntry` 注入扫描设备和打开蓝牙设置的回调。
- `loadDevices()`：按 Android 版本申请蓝牙扫描/连接权限；Sport 入口扫描 BLE，其他 flavor 保留经典蓝牙入口。
- `read()`：Sport 调用 `discoverBle()`；其他 flavor 刷新经典蓝牙配对列表并启动发现。BLE 不要求先进行经典蓝牙配对。

Manifest 声明网络、蓝牙和兼容权限。应用进入后台时设备连接会被主动断开，避免继续持有贴身设备通道。

### 7.2 设备传输

| 文件/类型 | 关键函数 | 职责 |
|---|---|---|
| `Transport.kt` / `DuoLink` | `connect`、`send`、`disconnect`、`close` | 蓝牙和 WiFi 的统一传输接口 |
| `TransportEpoch` | `next()`、`current()` | 连接代次栅栏，丢弃旧连接回调 |
| `BluetoothLink.kt` | `paired()`、`discover()`、`connect()`、`pump()` | 经典蓝牙 SPP 扫描、配对校验、Socket 连接和字节读取 |
| `BleLink.kt` | `discover()`、`connect()`、`send()`、`disconnect()` | Sport 固件 BLE GATT、TX 订阅、订阅时 DEVICE 身份通知、单字符有响应写及通知组帧；INFO UUID 已核对，当前未主动读取 INFO/协商更大 MTU |
| `WifiLink.kt` | `connect()`、`open()`、`poll()`、`fetch()`、`consume()` | 连接设备热点并轮询设备 JSON 快照 |
| `Protocol.kt` / `DuoProtocol` | `parse(line)` | 解析帧并拒绝非法数值、时间戳和字段 |
| `LineFramer` | `feed(bytes)` | 将字节流切分为有界文本帧 |
| `TimestampGate` | `accept(timestamp)`、`reset()` | 拦截倒序/重复时间戳 |
| `DeviceModel.kt` / `DeviceSample.kt` | `connect`、`connectBle`、`connectWifi`、`observeSamples`、`send`、`goMenu`、`goTo`、`retryCal` | 聚合连接状态、身份、帧、心电点和串行遥控；F 帧通过无重放的直接观察回调交给 Sport 采集器，不使用可能合并的显示 StateFlow 代替采集事件；保留连接/boot/校准代次屏障 |
| `DeviceControlGuard.kt` / `CalibrationBoundary` | 连接、boot、收包新鲜度、原始按键和校准 epoch 屏障 | 纯逻辑连接/设备会话/数据失效守卫；阻止切页前同 epoch 的在途 C 恢复有效性；校准重试只认当前失败阶段 |

`frameUsable(frame, fresh, calibrated)` 仅在帧存在、数据新鲜且完成校准时返回真；`guidance(...)` 只生成连接/校准提示，不生成医疗结论。

## 8. 前端设计

### 8.1 

`SportDomain.kt` 的主要类型：

| 类型 | 说明 |
|---|---|
| `SportMovement` | 动作 ID、部位、目标肌、观察肌、器械、场景、难度、默认组次、内容版本和肌电支持状态 |
| `SportDose` | 一个动作在训练单中的组数、次数和休息秒数；`valid()` 校验 `1..10` 组、`1..100` 次、`0..600` 秒 |
| `SportProfile` | 用户 ID、称呼、经验、目标、场景、训练时长及可空身体资料 |
| `SportOrigin` | 训练单来源、任务 ID、版本、标签和备注 |
| `SportFlow` | 当前训练状态机、动作/组索引、输入、计时、日志和跳过项；可选 `emg` 采集摘要随检查点保存 |
| `SportReport` | 已完成训练快照、实际日志、来源、感受、所有者、教练复盘及可选 `emg`；见第 8.17 节 |
| `SportMembership` | 场馆、教练、计划授权和报告授权；两类授权彼此独立 |
| `SportAssignment` | 教练下发训练单的版本、状态、报告和备注 |
| `SportTemplate` | 个人或教练训练模板 |

`SportMode`：

- `ORDINARY`：普通手工训练，组次仍由用户确认；本轮允许附带独立的设备 F 帧观察摘要，不代表开启真实肌电判定；无采集的旧报告语义不变；
- `DEMO`：Duo 模拟流程，不代表设备测量；
- `LIVE`：真实肌电训练，当前不开放。

`SportRules` 是纯领域状态机：

- `begin()` 创建训练流；
- `advance()` 按模式推进准备、热身、训练、休息和总结；
- `tick()` 推进倒计时；
- `input()`、`log()`、`skip()` 处理实际组次；
- `pause()`、`resume()`、`background()`、`end()` 处理生命周期；
- `report()` 只在总结阶段形成报告；
- `starter()` 依据档案、部位和器械生成安全起始训练单；
- `estimatedMinutes()` 估算训练单时长。

### 8.2 本机状态与持久化

`SportState` 汇总档案、训练单、当前流程、报告、场馆关系、饮食、社区、模板和 UI 状态。`SportModel` 是唯一的本机写入口：

- 所有更新经 `update(block)` 完成，并立即持久化；
- 训练进行中调用 `checkpoint()` 保存检查点；
- `SportCodec.encode/decode` 使用 schema 4 JSON；
- 云快照覆盖前保存本地备份；
- `bindCloudOwner()` 和 `SportOwnerMigration.migrate()` 更新所有自有引用，不能把陌生账号数据绑定给当前账号；
- 当前活动训练流不上传，避免另一设备覆盖进行中的本机流程。
- `SportEmgCodec` 对可选 `report.emg` / pending flow 的摘要做对称读写与严格校验；旧报告缺字段或为 null 仍可读取。根 schema 保持 4，不将连续原始波形塞进全量云快照。

`SportModel` 的业务函数按域分组：

| 域 | 主要函数 |
|:-:|---|
| 档案/云 | `profile`、`bindCloudOwner`、`applyCloudProfile`、`applyCloudSnapshot` |
| 训练单 | `put`、`remove`、`move`、`importPlan`、`saveTemplate`、`removeTemplate` |
| 训练流 | `begin`、`advance`、`check`、`pause`、`resume`、`background`、`skip`、`input`、`log`、`end`、`save`、`discard` |
| 报告/授权 | `report`、`reflection`、`shareReport`、`membership`、`assign`、`withdraw`、`receive`、`review` |
| 场馆/记录 | `equipment`、`gymName`、`meal`、`removeMeal`、`note` |
| 营养 | `fuelSettings`、`fuelOptions`、`food`、`removeFood`、`replaceFood`、`customFood`、`favoriteMeal`、`reuseMeal` |
| 社区 | `post`、`comment`、`social`、`flag`、`moderate`、`bookmark`、`joinSpace`、`readMessage`、`circleDraft` |

### 8.3 云登录与同步

`SportCloud.kt` 包含四层：

1. `SportEndpointPolicy.normalize(raw, debug)`：规范化端点；拒绝凭据、query、fragment、非根路径和 Debug 之外的公网 HTTP。
2. `SportVault`：保存服务地址；使用 Android Keystore AES-GCM 加密 Bearer Token。
3. `SportApi.request(...)`：`HttpURLConnection` 客户端；不跟随重定向，限制响应为 512 KiB，携带请求关联 ID，并把安全错误转换为 `SportHttpError`。
4. `SportCloudModel`：恢复会话、登录、初始拉取、版本同步、会话分页、消息分页和 Agent 安全重试。

关键函数：

- `bind(model)`：绑定本机 `SportModel`，恢复 Token 并调用 `/v1/me`；
- `login(endpoint, username, password)`：校验端点、登录、保存 Token、校验角色并初始同步；
- `initialSync(model)`：并行读取 profile/state，解决远端两类版本不一致；
- `sync(showBusy)`：在互斥锁内按版本写 profile 和 state，逐个推进已确认版本；
- `loadConversationsInternal(select)`：循环消费 `next_cursor`，检测游标循环；
- `openConversation(id)`：分页读取全部消息；
- `sendAgent(message)`：生成稳定 `client_message_id`；
- `submitAgent(pending)`：网络结果不确定时保留 pending；
- `retryAgent()`：使用同一个 ID 重试；
- `discardPendingAgent()`：由用户明确放弃未确认请求。

### 8.4 UI 入口

- `ProductApp.kt`：提供 Sport flavor 的 `ProductEntry`，将正式入口委托给 `ModernPreviewApp`；文件内同时保留高级/本机工作台和旧路由组件，供功能复用与回归测试，不替换复刻启动界面。
- `SportUi.kt`：`SportFrame`、导航、动作媒体、训练单导入、语音等共用组件。
- `SportCircle.kt`：社区、内容审核和 Agent 会话 UI。
- `SportEcosystem.kt`：发现、收藏和消息。
- `SportNutrition.kt` / `SportFuel.kt`：饮食目标、食物记录和估算规则。
- `SportContent.kt` / `SportDesign.kt`：动作内容、姿态和教学素材映射。
- `SportModernApp.kt`：Sport APK 的正式复刻界面入口 `ModernPreviewApp`。它保留原启动页、登录页、首页、训练、方案设计、消息和 Agent 的视觉结构，并把登录、会话恢复、档案/状态同步、Agent、训练计划、组次记录和报告保存接入真实模型与后端。

### 8.5 首页统计数字显示约束

- `SportModernApp.kt` 的 `MetricCard` 用于首页的已完成、完成率和平均时长统计卡片。
- 数值采用单行显示（`maxLines=1`、`softWrap=false`）；宽度不足时逐步缩小字号（从 25 sp 到最低 8 sp），避免 `100%` 的百分号换行。可用宽度、数值或系统字体缩放变化时重新计算。
- 数值行统一使用 32 sp 行高，避免完成率换行造成中间卡片被撑高、下方标签错位；统计计算及后端接口不变。
- 初次修改仅完成源码级检查；后续已使用本机 JDK 17 和 Android SDK 35 编译生成包含本次修改的 UI 验收 APK，详见第 8.8 节。模拟器或真机上的百分比渲染仍待验收，不使用旧质量记录替代本次验证。
- 后续验收：在窄屏及不同系统字体大小下检查 `0%`、`99%`、`100%` 均完整单行显示、不裁剪，并确认三张统计卡片高度及标签对齐。

### 8.6 Sport 应用图标

- Sport「竞衡」桌面应用图标使用用户提供的绿色手臂持哑铃图片，资源为 `frontend/android-app/src/sport/res/drawable/ic_duo.png`（512 × 512、RGBA PNG）。当前版本已收紧原图外围透明留白和多余阴影，在画布四边保留 8 px 透明轮廓边距；主体等比例缩放，不重绘、不改色。尺寸核查及设备验证见第 8.9 节。
- 共享 Manifest 继续引用 `@drawable/ic_duo`；Sport source set 提供同名图标覆盖共享资源。共享 `src/main/res/drawable/ic_duo.xml` 保持不变，Rehab 继续使用原图标。
- 本次只替换 Sport 桌面应用图标；启动页 `LaunchPage` 和 `公司图标.jpg`、界面布局、应用名称、功能、后端及首页统计修复均不变。
- 已通过源码/资源级检查：PNG 尺寸、按当前裁切与缩放规则生成的像素一致性、Manifest 引用及变更范围。APK 的编译图标继续引用 `res/drawable/ic_duo.png`；尺寸修正版已覆盖安装到当前蓝叠实例并核对桌面，详见第 8.9 节。原交付 APK 和首次 UI 验收 APK 保留不变。
- 后续验收：在签名兼容条件下覆盖安装 Sport APK，或使用空白模拟器/测试设备安装，检查桌面与系统应用信息页的图标；本次包与原包的签名差异见第 8.8 节。如桌面仍显示旧图标，检查启动器图标缓存，避免为刷新图标直接清除用户数据。

### 8.7 两页统一成长勋章图案

- `SportModernApp.kt` 的个人中心 `ProfilePage` 和「查看全部」详情页 `MedalsPage` 均调用共享 `GrowthMedalRow(state)`，统一使用用户提供的四张 PNG，并按「首次完成 → 3 天 → 7 天 → 社区勋章」排列。保留 54 dp 图案尺寸、68 dp 勋章列宽、各页卡片和周边布局；当前解锁规则见第 8.11 节。
- 素材存放于 `frontend/android-app/src/sport/assets/ui/medals/`，保持原始 1024 × 1024 RGBA PNG 字节，不裁剪、改色或叠加旧圆形底图：

| 原文件 | 项目资源名 | 两页统一标签 |
|---|---|---|
| `首次完成.png` | `first_complete.png` | 首次完成 |
| `20天.png` | `three_days.png` | 3 天 |
| `7天.png` | `week.png` | 7 天 |
| `社区新星.png` | `community_star.png` | 社区勋章 |

- 原「20天」图案未内嵌数字，可直接用于 3 天展示；`twenty.png` 已重命名为 `three_days.png`，原「累计 20 次」勋章标签不再使用。首次完成与 7 天的原图案对应关系不变。
- `Medal` 使用传入的资源路径和 `ContentScale.Fit` 完整显示原图。两页共用一处顺序、标签及状态计算，避免分别修改导致展示不一致。PNG 原文件不变；锁定训练勋章仅在渲染时去色、降低透明度并加锁标记。
- 训练勋章已新增前端解锁判断；社区勋章依用户要求仅展示，不设置或显示规则，不标注为「已解锁」。详情页的「累计训练 28 天」「20 次训练、386 分钟」演示文案及成长曲线仍保留，本次解锁修复不涉及这些训练统计。
- 已完成源码/资源顺序检查、原图字节一致性检查、实际编译及当前蓝叠两页截图验收，详见第 8.10 节。

### 8.8 桌面图标视觉设计

- 核查依据为 Android 官方图标设计、屏幕密度和 Image Asset Studio 文档。dp 是密度无关单位，不能直接把 PNG 的 512 × 512 像素当成桌面显示尺寸。例如 48 dp 的密度换算对应 mdpi 48 px、hdpi 72 px、xhdpi 96 px、xxhdpi 144 px、xxxhdpi 192 px；这不是要求所有启动器固定显示同一像素大小。[2]
- 官方自适应图标另有 108 × 108 dp 图层及 66 × 66 dp 关键内容安全区要求。[1] 当前资源仍是原有位图图标，本次仅修正现有图案的视觉占比，不宣称已完成前景/背景分层自适应图标、全密度 mipmap 或所有启动器适配。[3]
- 原 512 px 图标中，按 alpha ≥ 128 统计的主体边界为 `(68,71)-(441,444)`，宽度仅占约 73%。当前蓝叠桌面实测也明显偏小。因此需要修改的不是增加像素数，而是减少外围留白。
- 当前处理：从用户原始 2048 × 2048 PNG 中，按 alpha ≥ 128 取正方形边界 `(272,283)-(1765,1776)`；等比例缩放为 496 × 496，置于 512 × 512 透明画布中心，每侧保留 8 px 轮廓边距。仅移除外部多余留白/阴影，保留主体、颜色、比例与内侧立体边框；不修改页面、Manifest、应用名、后端或业务逻辑。
- 在同一蓝叠实例 `emulator-5564`（API 28、240 dpi）对桌面截图作相同区域、相同亮度阈值的近似测量：竞衡原图标约 73 × 72 px，修正后约 96 × 95 px，相邻肌衡图标约 99 × 99 px。该结果是本次启动器的可见像素测量，不等同于 Android 统一标准，也不保证其他设备逐像素一致。已人工查看改前/改后截图，主体完整、未见明显形变。
- 已生成 `dist/竞衡-1.0.0-图标尺寸修正-debug.apk`；大小 39,588,483 bytes；SHA-256：`89b2c3581f9b5ba116d609e728ed018069e973c2e12b9fe24b63948d6d7c8215`，已登记于 `dist/SHA256SUMS.txt`。包名及版本不变，旧 APK 均保留。
- 构建成功；Sport Lint 0 Error、0 Fatal、22 Warning，未增加图标填满方形轮廓警告；单元测试任务为 UP-TO-DATE，沿用前次 68 项通过结果，不描述为本次重新运行。图像占比与像素检查通过，签名及 zipalign 校验通过。
- 已核对新包与当前蓝叠已安装包的签名相同，使用 `adb install -r` 成功覆盖安装，未卸载或清除数据；随后读取设备 APK 的 SHA-256，与交付包一致。原同学签名的旧包仍不具备直接覆盖兼容性，参见第 8.8 节。当前只完成本蓝叠桌面验证，其他设备待验收。

官方资料：

[1] Android Developers — Adaptive icons：https://developer.android.com/develop/ui/compose/system/icon_design_adaptive

[2] Android Developers — Support different pixel densities：https://developer.android.com/training/multiscreen/screendensities

[3] Android Developers — Create app icons：https://developer.android.com/studio/write/create-app-icons

### 8.10 双页勋章调整

- 安装包：`dist/竞衡-1.0.0-双页勋章调整-debug.apk`；包名 `com.myobalance.duosport.preview`，versionCode 8、versionName 1.0.0 均不变。大小 40,598,644 bytes；SHA-256：`1a4bc2c36aff5a344e8483ded99d56e99a8dc40bdae518db1e6db67a702bf3b4`；已登记于 `dist/SHA256SUMS.txt`。保留之前的 APK，不覆盖历史文件。
- 实际运行 `assembleSportDebug testSportDebugUnitTest lintSportDebug` 成功；本轮重新执行的 Sport 单元测试 68 项全部通过，失败/错误/跳过为 0；Lint 0 Error、0 Fatal、22 Warning；签名及 zipalign 校验通过。
- 检查编译 APK：四图资源均存在、与原图字节一致，`three_days.png` 已替代 `twenty.png`，旧资源路径未留在 APK 中。
- 使用相同本机 Debug Key，已在当前蓝叠执行保留数据覆盖安装，并回读设备安装包 SHA-256，确认与交付包相同。恢复既有本机服务用于页面检查，未修改后端代码或账号。
- 已实际打开个人中心及「查看全部」详情页，通过 UI 层级分别断言四个标签顺序为「首次完成、3 天、7 天、社区勋章」，并查看两页真实截图确认四个新图案正常加载。未执行全量 connected Android tests；不将这次定向展示验收扩大描述为所有业务功能通过。

### 8.11 训练勋章解锁逻辑

- 范围：仅修改 Sport 前端的勋章计算和显示，不修改后端、接口、数据库结构、训练流程、原图文件、页面统计或其他功能。新增纯计算文件 `SportMedalRules.kt` 和 JVM 测试 `SportMedalRulesTest.kt`，两页共用 `GrowthMedalRow(state)`。
- **有效记录**：仅使用 `ownerId` 等于当前档案账号 ID、`source="ordinary"`、已完整完成计划（`SportReport.completed=true`）且已保存的训练报告；日志及显式动作模式必须为 ORDINARY。模拟/混合来源、部分完成、仅跳过、其他账号、未保存流程、非正时间戳及未来记录均不计入。同一报告 ID 去重。
- **首次完成**：至少存在一份有效记录即解锁；新账号或无有效记录时保持锁定。
- **3 天／7 天**：按有效报告保存时间在设备当前时区所属的自然日去重、排序，计算现有历史中的最长连续天数，分别达到 3／7 天解锁。同一天多次训练仅计一天；缺少一个自然日会打断该段连续记录，但之后断练不会收回已由历史连续记录达成的勋章。不按毫秒数除以 24 小时计算，避免跨午夜或夏令时误差。
- 不新增单独的获章持久化字段或服务器判奖接口。状态由当前可用历史报告重新计算；删除历史报告、清除数据或切换时区可能影响计算结果，本次不提供不可撤销或防篡改的服务端成就凭证。
- **社区勋章**：固定保留原图、标签和位置，仅作展示；不读取发帖、评论等数据判奖，不设置规则，不弹出解锁条件，也不使用「已解锁」状态描述。
- **锁定显示**：训练勋章未达标时图案灰度渲染、透明度 0.4、右下角显示锁标记；点击可查看对应条件。已解锁显示原彩色图案；两页的状态、标签和条件一致。`LocalImage` 仅新增默认值为 null 的可选颜色滤镜参数，其他调用的原显示行为不变。
- 验证：先运行测试观察实际断言失败，再实现计算；新增 17 项 JVM 测试，覆盖新账号、首次完成、连续 3／7 天、同日多次、断练、历史已达成、乱序及重复记录、账号隔离、模拟/部分记录排除、异常时间、时区和夏令时。本轮全量 Sport JVM 测试共 85 项全部通过，失败/错误/跳过均为 0；构建成功，Lint 0 Error、0 Fatal、22 Warning。
- 已在当前蓝叠实际检查个人中心和详情页：现有账号的首次完成为已解锁，3 天和 7 天为未解锁，社区为普通展示；两页状态一致。实际点击 3 天／7 天勋章验证条件弹窗，并确认社区勋章不弹出规则。验证未创建虚假训练历史或修改账号数据；未执行全量 connected Android tests。
- 安装包：`dist/竞衡-1.0.0-勋章解锁-debug.apk`；包名及 versionCode 8／versionName 1.0.0 不变。大小 40,598,644 bytes；SHA-256：`07d3868f0de05b0825614af8c14db0d53bf7d76ebf9a07639ef23e2589d948cb`；已登记于 `dist/SHA256SUMS.txt`。签名和 zipalign 校验通过，已用相同本机调试签名保留数据覆盖安装，并回读设备安装包摘要确认一致。历史 APK 保留。

### 8.12 Agent 对话页面

- 范围：仅修改 `SportModernApp.kt` 内的 Agent 页面及其专用展示/校验辅助函数，另增加该页面的 JVM 和设备 UI 测试；其他页面、底部导航、素材、勋章规则、`SportCloud.kt`、后端 22 个文件及接口均不变。
- `AgentPage` 保留原会话加载行为，委托给可独立测试的 `AgentConversationScreen`；发送、重试、放弃和清除错误仍回调现有 `SportCloudModel`，不新增请求、模型或聊天存储实现。
- 视觉按用户参考图调整为大标题、圆头像助手卡片、右侧状态点、时间分隔、带头像的左侧浅色回复气泡、右侧深绿用户气泡、描边快捷提问及白色圆角输入栏。复用现有头像素材和底部导航，不绘制参考图中的手机外框或虚构系统状态栏。
- 聊天内容仅渲染真实 `state.messages` 和已有 `pendingAgent`。空会话保留一条界面欢迎语，不插入参考图中的示例用户问题、示例模型回答或伪造历史。时间由消息时间戳转换为设备时区的「今天／昨天／月日 + 时分」；空值或非法值回退当前时间，不写死参考图的 09:41。
- 状态卡以登录、忙碌及错误状态为依据；正常文案使用「已登录 · 随时陪你训练」，不把登录成功或绿色状态点当作模型服务可用证明。调用中的提示与真实模型最终回答分开。
- 消息区采用可滚动的 LazyColumn，新消息/待确认状态变化时滚动到底部；输入栏与消息区分离，预留原底部导航区域，支持最多 4 行输入、4000 字符及键盘发送动作。键盘避让与视觉布局仍需用户在设备验收，不因编译通过而宣称完全适配。
- 「看看动作示范」「先聊聊训练计划」仅填入输入框，不自动发送、不跳转到其他页面或直接播放动作。显式发送时沿用原聊天回调；忙碌、会话恢复或存在未确认请求时禁止新发送。未登录时跳转登录且保留草稿；未确认问题继续可见，可用原请求重试或明确放弃，避免拒绝发送时清空新输入。
- 新增 `AgentPagePresentationTest.kt` 的 9 项 JVM 测试，覆盖发送条件及真实时间显示，先确认断言失败再完成实现。本轮全量 Sport JVM 测试 94 项全部通过，失败/错误/跳过均为 0；生产 APK 和 AndroidTest APK 编译成功；Lint 0 Error、0 Fatal、22 Warning。
- 新增 `AgentPageLayoutTest.kt` 的 7 项设备测试，使用仅存在于测试内存中的合成状态，不写入账号或聊天数据库。由于安装测试包时蓝叠多次退出，Windows 记录 `HD-Player.exe` 原生崩溃，设备测试未成功执行，**不记为通过**。尚未完成本次真实页面视觉、键盘及长列表设备验收；也未实测模型推理，不把前端改版当作 DeepSeek 接通证明。
- 用户已决定自行安装检查，已停止继续排查蓝叠环境；未自动卸载或清除原 App 数据。此前为诊断测试安装问题新增的测试包元数据临时变更已撤回，不扩大生产代码范围。
- 交付包：`dist/竞衡-1.0.0-Agent页面改版-debug.apk`；包名 `com.myobalance.duosport.preview`，versionCode 8、versionName 1.0.0 不变；大小 40,598,644 bytes；SHA-256：`5da60016fa821a49f1ac5713e95de440a41cfb190d98aa6df955e9ed0752b5d2`。APK 完整性、签名、zipalign、包名/版本及新页面代码入包检查通过；摘要已登记于 `dist/SHA256SUMS.txt`，旧 APK 保留。
- 本包仍使用本机调试签名，可覆盖同一本机签名版本；与原同学调试签名不同的旧包不具备直接覆盖兼容性。不得为解决签名或图标缓存问题自动卸载、清除数据。

### 8.13 Agent 欢迎页与会话页双态展示

- 范围：仅修改 `SportModernApp.kt` 的 Agent 区域、`AgentPagePresentationTest.kt`、`AgentPageLayoutTest.kt`；其他页面、共用素材、底部导航、`SportCloud.kt`、后端 23 个源码/测试文件、官方 API 启动脚本与模型配置不变。已以文件指纹及 Agent 区域前后缀对比核对范围；原 `AgentChatMessage` 气泡渲染函数保持不变。
- 新增纯展示判断 `agentShowsWelcome(state)`：仅在没有消息、没有待确认请求且没有选中会话时显示欢迎页。已有历史直接沿用原会话界面，不清空历史、不自动创建新会话；已选中会话的加载阶段不回退为欢迎页。
- 欢迎页参考本轮图片：使用现有头像素材，显示较大的圆角方形头像及助手卡片、无头像的欢迎语气泡、三个纵向满宽描边问题「今天适合练什么？」「肩颈紧张怎么放松？」「帮我调整本周计划」，隐藏会话时间分隔与原会话快捷问题。输入框空白时显示首个问题作为占位提示，实际草稿仍为空。
- 点击问题仅填入草稿；必须点击发送或键盘发送才调用原发送回调。没有新增请求、示例历史、自动发送或付费模型调用。状态文案仍按真实登录、加载和错误状态显示，不因参考图写着「在线」就硬编码服务永远可用。
- 第一次发送进入现有消息/待确认状态后立即切换到原会话布局，不等模型回复；原左右气泡、圆头像、时间分隔、快捷问题、思考提示、失败重试与放弃、输入限制和草稿处理保持原流程。失败且仍有待确认问题时不会误回欢迎页。
- 新增 5 项 JVM 展示判断测试，先通过实际断言确认欢迎态缺失的 RED，再完成实现；本轮全量 Sport JVM 测试 99 项通过，0 失败、0 错误、0 跳过。正式 APK、AndroidTest APK 编译成功；Lint 0 Error、0 Fatal、22 Warning、2 Information。
- 更新欢迎页设备测试并新增首次发送切换、历史加载不回退测试，设备测试类现有 9 项，**本轮仅编译，未在设备执行，不记为通过**。遵从用户自行验收偏好，未重试蓝叠测试包安装、未清除 App 数据或更改设备设置；欢迎页视觉、键盘和完整发送交互待用户安装检查。
- 交付：`dist/竞衡-1.0.0-Agent双态界面-debug.apk`；包名 `com.myobalance.duosport.preview`、versionCode 8、versionName 1.0.0 不变。APK 完整性、签名一致性、zipalign、包信息及新展示分支入包检查通过；大小 40,598,644 bytes，SHA-256：`b4fc2aedbdec7ba50b9c6f38c7678755539f7913c243e920874d93983d3101ef`；摘要已登记 `dist/SHA256SUMS.txt`，旧包保留。
- 本轮未改动或重启模型服务；交付前本机后端健康检查返回 HTTP 200、数据库 ready、模型 `deepseek-flash`。该检查只记录运行状态，真实推理验收沿用第 15.6 节已有证据，不虚构本轮新的生成测试。

### 8.14 个人中心设备连接入口与独立连接页

- 问题与修正：正式 `ModernPreviewApp` 的个人中心「设备连接」卡片原先只调用 `loadDevices()` 扫描，没有设备页面路由。现将该卡片改为 `openDevice` 导航回调并注册 `device` 路由；点击后进入设备连接页，不立即扫描、配对、发送命令或创建训练。页内返回按钮及系统返回回到个人中心。
- 最小改动边界：现有 `SportModernApp.kt` 仅修改个人中心入口、路由及测试标记；新增 Sport 专用 `SportDevicePage.kt`、`SportDevicePageTest.kt`、`SportDevicePageLayoutTest.kt`。其他页面、Agent 页、`SportCloud.kt`、共享设备层及 Rehab 不改；已核对后端 23 个文件、共享 main 层 13 个文件不变，并对原 UI 文件进行精确替换范围校验。后端接口、模型接入、设备协议和训练业务不在本轮修改范围。
- 设备页按参考图划分「蓝牙／Wi-Fi／遥控器」三个标签，使用现有设备状态与操作能力。未复制图片中的手机外壳、假时间、示例设备或虚构信号强度；蓝牙开启状态不凭空断言。
- 蓝牙：点击「重新扫描」才调用原 `loadDevices()` 权限与扫描入口，列表只显示实际读取/发现的 `state.paired`；名称、地址、配对标记来自现有数据，连接调用 `DeviceModel.connect(address)`。空列表明确提示未发现设备，并提供系统蓝牙设置入口；保留断开/取消连接能力。
- Wi-Fi：地址与端口分开输入，校验 IPv4 和 1–65535 端口后再连接；默认沿用现有 HTTP 连接实现的 `192.168.4.1:80`，不是照参考图强行设置 8080。端口可改为 8080 等有效值，默认 80 不附加后缀，其他端口组合为 `IP:port` 传给原 `DeviceModel.connectWifi()`。明确区分设备热点地址与 App 后端地址，并提供系统 Wi-Fi 设置入口。
- 遥控器：直接复用已有 `RemotePad`、板上页面反馈、`goMenu()` / `goTo()` 与命令流程；未连接时原遥控按钮保持禁用。「去连接」只切换到蓝牙标签，不自动连接。连接方式互斥、进后台断开、固件无可靠命令回执及不自动生成训练报告等原边界不变。
- 测试：新增 6 项 JVM 测试覆盖默认/自定义端口、空白处理、非法 IP/端口及端口边界；先确认占位实现的 4 项真实断言失败，再完成实现。本轮全量 Sport JVM 测试 **105 项通过**，0 失败、0 错误、0 跳过；正式 APK、AndroidTest APK 编译通过；Lint 0 Error、0 Fatal、22 Warning、2 Information。
- 新增 5 项设备 UI 测试，覆盖个人中心入口回调、进入页面不自动扫描、Wi-Fi 输入限制、未连接遥控禁用及返回回调；本轮**只编译、未在设备执行，不记为通过**。遵从用户自行验收偏好，未安装测试包、未清除数据或扩大排查蓝叠环境；实际页面点击、系统权限与真实硬件收发仍需分别验收。
- 新 APK：`dist/竞衡-1.0.0-设备连接页-debug.apk`；包名 `com.myobalance.duosport.preview`、versionCode 8、versionName 1.0.0 不变。APK 完整性、相同本机调试签名、zipalign、包信息及新页面入包检查通过；大小 40,598,644 bytes，SHA-256：`17eca53335232a5c584683132f282d51d2c55bf2823a1358d0168b4b66c2e507`；已登记 `dist/SHA256SUMS.txt`，旧包保留。本轮源码与文档已经更新，但此前的源码交付 ZIP 是历史快照，不自动包含本次修复。

### 8.15 固件 1.5.0 BLE / Wi-Fi 连接控制适配（构建通过，实物待验）

- 依据用户提供的 `DuoSport-1.5.0-OLED-源码与固件.zip`，压缩包 SHA-256：`42618186beb8cff45dab5a522fa755388d076eb7d0cd4f64d01f9a7de8f8ef2f`。已逐项核对清单中的 4 个 BIN 与 21 个源码/配置摘要，25 项一致；这是文件一致性证明，不是实物已烧录证明。固件原包、二进制与算法均不修改、不刷写。
- 用户明确选择 **BLE 和 Wi-Fi**。Sport 蓝牙入口改为 BLE 扫描/连接，不再把 BLE 设备交给旧 RFCOMM/SPP；旧 SPP 实现保留给历史入口/其他 flavor，不作为本轮 Sport 主连接方式。固件的 BLE、SPP、Wi-Fi 无线栈三选一并保存后重启，不支持同时连接。
- 固件协议核对：BLE 服务 UUID `6e400001-b5a3-f393-e0a9-e50e24dcca9e`，RX=`6e400002-b5a3-f393-e0a9-e50e24dcca9e`（Write）、TX=`6e400003-b5a3-f393-e0a9-e50e24dcca9e`（Notify）、INFO=`6e400004-b5a3-f393-e0a9-e50e24dcca9e`（Read）；必须完成 TX 的 CCCD 订阅，通知分片需按换行重组，不能一次通知当一条协议行。BLE 名称 `DuoSport-后缀`，Wi-Fi 热点同样带设备后缀；Wi-Fi 默认 `192.168.4.1:80`，保留 `/state` 快照与单字符 `/cmd`，本轮不扩展原始数据流采集。
- 控制适配：1.5.0 使用全局 `i` 回菜单，等待本次连接的新菜单反馈后再发送 `1/2/3` 进入连接/心电/运动。连接页内 `1/2/3` 是选择 SPP/Wi-Fi/BLE，`y` 应用，`5` 返回；不能混淆两种上下文。模式切换串行执行，确认期间禁用其他遥控按钮，换连接、断线或收到命令拒绝后停止旧任务，不自动重发不确定的控制命令。Sport 遥控不提供切到 SPP 的按钮；保留的共享旧入口可继续使用 SPP。校准重试只认当前失败阶段，不能凭历史「校准失败」通知在其他页面发 `n`。
- 只增加连接状态/身份/回执/校准有效性的必要边界：区分 BLE 建链、订阅、身份确认、命令 ACK 与实际页面反馈；按 boot/epoch 防止旧会话污染。旧 `CAL` 不能被当作 1.5.0 新 `C` 的有效性证明；不启用真实训练、不新增评分/CCI、不把 F/E 显示包装成完整双路原始采样。
- Wi-Fi 回调与新鲜度：连接请求开始前固定 token/host；入队 POST 就作废在途旧 GET，pending 清空且 POST 结束后开始的新 GET 才可确认页面。400/409/网络不确定结果进入控制失效计数，停止后续导航，不自动重发。`/state` 依旧是有损快照，不是完整采样流。有效 C 按完整行去重，同一会话连续轮询不会每 200ms 触发一次 `reset()` 清曲线；撤销有效性或出现新 C 后按规则重新处理。
- 复审修正：多步导航期间，模型层拒绝原始按键插入，避免仅禁用 UI 仍被旧点击回调绕过；boot 更换/启动 Banner 作废等待中的旧事务，但不误推进驱动的共享连接代次。实体按键回菜单/连接页也会清除旧样本与校准有效性；心电页连续轮询保留自己的 E 波形。校准重试同时在 UI 和模型检查当前失败阶段。
- 末轮复审补充：模式切换时记录已作废的校准 epoch，并在等待页面边界时丢弃/记住在途 C；旧同 epoch 的 C 在回菜单后也不能恢复有效性。新运动会话的更高 epoch C 可正常接受，boot/连接改变时另建屏障，不能仅清空 `protocolEpoch` 让旧 C 穿过。新增 3 项可执行回归覆盖已知/未知旧 epoch、实体返回菜单、重新校准和重连边界。Wi-Fi 标签现直接显示真实连接状态、当前通道与 `state.message`，连接开始也写入进行中提示，失败原因不再只能切到蓝牙页查看；新增反馈文本 JVM 测试及仅编译的页面仪器测试。
- BLE 当前边界：依赖固件订阅时的 DEVICE 通知确认身份；未主动读 INFO 或发自动查询命令，未主动请求更大 MTU，按默认 ATT 分片组帧。缺身份时保持遥控禁用；校准期间若暂无页面/模式帧会提示查看设备屏幕，不因超时盲发第二套切换命令。这不是 GATT/实物已验收的声明。
- 范围与最终验证（2026-11-18）：仅 Android 连接/控制与相关测试、开发文档及 APK 清单变动；23 个后端基线文件摘要均未变，其他既有训练、Agent、评分与配置文件未变。实际完整 Gradle 重建通过：Sport APK、Sport 仪器测试 APK、Rehab APK；Sport JVM **170 项通过**，Rehab JVM **107 项通过**，均 0 失败/错误/跳过。控制守卫/校准屏障 13 项、BLE 状态机、协议和 Wi-Fi 回归均包含在全量单测中，控制新增边界和 Wi-Fi 反馈另有实际 RED→GREEN 记录。Lint 两 flavor 均 0 Error / 0 Fatal；Sport 23 Warning / 2 Information，Rehab 72 Warning，包含 BLE 定时调度 API 建议，未借此升级无关依赖。仪器测试仅编译，**未执行，也未验证真实硬件、GATT 收发或板端模式切换**；不修改/刷写固件，不启用真实训练或报告闭环。
- 最终验收 APK：`dist/竞衡-1.0.0-BLE-WiFi固件适配-验收-debug.apk`，包名 `com.myobalance.duosport.preview`、versionCode 8、versionName 1.0.0；ZIP CRC、签名验证、与上一设备页 APK 的调试证书一致性、zipalign、包信息及 BLE/快照/校准屏障/连接反馈入包检查均通过。大小 **40,598,644 bytes**，SHA-256：`5718ad01e8f9acb6f42f93e0cc9d8fb5f43f72c3336cbf256498b1daf7c970ba`；已追加 `dist/SHA256SUMS.txt`，旧 APK 保留，未替用户安装。本轮较早的 `BLE-WiFi固件适配-debug.apk`（摘要 `d08ab45b…`）是中间验证包，不作为最终验收包；此前源码交付 ZIP 仍是历史快照，不自动包含本轮改动。

#### 运行数据流与生命周期

```text
BLE 通知／SPP 文本帧／Wi-Fi /state 最新快照
  → DuoProtocol / WifiSnapshotDecoder → DeviceModel 时间戳及连接代次屏障
  → DeviceSample 直接回调（不从最近 120 点曲线反推整次训练）
  → SportModel.captureEmg → SportEmgCollector
  → SportFlow.emg → 原有检查点／用户操作持久化
  → SportRules.report → SportReport.emg
  → SportCodec + SportEmgCodec → SharedPreferences／/v1/sport/state
  → 按本次保存返回的 report.id 与 owner 选择报告 → SportCompletionPage
```

- `ModernPreviewApp` 绑定设备和训练模型；订阅由 `SportModel` 管理并在清理时移除，不因完成页重组重复订阅，也不重放连接前缓存帧。
- 正式 Modern 入口调用 Sport 专用 `SportTrainingLifecycle`：复用 `PauseOnBackground` 在后台调用 `model.background()`；根路由离开 `training` 时也暂停未结束会话并断开采集连续性，不等待旧画面退场动画结束。重新打开训练页只展示已有会话，不自动恢复；继续采集须点击原有“继续”按钮。保存后 `flow=null`，离页不会重复生成报告。
- 仅当前训练 `ACTIVE`、未暂停、非 DEMO 流程时纳入观察。热身、休息、暂停和总结不采集；重连、boot/epoch/校准变化、切组、切动作、暂停、后台断开及恢复均阻断接收时间连续性，不拼接跨段时长。
- `receivedAtMs` 来自 Android 单调接收时钟；`durationMs` 累计同一上下文内相邻接收间隔，超过 1000ms 不插值并记间断。设备 uint32 时间戳仅按原值保留，不冒充毫秒或采样率。接收观察时长不是肌肉激活时间、原始积分区间或完整训练时长。
- 每个 F 事件更新有界在线摘要，不每帧写磁盘／上传。原有约 5 秒检查点和用户操作保存摘要；断流边界保存当前摘要。异常杀进程仍可能丢失最后一个检查点后的少量记录，不能宣称无损。
- `observedFrames` 是收到并纳入当前训练观察的 F 数量；`validFrames` 还要求来源被确认是 `adc`、非模拟、设备参考校准有效、通道数量已知和字段质量条件满足，但仍不证明 RMS、μV 或动作识别有效。
- BLE/SPP 若只有身份、校准和 F，未获得可确认的 source 字段，则记录来源 `unknown`，不擅自推断为 `adc`。Wi-Fi 是约 200ms 轮询前等待加请求耗时的最新快照，可能跳过板端帧，快照去重不能恢复遗漏数据。
- Wi-Fi modern `/state` 未提供 `configuredChannels` 时，`Packet.Identity.channels` 保持 null，报告不能补成“双通道”或因此增加可用帧。DEVICE 文本协议仍严格只接受 `1` 或 `2`，没有放宽线协议。
- 每报告最多观察 1,000,000 帧；到上限标记 `truncated`，不继续无界增长。只保存摘要和最后一个 F 观察上下文，**不保存全量原始波形**。新训练、明确放弃及保存成功后隔离采集器，不能串入下一份报告。

#### 报告字段与兼容

`SportFlow.emg` / `SportReport.emg` 为默认 null 的 `SportEmgReport`，与原 `report.source=ordinary/demo/mixed` 分开：前者记录设备观察来源，后者仍表示手工／演示训练流程。

| 字段 | 含义 |
|---|---|
| `version` | 当前采集摘要契约 1 |
| `source` | `unknown / adc / demo / mixed`，不以连接成功代替真实来源 |
| `transport` | `none / ble / wifi_snapshot / spp / mixed` |
| `firmware`, `configuredChannels` | 设备版本及已确认通道数，可空 |
| `observedFrames`, `validFrames` | 观察帧数和满足设备字段条件的帧数；无效数可由二者相减获得 |
| `durationMs`, `gaps`, `interruptions`, `truncated` | 接收观察时长、检测到的间断、连续性边界和上限截断标记 |
| `lastFrame` | F 原字段 `timestamp/status/quality/target/watch/ratio/event`，另含 `movement/set/bootId/epoch/source/calibrated/simulated`；无可序列化帧则 null，不以零补缺值 |
| `metrics` | 固定七个键，每项 `{value: number|null, reason: string|null}` |

- `SportCodec` 根 schema 仍写 4／读 2–4；报告无 `emg` 或 null 不清空历史记录。pending flow 同样保留可选摘要，恢复时不延续进程重启前的接收时钟连续性。
- 服务端仍通过 `sport_states.state_json` 保存整份快照，**不是新增或启用独立 `sport_reports` 采集表**。不新增 HTTP 路由；`openapi.yaml` 的 `SportReport` 增加可选 nullable `emg`。
- 新增对象采用严格字段白名单、枚举、有限数值、计数关系、报告内动作／组引用和缺失原因校验；不收紧旧报告无关字段。无值必须提供原因，有值不得同时带缺失原因。非空分析值只作为客户端报告字段保存，服务端结构校验不是算法重算或真实硬件准确性证明。
- **旧客户端回写保护**：同 owner、同 report.id 的已存 `emg`，在后续 PUT 省略该字段或传 null 时保留；null 不是清除指令。显式合法对象可替换，非法对象不能被 fallback 掩盖；删除整份报告仍按原快照行为。合并在有效状态幂等比较前完成，不能按数组位置或跨 owner 合并。
- 同一快照内报告 `id` 必须唯一；重复 ID 在 EMG 继承前拒绝，避免 Map 的后项覆盖前项。OpenAPI 明确这是按字段的服务端约束，不能用 `uniqueItems` 冒充按 id 去重；拒绝请求后原快照不变。
- 云端／Android 仍受整份请求／响应约 512 KiB 及现有快照节点／深度限制；摘要不是无限容量的波形存储方案。新后端源码需单独部署，不能把本机修改宣称为已更新腾讯云。

#### 七项指标传值及缺失原因

| 完成页指标 | 报告路径 | 当前 F 观察采集器为什么不计算 |
|---|---|---|
| 反应比值 | `emg.metrics.ratio` | 未确认左右 RMS 及统一尺度，不能用设备 ratio 替代 |
| 左右差值 | `emg.metrics.difference` | 没有左右通道对应关系与同窗 RMS |
| 相对变化趋势 | `emg.metrics.trend` | 没有同条件、同处理方法的前后片段 |
| RMS 相对变化 | `emg.metrics.rms` | F 字段未获证实为 RMS，也没有有效初始 RMS 基准 |
| 左右不对称百分比 | `emg.metrics.asymmetry` | 目标／观察肌不等于左／右肌 |
| 共激活指数 | `emg.metrics.coactivation` | 未确定主动／拮抗肌及归一化和算法版本 |
| iEMG 累计肌电活动 | `emg.metrics.iemg` | 没有已标定幅度、明确时间单位及完整有效积分区间 |

- 当前采集器为这七项产生 **null＋具体 reason**，不编造效果分数／医学阈值。保留数值传值、保存及展示契约是为之后经核验的分析模块接入，不表示本版已具备上述分析算法。
- reason 固定为 `no_samples`、`simulated`、`invalid_signal`、`channel_roles_unknown`、`rms_unavailable`、`raw_emg_required`、`comparison_unavailable`、`capture_limit`、`mixed_context`、`unit_unknown`；完成页对应显示中文原因，问号说明最后一节附本次状态。
- 完成页从所选已保存报告取值，不读当前设备的最新快照。没有分析值保持“—／待对比”；若已有合法且满足来源／通道／校准条件的报告分析值则传入对应卡片，非有限数值、模拟、未知来源、单通道或截断不能冒充可用结果。
- 页底显示实际保存的观察帧数、可用帧数、接收观察秒数、传输／来源和间断信息，明确“非原始波形记录，未证明 μV 标定”。原时长向上取整和完成组数／计划组数的完成度口径不变。

#### 采集摘要与序列化的共同边界

- 采集器、Android JSON 适配器及后端必须使用相同的可保存 F 字段范围：`timestamp` 为 uint32；`target/watch` 可空，非空时为有限数且在 `0..4294967295`；`ratio` 可空，非空时在 `0..1e12`。这些是存储契约的结构上限，**不是传感器量程、单位标定或医学阈值**，超界值不得截成边界后冒充原值。
- `status/quality/event` 分别最多 32/32/120 个可打印 ASCII 字符；允许空事件。解析器收到的过长事件或非法字段仍可计入观察总数，但不能覆盖最后一个可保存帧、不能增加可用帧数，避免在暂停／保存时毒化整个本机训练存储。
- 单帧 `source` 只能是 `unknown/adc/demo`；`mixed` 仅表示报告累计来源混合，不是合法单帧来源。非法通道数不进入报告；未知通道不补成双通道。
- 摘要标记 `truncated` 后，后续收帧、断段与恢复均不能再改变已冻结的计数和接收时长；恢复未截断摘要仍记录一次有界连续性断点。
- 恢复 pending 训练时，只保留最后保存的 boot/epoch/source/参考校准状态等身份线索，不恢复进程重启前的接收时钟或序号。恢复后第一帧若改变设备／参考代次等上下文，标为 `mixed_context`，不能因为重启而丢失这一事实。
- `SportCodec` 对报告及 pending flow 的 EMG 读写均传入该报告的计划快照，检查 `lastFrame.movement` 与 `set` 是否属于对应 dose；完成页复用相同引用规则。脱离计划的帧、无实际传输来源的分析值不能显示成检测结果。缺失或 null 的旧 `emg` 继续兼容。

## 9. Rehab 前端设计（这一部分还未完成）

Rehab 与 Sport 共用设备层，但有独立状态、门户和资源。在线身份包括 `PATIENT`、`DOCTOR`、`ADMIN`。

### 9.1 门户客户端

`PortalApi.kt`

- `request(path, method, body)`：带 Bearer Token 的 JSON 请求；
- `paged(path, field, maxPages=100, maxItems=20000)`：消费全部 `next_cursor`，按 ID 去重，检测游标循环，并施加 100 页/20000 条硬上限；
- `PortalVault`：使用 Android Keystore 保存 Token。

`PortalModel.kt`

- `configure()`、`login()`、`logout()`：端点和会话管理；
- `patients()`、`selectPatient()`：加载患者列表；详情中的 profile、prescription、sessions、advice 并行请求；
- `saveProfile()`、`savePrescription()`、`review()`、`adminChange()`：均发送当前 `expected_version`；
- `saveAdvice()`：使用幂等键保存建议；
- `aiDraft()`：创建草稿后重新分页加载 advice，避免丢弃服务端结果；
- `admin()`：分页读取管理列表；
- generation/request fence 防止旧请求覆盖新会话或新选择。

### 9.2 Rehab 本机训练

`RehabRules` 管理准备、疼痛记录、贴片检查、演示校准、分阶段训练、暂停、跳过和结束。`RehabModel` 负责方案、流程、报告、复核、检查点和语言/长辈模式。

`ReportExport` 生成 CSV/PDF：

- CSV 单元格对 `= + - @` 前缀加单引号，防止公式注入；
- 导出文件位于缓存 `exports`，经 FileProvider 分享；
- PDF 只投影显式报告字段，不导出 Token 或内部数据库列。

## 10. HTTP 契约

### 10.1 通用约定

- Base URL：本地默认 `http://127.0.0.1:18765`；模拟器访问宿主使用 `http://10.0.2.2:18765`。
- 除健康检查和登录外，均发送 `Authorization: Bearer <opaque-token>`。
- 写请求必须使用 `Content-Type: application/json`。
- 客户端可发送 `X-Request-ID`（8–128 位字母、数字、点、下划线或连字符）；服务端始终在响应头和 JSON `request_id` 返回关联 ID。
- 成功响应和错误响应均为显式 JSON DTO；错误结构为 `{"error":"code","request_id":"..."}`，可选 `details`。
- 列表分页结构固定为：

```json
{
  "page": {
    "limit": 50,
    "has_more": true,
    "next_cursor": "opaque-or-null"
  }
}
```

- 对明确要求乐观锁的档案、Sport 快照、复核及管理状态端点，`expected_version` 缺失返回 428，版本冲突返回 409；这些端点的相同内容重试返回 `replayed=true` 且不递增版本。处方端点同时兼容旧客户端的 `expected_updated_at`，当前 Android 会同时发送时间戳和版本。
- `Idempotency-Key` 或客户端请求 ID 复用但请求内容不同，返回 409。

### 10.2 端点总表

下表覆盖 OpenAPI 中 23 个路径、28 个 HTTP 操作。字段的完整类型、可空性、枚举和示例以 `backend/api-service/openapi.yaml` 为准。

| 方法与路径 | 身份/归属 | 请求 | 主要响应 |
|---|---|---|---|
| `GET /v1/health/live` | 公开 | 无 | 进程状态、服务版本 |
| `GET /v1/health` | 公开 | 无 | 数据库、迁移版本、Agent 配置摘要 |
| `GET /v1/health/ready` | 公开 | 无 | readiness；数据库不可用返回 503 |
| `POST /v1/login` | 公开 | `username`、`password` | `token`、`expiresAt`、`user`；失败登录限流 |
| `POST /v1/local-demo/session` | 演示专用、默认关闭 | 空 JSON `{}`；服务端须配置 `SPORT_LOCAL_DEMO_USER_ID`，请求源须为回环地址 | 为指定 active Sport 用户签发临时登录 Token；未启用返回 404，非回环返回 403；不属于公网 `openapi.yaml` 契约 |
| `GET /v1/me` | 任意有效 Token | 无 | 服务端确认的 `user{id,name,role}` |
| `POST /v1/logout` | 任意有效 Token | `{}` | 撤销当前 Token，返回 `ok` |
| `GET /v1/sport/profile` | `athlete`/`patient` 本人 | 无 | `profile` 或 `null` |
| `PUT /v1/sport/profile` | `athlete`/`patient` 本人 | `SportProfileInput` + `expected_version` | `profile`、可选 `replayed` |
| `GET /v1/sport/state` | `athlete`/`patient` 本人 | 无 | `snapshot` 或 `null` |
| `PUT /v1/sport/state` | `athlete`/`patient`，快照 owner 必须等于本人 | `expected_version`、`state` | `snapshot`、可选 `replayed` |
| `GET /v1/agent/conversations` | `athlete`/`patient` 本人 | `limit<=50`、`cursor` | 会话数组、`page` |
| `GET /v1/agent/conversations/{conversationId}` | 会话 owner | `limit<=100`、`cursor` | 会话、消息数组、`page` |
| `POST /v1/agent/chat` | `athlete`/`patient` 本人 | `client_message_id`、`message`、可选 `conversation_id` | 201 新回复；200 幂等重放；会话与 assistant 消息 |
| `GET /v1/patients` | 患者本人或医生 | `limit<=200`、`cursor` | 本人或医生已分配患者 |
| `GET /v1/patients/{patientId}` | 患者本人/已分配医生 | 无 | profile 兼容别名 |
| `GET /v1/patients/{patientId}/profile` | 患者本人/已分配医生 | 无 | 患者档案 |
| `PUT /v1/patients/{patientId}/profile` | 已分配医生 | 档案字段 + `expected_version` | `ok`、`profile`、`replayed` |
| `GET /v1/patients/{patientId}/prescription` | 患者本人/已分配医生 | 无 | `prescription` 或 `null` |
| `PUT /v1/patients/{patientId}/prescription` | 已分配医生 | 处方、timeline、可选 `expected_updated_at`/`expected_version`；当前 Android 两者均发送 | `ok`、`prescription`；冲突返回 409 |
| `GET /v1/patients/{patientId}/sessions` | 患者本人/已分配医生 | `limit<=200`、`cursor` | 会话摘要数组、`page` |
| `GET /v1/patients/{patientId}/advice` | 患者本人/已分配医生 | `limit<=100`、`cursor` | 医生可见 draft+approved；患者仅 approved |
| `POST /v1/patients/{patientId}/advice` | 已分配医生 | `content`、`status`、可选 `session_id`；幂等键 | `advice`、`replayed` |
| `POST /v1/patients/{patientId}/advice-draft` | 已分配医生 | 可选 `session_id`、`client_request_id`、`instructions` | 本地模型生成的 draft；患者不可见 |
| `GET /v1/sessions/{sessionId}` | 患者本人/已分配医生 | 无 | session、归档计数、review |
| `PUT /v1/sessions/{sessionId}/review` | 已分配医生 | `content`、`status`、`expected_version` | `review`、`replayed` |
| `GET /v1/admin/{kind}` | `admin` | kind=`accounts/devices/tasks/audit`、`limit<=200`、`cursor` | 显式投影的管理 item 与 `page` |
| `PATCH /v1/admin/accounts` | `admin` | `id`、`status`、`expected_version` | 状态、版本、`replayed`；不能停用自己 |
| `PATCH /v1/admin/tasks` | `admin` | `id`、`pending/done`、`expected_version` | 状态、版本、`replayed` |

### 10.3 核心 DTO

#### SportProfileInput

| 字段 | 类型/约束 | 可空 |
|---|---|---|
| `name` | string，1–30 | 否 |
| `level` | `入门/新手/规律训练/进阶` | 否 |
| `goal` | string，1–100 | 否 |
| `scene` | `居家/健身房` | 否 |
| `minutes` | `15/30/45/60` | 否 |
| `age` | integer，1–120 | 是 |
| `height` | number，50–250 | 是 |
| `weight` | number，10–350 | 是 |
| `sex` | `male/female` | 是 |
| `available_equipment` | 去重 string 数组，最多 50 | 是 |
| `expected_version` | integer，首次 0 | 否（写请求） |

#### SportState

- `schema`：当前客户端写 4，服务端接受 2–4；
- `profile.id` 必须等于 Token 用户 ID；
- 根对象只接受白名单字段；
- 最大深度 12、最大节点 20000、单字符串最大 10000、一般数组最大 2000；
- 训练草稿最多 100，报告最多 500，饮食最多 1000，审计最多 200；
- movement、dose、report、mode、日志和 owner 均再次做服务端验证。
- report 可选 `emg` 契约、缺失值语义和旧客户端字段保护见第 8.17 节；不在 state 根部增加采集字段，不改变 schema 4 或既有 HTTP 包装。

#### AgentChat

- `client_message_id`：8–80 位，字符集 `[A-Za-z0-9._:-]`，不能以 `:assistant` 结尾；
- `message`：1–20000 字符；服务实际还受 `AGENT_MAX_INPUT_CHARS` 限制，默认 4000；
- `conversation_id`：可空；提供时必须属于当前账号；
- 响应不包含思考链，只返回最终 `content`、模型名、时间和安全使用统计。

## 11. 后端模块与函数

### 11.1 `config.mjs`

| 函数 | 说明 |
|---|---|
| `loadConfig(env,{requireDatabase})` | 一次性读取并校验主机、端口、SQLite、Token、限流、DeepSeek 与 Agent 配置；服务启动默认要求显式数据库路径 |
| `publicConfig(config)` | 生成可用于健康响应和日志的安全配置摘要，明确排除 API Key 与数据库路径 |

内部 `text`、`integer`、`boolean`、`host`、`url` 统一完成类型和范围校验；远程 DeepSeek 地址只有在 `DEEPSEEK_ALLOW_REMOTE=true` 时可用。

### 11.2 `auth.mjs`

| 函数 | 说明 |
|---|---|
| `sha256(value)` | 生成 Token/请求数据使用的 SHA-256 十六进制摘要 |
| `publicUser(row)` | 只投影 `id/name/role`，不暴露凭据或内部账号字段 |
| `provision(db,input)` | 校验 ID/角色/账号，使用随机 salt + scrypt 保存凭据，事务创建账号资料 |
| `verifyPassword(password,row)` | scrypt 后使用恒定时间比较摘要 |
| `issueToken()` | 生成随机不透明 Token，同时提供仅用于存储的 SHA-256 摘要 |
| `bearerToken(req)` | 严格解析单一 Bearer 头 |
| `authenticate(db,req)` | 校验 Token、过期时间和账号 active 状态 |
| `scopePatient(db,user,patientId)` | 患者只能本人；医生必须存在服务端 assignment |
| `canUseSport(user)` | 仅允许 `athlete` 或 `patient` |

### 11.3 `validation.mjs`

`fail` 生成稳定的服务错误；`requireRole` 校验服务端身份；`plainObject`/`exactKeys` 拒绝非对象和未知字段；`string`、`integer`、`finiteNumber`、`booleanValue`、`enumValue`、`isoDate` 独立校验外部输入；`resourceId`/`pathId` 校验并安全解码资源 ID；`encodeCursor`/`decodeCursor` 处理不透明游标；`pagination` 限制每页上限；`validateJsonValue` 限制 JSON 字节、深度和节点数；`optional` 只在值存在时调用验证器。

### 11.4 `sport-domain.mjs`

- `parseSportProfile()`：白名单和边界校验；
- `validateSportStateSnapshot()`：深拷贝并验证快照；
- `sportProfileDto()` / `sportStateDto()`：从数据库行生成显式 DTO，并在存储损坏时返回稳定 500 错误；
- `summarizeSportContext()`：只向 Agent 提供训练所需最小上下文，不包含身份、身高、体重或完整营养明细。

模块导出的 `SportDomainError` 仅携带稳定错误码和 HTTP 状态，不承载底层堆栈到响应。

### 11.5 `database.mjs`

- `transaction(db,fn,{mode})`：顶层使用 `BEGIN IMMEDIATE`；嵌套使用 SAVEPOINT；异常回滚；
- `database(file)`：建目录、打开数据库、启用外键/WAL/忙等待并执行迁移；
- `audit(...)`：显式写入动作、主体、目标、request ID 和受限 metadata；
- `migrationVersion()`：读取已应用最大版本。

### 11.6 `deepseek.mjs`

- `loadSportSystemPrompt()`：读取 `Agent Prompt.md`；支持当前文件的安全常量外壳或纯文本；缺失、空内容、NUL 或超过 64 KiB 时启动失败，不回退旧提示词；
- `SPORT_SYSTEM_PROMPT`：模块加载时得到的只读运行时提示词；
- `DeepSeekError`：把模型超时、繁忙、不可用及非法响应映射为稳定错误码；
- `buildSportMessages()`：系统提示词置顶，追加受限上下文、最近历史和用户输入；历史中的 system 消息不会进入模型；
- `makeGate()`：限制模型并发、队列长度和排队超时；
- `createDeepSeekClient()`：支持 `ollama` 和 `openai` 两种 API 模式、请求/响应字节上限、超时、错误映射和思考内容剥离；
- Ollama 模式调用 `/api/chat`，显式 `think:false`，并只读取 `message.content`。
- OpenAI 兼容模式在 `DEEPSEEK_DISABLE_THINKING=true` 时显式发送 `thinking:{type:'disabled'}`；默认不增加该字段，避免影响其他兼容服务。此开关不改变 Ollama 请求格式。
- 官方根地址的 `/chat/completions` 拼接已修复：先在普通字符串中规范路径，再一次性赋给 URL；避免将 URL.pathname 设为空后自动恢复 `/`，导致生成 `//chat/completions`。
- 提示词只纠正接入相关的能力事实：已有接口不代表运行成功，云端模型不代表后端已上云；没有工具执行器，只能使用本次提供的上下文。保留原训练安全与隐私约束。

### 11.7 `service.mjs`

`dispatch()` 注册第 10 节列出的公开路由及默认关闭的 USB 演示扩展 `/v1/local-demo/session`。每个资源端点在业务函数内部再次检查角色或归属。主要写函数如下：

- `putSportProfile()` / `putSportState()`：事务 + 乐观锁 + 相同内容重放；
- `localDemoLogin()`：仅在配置演示用户且 TCP 来源为回环地址时签发 Token；请求体必须是空对象；
- `agentChat()`：预留用户消息、模型调用、assistant 消息提交和请求 ID 幂等；
- `putPatientProfile()` / `putReview()`：医生角色、患者 assignment、必需的版本前置条件、同内容重放和审计；
- `putPrescription()`：医生角色与 assignment；用 `expected_updated_at` 和可选 `expected_version` 拦截陈旧更新；
- `createAdvice()` / `createAdviceDraft()`：资源绑定幂等；AI 结果始终先保存为 draft；
- `patchAdminAccount()` / `patchAdminTask()`：管理员角色、版本条件更新、同状态重放。

`createService()` 负责：

- 512 KiB 默认请求体上限；
- 禁止带 `Origin` 的浏览器跨站调用；
- `Cache-Control: no-store`、`nosniff`、`DENY`、`no-referrer` 安全头；
- 统一 request ID；
- 已知错误稳定映射，不向响应泄漏异常栈；
- JSON 结构化访问日志。

模块同时导出 `service` 作为 `createService` 的兼容别名；新增服务代码应优先使用名称明确的 `createService(db, options)`。

### 11.8 入口脚本

| 文件 | 行为 |
|---|---|
| `server.mjs` | 导出 `database`、`provision`、`createService`、`service`；直接执行时加载配置、打开数据库、监听 HTTP，并在 SIGINT/SIGTERM 下停止接收请求、关闭数据库，10 秒后强制退出 |
| `provision.mjs` | 显式打开 `SQLITE_PATH`，以互斥分支创建账号、医生患者关系或 Sport 教练授权；操作完成后关闭数据库且不打印口令 |
| `fixture.mjs` | 仅用于构造测试/样例数据，不是生产启动入口 |

## 12. 数据库

### 12.1 表分组

| 分组 | 表 | 用途 |
|---|---|---|
| 身份 | `users`、`account_profiles`、`mobile_credentials`、`mobile_tokens`、`mobile_login_limits` | 账号、角色、密码摘要、会话和登录限流 |
| Rehab | `patient_profiles`、`prescriptions`、`sessions`、`session_data`、`advice`、`mobile_session_reviews`、`mobile_assignments` | 患者资料、方案、报告、建议、复核和医生关系 |
| 管理 | `devices`、`admin_tasks`、`audit_logs` | 设备清单、管理任务、审计 |
| Sport | `sport_profiles`、`sport_states`、`sport_reports`、`sport_coach_grants`、`sport_assignments` | Sport 档案、快照、报告、授权和下发任务 |
| Agent | `agent_conversations`、`agent_messages` | 会话、用户消息、assistant 消息和客户端幂等 ID |
| 平台 | `idempotency_keys`、`schema_migrations` | 通用幂等结果和迁移历史 |

### 12.2 迁移

| 版本 | 名称 | 内容 |
|---|---|---|
| 1 | `legacy-compatible-base` | 兼容旧项目的基础表 |
| 2 | `legacy-version-and-request-columns` | 增加版本、请求键、更新时间等列 |
| 3 | `sport-agent-and-idempotency-schema` | Sport、Agent 和幂等表 |
| 4 | `query-indexes` | 资源归属、时间排序和 Token 索引 |
| 5 | `advice-resource-bound-idempotency` | 将建议幂等唯一性绑定到医生+患者+请求键 |
| 6 | `login-and-doctor-advice-indexes` | 登录限流清理和建议列表索引 |

所有迁移在事务内执行。禁止手工修改 `schema_migrations`；新增迁移只能追加更高版本。

### 12.3 并发与幂等规则

- 资料、快照、复核、管理状态使用 `version` 和条件更新；
- 写端点均在事务内执行，审计与业务数据同事务提交；
- `client_message_id`、`request_key`、通用 `idempotency_keys` 有唯一约束；
- 同内容重试不递增版本、不重复写审计；
- 不同内容复用旧版本或旧幂等键返回 409；
- SQLite 使用 WAL 和 5 秒 busy timeout；本地部署只运行一个 API 进程。

## 13. Agent 设计

### 13.1 提示词来源

`backend/api-service/Agent Prompt.md` 是唯一系统提示词来源。修改该文件后必须执行：

```powershell
cd backend/api-service
npm run check
node --test deepseek.test.mjs sport-service.test.mjs
```

测试会断言运行时 `SPORT_SYSTEM_PROMPT` 与文件内容一致，并检查安全边界仍存在。

### 13.2 请求上下文

Agent 接收：

- 固定系统安全提示词；
- 经过 `summarizeSportContext()` 最小化的训练模式、目标和计划摘要；
- 当前会话最近 12 条 user/assistant 历史（可配置）；
- 当前用户输入。

Agent 不接收：密码、Token、API Key、完整数据库实体、审计日志、身高体重原值或未经授权的其他用户数据。

### 13.3 模型调用与错误

| 情况 | HTTP | error |
|---|---:|---|
| 模型队列满/上游 429、503 | 503 | `ai_busy` |
| 无法连接模型 | 503 | `ai_unavailable` |
| 超时 | 504 | `ai_timeout` |
| 非 JSON、超限或无最终回答 | 502 | `ai_invalid_response` |

后端不会把模型原始错误、思考内容或本机路径返回 Android。

## 14. 配置

### 14.1 后端环境变量

| 变量 | 默认/要求 | 说明 |
|---|---|---|
| `SQLITE_PATH` | 启动必填 | SQLite 绝对或工作目录相对路径 |
| `HOST` | `127.0.0.1` | 手机访问时使用 `0.0.0.0`，并配置主机防火墙 |
| `PORT` | `18765` | 1–65535 |
| `TOKEN_TTL_MS` | 28800000 | 1 分钟–30 天 |
| `BODY_LIMIT_BYTES` | 524288 | 1 KiB–1 MiB |
| `LOGIN_RATE_LIMIT` | 8 | 登录失败上限 |
| `LOGIN_WINDOW_MS` | 900000 | 登录限流窗口 |
| `SPORT_LOCAL_DEMO_USER_ID` | 空（关闭） | USB 本地演示账号 ID；设置后仍只接受回环来源的 `/v1/local-demo/session` |
| `DEEPSEEK_BASE_URL` | `http://127.0.0.1:11434/v1` | 默认只允许本机或私网；远程需显式放行 |
| `DEEPSEEK_API_MODE` | `ollama` | `ollama` 或 `openai` |
| `DEEPSEEK_DISABLE_THINKING` | `false` | OpenAI 兼容请求显式关闭思考；官方接入启动配置设为 `true`；不影响 Ollama |
| `DEEPSEEK_MODEL` | `deepseek-r1:7b` | 本地轻量部署可设 `deepseek-r1:1.5b`；本轮官方模式选择 `deepseek-flash`，不可混用 Ollama 模型标签 |
| `DEEPSEEK_API_KEY` | 空 | 远程兼容端点可用；不得记录日志 |
| `DEEPSEEK_ALLOW_REMOTE` | `false` | 远程模型显式开关 |
| `DEEPSEEK_TIMEOUT_MS` | 30000 | 1–120 秒；CPU 本地模型建议 120000 |
| `DEEPSEEK_MAX_CONCURRENCY` | 4 | 1–32；CPU 本机建议 1 |
| `DEEPSEEK_MAX_QUEUE` | 32 | 等待队列上限 |
| `DEEPSEEK_QUEUE_TIMEOUT_MS` | 10000 | 排队超时 |
| `DEEPSEEK_MAX_REQUEST_BYTES` | 131072 | 模型请求上限 |
| `DEEPSEEK_MAX_RESPONSE_BYTES` | 262144 | 模型响应上限 |
| `AGENT_HISTORY_LIMIT` | 12 | 0–50 |
| `AGENT_MAX_INPUT_CHARS` | 4000 | 1–20000 |
| `AGENT_MAX_OUTPUT_TOKENS` | 1000 | 64–8192 |

### 14.2 初始化变量

`provision.mjs` 支持三种互斥操作：

1. 账号：`DUO_ACCOUNT_ID/USERNAME/PASSWORD/NAME/ROLE`；
2. 医生患者关系：`DUO_DOCTOR_ID` + `DUO_PATIENT_ID`；
3. Sport 授权：`SPORT_ATHLETE_ID/COACH_ID/GYM_ID` + `SPORT_ALLOW_PLANS/REPORTS`。

`SQLITE_PATH` 必须显式设置，避免误操作未知数据库。

## 15. 本地运行

### 15.1 一键启动（推荐）

```powershell
cd "D:\比赛—项目\卓璞智康产品\竞衡Sport\Sport"
.\start-local.ps1
```

脚本会校验 Node.js `>=22.13.0`，查找系统或工作区便携 Ollama，检查/拉取 `deepseek-r1:1.5b`，首次创建 `runtime\sport-local.sqlite` 时交互式读取两次 12–128 字符密码，然后以隐藏窗口启动 Ollama 与 API。默认账号用户名为 `jingheng`；密码不会写入脚本、日志或状态文件。

启动结果写入 `runtime\local-services.json`，日志写入 `runtime\logs`。需要主动更新本机账号凭据并撤销旧 Token 时运行：

```powershell
.\start-local.ps1 -UpdateAccountCredential
```

脚本还支持显式传入 `-NodePath`、`-OllamaPath`、`-OllamaModelsDirectory`、`-Model`、`-ApiPort`、`-ApiListenAddress` 和账号标识。默认监听 `0.0.0.0` 便于模拟器/真机访问；使用真机时只应在可信私网按需放行主机防火墙。

### 15.2 手工准备本地 DeepSeek

后端默认使用 Ollama 原生 `/api/chat` 协议。首次在本机准备轻量模型：

```powershell
ollama pull deepseek-r1:1.5b
ollama serve
```

`ollama serve` 需要常驻运行；如果 Ollama 桌面程序已经提供 `127.0.0.1:11434`，无需重复启动。可用 `ollama list` 确认模型名与后端配置完全一致。

### 15.3 手工初始化账号与后端

首次创建本机 Sport 账号；尖括号内容必须替换为本机强口令：

```powershell
cd "D:\比赛—项目\卓璞智康产品\竞衡Sport\Sport\backend\api-service"
$env:SQLITE_PATH="D:\比赛—项目\卓璞智康产品\竞衡Sport\Sport\runtime\jingheng.sqlite"
$env:DUO_ACCOUNT_ID="ATH-LOCAL"
$env:DUO_ACCOUNT_USERNAME="jingheng"
$env:DUO_ACCOUNT_PASSWORD="<本机强口令>"
$env:DUO_ACCOUNT_NAME="本机用户"
$env:DUO_ACCOUNT_ROLE="athlete"
node provision.mjs
Remove-Item Env:\DUO_ACCOUNT_PASSWORD
```

账号只需初始化一次；同一 ID/用户名不能重复创建。随后启动 API：

```powershell
cd "D:\比赛—项目\卓璞智康产品\竞衡Sport\Sport\backend\api-service"
$env:SQLITE_PATH="D:\比赛—项目\卓璞智康产品\竞衡Sport\Sport\runtime\jingheng.sqlite"
$env:HOST="0.0.0.0"
$env:PORT="18765"
$env:DEEPSEEK_BASE_URL="http://127.0.0.1:11434/v1"
$env:DEEPSEEK_API_MODE="ollama"
$env:DEEPSEEK_MODEL="deepseek-r1:1.5b"
$env:DEEPSEEK_TIMEOUT_MS="120000"
$env:DEEPSEEK_MAX_CONCURRENCY="1"
npm start
```

健康检查：

```powershell
Invoke-RestMethod http://127.0.0.1:18765/v1/health/ready
```

### 15.4 Android 端点

- Android Emulator：`http://10.0.2.2:18765`
- 同一局域网手机：`http://<电脑局域网IPv4>:18765`（仅 Debug APK）
- 正式 Release：使用有效 HTTPS 域名

Android 登录页点击底部“竞衡 · 智能运动康复”可修改服务地址。Token 仅在当前端点下有效，切换端点会清理会话。

### 15.5 容器运行

`Dockerfile` 基于 `node:24-bookworm-slim`，以非 root 的 `node` 用户运行，数据库卷位于 `/data`，并用 `/v1/health/ready` 做容器健康检查。Ollama 在 Windows 宿主运行时可使用：

```powershell
cd "D:\比赛—项目\卓璞智康产品\竞衡Sport\Sport\backend\api-service"
docker build -t sport-api:1.0.0 .
docker run --rm -p 18765:18765 -v sport-data:/data `
  -e DEEPSEEK_BASE_URL=http://host.docker.internal:11434/v1 `
  -e DEEPSEEK_API_MODE=ollama `
  -e DEEPSEEK_MODEL=deepseek-r1:1.5b `
  sport-api:1.0.0
```

Linux 宿主如未自动解析 `host.docker.internal`，还需加入 `--add-host=host.docker.internal:host-gateway`。容器不包含 Ollama 或模型文件；两者必须由宿主或独立受控服务提供。

### 15.6 DeepSeek 官方 API 接入（2026-11-18）

本轮授权仅涉及后端模型接入配置、必要兼容代码、测试与本文档；前端、APK、业务接口、数据库结构、账号和原 `start-local.ps1` 不变。已对照官方 Chat Completions 文档确认 `deepseek-flash`、`thinking:{type:'disabled'}` 与请求路径；这不等于已经完成真实调用。

#### 首次在本机录入密钥

在自己打开的 PowerShell 窗口执行：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "D:\肌衡\Sport\start-deepseek.ps1" -ConfigureKeyOnly
```

按隐藏输入提示粘贴官方 API Key 并回车。脚本使用 Windows 当前用户的 DPAPI 加密，将密钥保存在项目外 `%LOCALAPPDATA%\JingHeng\deepseek-api-key.dpapi`，不把明文写入源码、命令行、日志或文档；本步骤不启动后端、不请求模型、不消耗推理额度。已有文件不会静默覆盖，确需更换时显式追加 `-OverwriteKey`。密钥不得发送到聊天、截图或项目压缩包；此加密不能防御当前 Windows 用户下的恶意程序。

#### 启动官方 API 模式

确认端口没有旧服务占用后执行：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "D:\肌衡\Sport\start-deepseek.ps1" -NonInteractive
```

- 使用现有 `runtime\sport-local.sqlite`；文件不存在即失败，不创建另一套数据库或初始化账号。
- 默认监听 `127.0.0.1:18765`，不开放公网或改动防火墙。发现端口占用即失败，不强杀未知进程。
- 模型配置：`DEEPSEEK_API_MODE=openai`、`DEEPSEEK_BASE_URL=https://api.deepseek.com`、`DEEPSEEK_ALLOW_REMOTE=true`、`DEEPSEEK_MODEL=deepseek-flash`、`DEEPSEEK_DISABLE_THINKING=true`。
- 后端模型超时 30 秒、排队超时 5 秒、模型并发 1、最大输出 1000 tokens；这是开发期限制，不构成平台消费硬上限。正式开放前仍需费用监控与用户限流。
- 密钥只解密到启动进程内存和子进程环境，退出后恢复环境并清理非托管缓冲区；不会修改系统永久环境变量。脚本前台运行，关闭窗口会停止本地服务；也可由开发工具管理该进程。
- `-KeyFile` 只允许项目外的本地绝对路径，拒绝路径回退进入项目、重解析点及备用数据流；支持显式 `-NodePath` 和 `-Port`。
- 不要使用原 `start-local.ps1` 代替此脚本：原脚本仍是本地 Ollama 路线。Android 继续连接项目后端，而不是直接连接 DeepSeek。
- 蓝叠本机联调继续使用 `http://127.0.0.1:18765` 和 ADB reverse；重启模拟器后应重新检查映射。此配置不提供异地访问，也不表示云部署已完成。

#### 本轮验证与仍待完成的验收

- 先验证请求路径及思考开关断言失败，再实现修复；配置开关、提示词能力事实和安全启动脚本均有回归测试。
- `npm run check` 通过；`npm test` 全量 69 项通过，0 失败、0 跳过。启动脚本的 10 项 Windows 测试覆盖 DPAPI 读写、显式覆盖、缺失密钥/数据库、端口占用、环境还原、原生退出码、非法密钥及路径边界；使用随机假凭据和假 Node 子进程，不访问真实模型或真实数据库。
- 已核对 96 个前端源码/资源基线文件未变化，未重新构建 APK。
- **官方鉴权与真实模型推理已通过，App 界面验收仍待用户完成。** 用户已在本机录入密钥；官方 `/models` 返回 HTTP 200，确认可用模型包含 `deepseek-flash`。在隔离内存数据库与合成测试账号中，经真实后端登录及 `/v1/agent/chat` 完成两次真实付费生成：首次回复「已记住青松。」，同一会话追问回复「青松」；模型请求耗时分别为 908 ms、621 ms，仅代表这两条极短测试，不构成一般响应时间保证。相同请求 ID 重放返回原消息，没有增加第三次生成；从会话接口读回四条用户/助手消息并核对内容。未向模型发送原账号档案或真实训练记录，未向现有数据库插入测试账号/消息。
- 实际本机后端已使用官方配置监听 `127.0.0.1:18765`，仍读取原 `runtime\sport-local.sqlite`；从蓝叠内部请求健康接口成功，返回 `deepseek-flash` 与数据库 ready，ADB reverse 映射已确认。真实模型验收证据位于项目外 scratch 的 `sport-deepseek-api/live-verification.json`，不包含 API Key 或登录令牌。
- 尚未代替用户在 App 页面点击发送并验收显示、键盘及错误重试交互；不将隔离后端测试描述为 App 页面端到端验收。健康接口仍保留 `reachable:'unchecked'`，上述真实调用证据独立记录；没有因此宣称云部署或真实肌电硬件已接通。

官方依据：`https://api-docs.deepseek.com/`、`https://api-docs.deepseek.com/api/create-chat-completion`（本轮读取日期 2026-11-18）。后续型号或接口变化需重新核查。

### 15.7 USB 本地演示（可去除该功能）

```powershell
cd "D:\比赛—项目\卓璞智康产品\竞衡Sport\Sport"
.\start-usb-demo.ps1 -Install
# 演示结束
.\stop-usb-demo.ps1
```

- `start-usb-demo.ps1` 使用现有 `runtime/usb-demo.sqlite`，启动回环 API、建立 `adb reverse tcp:18765 tcp:18765`，并可安装 `dist/竞衡Sport-USB本地演示版-20261126.apk`；它不会创建缺失数据库。
- 脚本当前默认 `AdbPath` 是原开发机绝对路径，接手电脑通常必须通过 `-AdbPath` 指定本机 SDK 的 `adb.exe`。
- API 只有在 `SPORT_LOCAL_DEMO_USER_ID` 被脚本设置时才开放免密演示会话，且后端校验连接来源为回环地址。APK 也必须以 `SPORT_LOCAL_DEMO=true` 和 loopback `SPORT_CLOUD_URL` 构建才显示入口。
- 停止脚本不会删除数据库；数据和日志仍位于 `runtime/`，按敏感业务数据处理。完整流程见 `docs/usb-local-demo.md`。

### 15.8 当前公网入口与边缘代理

- `sportDebug` 当前默认编译地址为 `https://myobalance-duo-d1g8u7yyg03e9b2c8-1437600415.ap-shanghai.app.tcloudbase.com`；可通过 `SPORT_CLOUD_URL` 覆盖，但非 USB 演示模式必须是 HTTPS。
- `backend/cloudbase-proxy` 是无状态 Node.js 边缘代理，只允许 `/v1`，通过固定 CA 连接上游，不保存账号、Token 或训练数据；部署参数见其 README。
- `docs/formal-release-2026-11-27.md` 与 `docs/public-login-rollout.md` 记录的是 2026-11-27 的已验证公网链路和临时回退背景。CloudBase 默认域名仍应视为开发/小批量测试入口；迁移域名、上游、证书或防火墙后必须重新做 `ready → login → me → profile/state → agent → logout` 冒烟测试。

## 16. 构建与打包

### 16.1 常规构建

```powershell
cd "D:\比赛—项目\卓璞智康产品\竞衡Sport\Sport"
.\gradlew.bat :frontend:android-app:testSportDebugUnitTest `
  :frontend:android-app:testRehabDebugUnitTest `
  :frontend:android-app:lintSportDebug `
  :frontend:android-app:lintRehabDebug `
  :frontend:android-app:assembleSportDebug `
  :frontend:android-app:assembleRehabDebug
```

Sport APK 默认位于：

```text
frontend/android-app/build/outputs/apk/sport/debug/android-app-sport-debug.apk
```

当前常规体验副本为 `dist/Sport.apk`（Sport 1.1.1 / versionCode 10）；`dist/` 还保留历史内测包和 USB 演示包。当前目录没有统一的 `SHA256SUMS.txt`，已发布 `Sport.apk` 的记录摘要见 `docs/formal-release-2026-11-27.md`。重新构建或替换 APK 时必须生成并登记新的 SHA-256，不能沿用历史摘要或只改文件名。

### 16.2 Windows 中文路径注意事项

Gradle Test Worker 在部分 Windows 环境会因中文路径出现 `GradleWorkerMain ClassNotFound`。可创建仅用于构建的 ASCII junction，并把 JDK/Gradle 缓存放到 ASCII 路径：

```powershell
$env:JAVA_HOME="D:\codex-jdk21"
$env:GRADLE_USER_HOME="D:\codex-gradle-home"
cd D:\codex-sport
.\gradlew.bat :frontend:android-app:testSportDebugUnitTest --no-daemon --max-workers=1
```

Junction 只改变访问入口，不移动或复制源代码。

### 16.3 签名

Debug APK 使用 Android Debug Key，可直接安装测试。正式分发必须在安全环境配置独立 release keystore；keystore、口令和签名配置不得提交到项目目录。

## 17. 测试

### 17.1 后端

```powershell
cd backend/api-service
npm run check
npm test
```

覆盖内容：

- 配置边界和远程模型显式开关；
- 旧 SQLite 无损迁移与嵌套事务；
- 提示词文件一致性、模型超时、响应上限、并发队列和思考内容隔离；
- 登录限流、Token 摘要、角色来源；
- 患者/医生/管理员水平和垂直授权；
- Sport owner、乐观锁和幂等重放；
- Agent 会话归属和 `client_message_id` 幂等；
- DTO 不泄漏密码摘要、salt、内部列或异常栈。

### 17.2 Android JVM 测试

- Sport：领域状态机、普通训练、社区规则、端点策略、owner 全引用迁移；
- Rehab：阶段状态机、门户角色规则、端点策略、百分比与趋势条件；
- 每次修改云契约后必须同时运行两个 flavor 的单测，防止共享层回归。

### 17.3 Android 设备测试

```powershell
.\gradlew.bat :frontend:android-app:connectedSportDebugAndroidTest
.\gradlew.bat :frontend:android-app:connectedRehabDebugAndroidTest
```

本轮在 API 35 的 `JingHeng_API35` 模拟器执行 Sport 全量 connected tests，43/43 通过。定向 `ModernAppSmokeTest` 从复刻登录页配置服务地址，完成真实服务端登录、首页进入、DeepSeek Agent 回复、训练组次记录和报告保存。Rehab 的 connected tests 仍需在发布周期单独执行；执行前需启动 API、配置模拟器端点并准备测试账号。

## 18. 安全与隐私约束

1. **身份由服务端确定**：客户端不能提交角色替代 `/v1/me` 结果。
2. **资源归属由服务端检查**：患者 ID、session ID、conversation ID 都必须经过 assignment/owner 查询。
3. **写入不依赖前端防抖**：前端防抖只减少流量；服务端事务、版本和唯一键才是并发边界。
4. **Token 不明文存储**：后端只存 SHA-256 摘要；Android 使用 Keystore AES-GCM。
5. **密码不回显**：scrypt 摘要和 salt 不出 DTO、不进日志。
6. **实体不直接序列化**：所有响应由 DTO 函数显式投影。
7. **模型上下文最小化**：只发送完成请求所需的训练摘要，不发送秘密或完整个人资料。
8. **Debug HTTP 有范围**：客户端策略只允许本机、模拟器宿主、`.local` 和 RFC1918；公网 HTTP 被拒绝。
9. **日志可关联**：每个请求有 request ID；排查时使用 ID 对齐 Android 错误和后端 JSON 日志。
10. **导出防注入**：CSV 对公式前缀转义；共享文件来自受控缓存目录。

## 19. 运维与故障排查

| 现象 | 优先检查 | 处理 |
|---|---|---|
| APK 无法登录 | `/v1/health/ready`、端点地址、手机与电脑网络 | 模拟器用 `10.0.2.2`；手机用电脑局域网 IP；确认防火墙只放行可信私网 |
| 401 `session_expired` | Token 是否过期、账号是否 active、是否切换端点 | 重新登录；管理员检查账号状态 |
| 403 `forbidden_patient` | patient ID、医生 assignment | 用 `provision.mjs` 写入正确医生患者关系 |
| 409 `*_changed` | 客户端 `expected_version` | 重新 GET 最新资源，合并后再提交 |
| 428 `version_precondition_required` | 写请求是否携带版本 | 使用 GET 返回的 `version`；首次创建为 0 |
| 503 `ai_unavailable` | Ollama 11434、模型名称、API 模式 | `ollama list`；检查 `DEEPSEEK_API_MODE=ollama` 和模型是否存在 |
| 502 `ai_invalid_response` | 模型只生成思考、响应超限或空回答 | 使用 native Ollama 模式；提高合理 token/timeout；检查模型模板 |
| Agent 很慢 | CPU 模型、长提示词、并发 | 使用 1.5B/更快硬件；本机并发设为 1；不要移除安全提示词 |
| SQLite busy | 是否启动多个 API 进程 | 本地只保留一个实例；等待已有写事务结束 |
| Gradle Worker 找不到类 | 中文路径 | 使用第 16.2 节 ASCII junction |
| Lint MissingTranslation | `values` 与 `values-zh` 不一致 | 补齐两个语言资源，不用 baseline 隐藏新错误 |

