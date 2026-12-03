# Sport 1.1.1 当日可用版交付记录

## 交付物

- APK：`dist/Sport.apk`
- 包名：`com.myobalance.duosport.preview`
- 版本：`1.1.1`（versionCode 10）
- 当前 API：`https://myobalance-duo-d1g8u7yyg03e9b2c8-1437600415.ap-shanghai.app.tcloudbase.com`
- SHA-256：`23B356ACDE13D9FA5D09E9BFD5AE70171D76F33825D43275DDD8D7BF4D6C8F0B`
- 签名：Android Debug，APK Signature Scheme v2 验证通过；适合当前直接侧载体验，不是应用商店正式发布签名。

## 当日登录回退

`api.yangzihao-treehole.cn` 已解析到南京 CVM，但腾讯云大陆节点在域名完成 ICP 备案前会返回备案拦截页。为保证当日可用，本版改为腾讯云 CloudBase 默认 HTTPS 域名，`/v1` 路由由独立 `sportEdge` 云函数转发到现有 Sport API；账号、Token、训练数据仍由 CVM 上的原服务和持久数据库处理。

这是一条临时回退链路：CloudBase 默认域名明确标注仅供开发测试，存在频率和稳定性限制；CloudBase 到 CVM 的上游当前为公网 HTTP `175.27.157.245:18765`。完成 ICP 备案后，应恢复 `https://api.yangzihao-treehole.cn` 并关闭 18765 的公网入口。

## 已验证

- APK 内 `CLOUD_URL` 为上述 CloudBase HTTPS 根地址，`LOCAL_DEMO=false`。
- 公网真实账号链路：ready、login、me、profile、state、logout 全部通过。
- 公网 Agent：`deepseek-flash` 返回非空中文响应。
- `sportEdge` 函数执行上限为 60 秒，代理上游请求上限为 45 秒，避免 Agent 偶发慢响应被 20 秒默认值截断。
- Android Sport JVM 单元测试：224 项通过、0 失败。
- Sport Debug APK、AndroidTest APK 构建成功，`lintSportDebug` 通过。
- APK 元数据：minSdk 26、targetSdk 35；v2 签名验证通过。
- ESP32 固件已成功构建；Android 已支持 S3 固件 1.2.x，并消费 `/state`、`/stream`、`/raw` 游标数据，断档会显式显示，不伪造连续数据。

## 使用与边界

1. 安装 `Sport.apk`，使用受控渠道分发的体验账号登录；不要把账号清单随 APK 公开发送。
2. 连接硬件时，先在手机 Wi-Fi 设置连接热点 `DuoSport`（固件默认密码 `duosport1`），再在 App 的 Wi-Fi 页连接默认地址 `192.168.4.1:80`。
3. 当前 S3 1.2.1 使用 Wi-Fi/USB，不支持 BLE；蓝牙入口仅保留给支持 BLE 的后续硬件。
4. 本机没有检测到 Android 手机或 ESP32 串口，因此未完成实体手机安装、固件刷写和真实电极采集验收。实体设备到位后仍需验证热点、导联状态、双通道 ADC、断线重连和长时间采集。
5. 原始 ADC 计数不是微伏值，当前展示不得用于诊断、临床判断或训练效果评级。
