# 竞衡 Sport

## 版本

| 变体 | applicationId | 版本 | 用途 |
|---|---|---|---|
| `sportDebug` | `com.myobalance.duosport.preview` | `1.1.1` / 10 | 竞衡训练 |
| `rehabDebug` | `com.myobalance.duorehab.preview` | `0.6.0-task-journey` / 6 | 面向患者/医生/管理员 Rehab |

## 目录

```text
Sport/
├─ frontend/android-app/       # Kotlin + Jetpack Compose；main/sport/rehab 
├─ backend/api-service/        # Node.js HTTP + SQLite 业务 API
├─ backend/cloudbase-proxy/    # CloudBase/v1 无状态边缘代理
├─ docs/                       # 记录文档
├─ tools/scripts/              # 构建、预览、设备测试、同步和打包脚本
├─ dist/                       # APK文件
├─ runtime/                    # 数据库、日志和状态
├─ private/                    # 账号密码材料
├─ start-local.ps1             # 本机Ollama + API
├─ start-deepseek.ps1          # DeepSeek + 本机API
├─ start-usb-demo.ps1          # USB演示 + adb reverse（可去除）
└─ stop-usb-demo.ps1
```

## USB 本地演示（可去除该功能）⭐⭐⭐

详见 [USB 演示说明](docs/usb-local-demo.md)。

```powershell
.\start-usb-demo.ps1 -Install -AdbPath "<本机 Android SDK>\platform-tools\adb.exe"
.\stop-usb-demo.ps1 -AdbPath "<本机 Android SDK>\platform-tools\adb.exe"
```

## 腾讯云公网部署

Sport 1.1.1 当前默认编译 CloudBase HTTPS 地址，可由 `SPORT_CLOUD_URL` 覆盖。公网部署与体验账号流程见 [公网登录上线手册](docs/public-login-rollout.md)；边缘代理配置见 [cloudbase-proxy README](backend/cloudbase-proxy/README.md)。

