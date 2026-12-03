# 竞衡 Sport USB 本地演示版

此方案用于当天演示，不依赖域名、HTTPS 证书、路由器端口或公网数据库。

## 数据链路

`手机 APK → USB 调试 / adb reverse → 电脑 127.0.0.1:18765 → runtime/usb-demo.sqlite`

- 登录页继续保留，正式账号登录逻辑未删除。
- 演示版额外显示“USB 本地演示 · 直接进入”。
- 演示会话接口默认关闭；只在电脑后端配置指定用户、且请求来自回环地址时启用。
- APK 不内置账号密码或 DeepSeek Key。
- 训练档案、状态、报告和 Agent 会话都写入电脑 SQLite。

## 当天使用

1. 在 Android 手机开启“开发者选项”和“USB 调试”，用数据线连接电脑。
2. 手机上确认“允许这台电脑进行 USB 调试”。
3. 在项目根目录运行：

   ```powershell
   .\start-usb-demo.ps1 -Install
   ```

4. 打开“竞衡”，在登录页点击“USB 本地演示 · 直接进入”。
5. 演示结束后运行：

   ```powershell
   .\stop-usb-demo.ps1
   ```

数据库不会随停止脚本删除：`runtime/usb-demo.sqlite`。

## 限制

- 手机必须保持 USB 连接，并保持 USB 调试授权；拔线后云同步和 Agent 会中断，本机页面仍可打开。
- 这是 Debug 签名的内测 APK，不用于应用商店或公开分发。
- 同一时间只连接一台授权手机，避免多个演示者写入同一体验账号。
