# Wolfx SeisJS Android

面向 Android 14 及以上版本的原生地面振动监测应用。应用通过手机加速度计采集振动数据，在前台服务中执行指标计算，并可通过 SeisJS WebSocket 协议上报测站数据。项目也提供离线测量和传感器诊断导出，便于检查不同设备及算法处理结果。

## 功能

- 原生 Android 前台服务采集加速度计和旋转向量数据，支持息屏期间持续运行
- 在线测量并通过 SeisJS WebSocket 接口上报数据
- 离线测量：运行采集和计算，但不连接测站服务器；每次会话单独保存为 JSON，可复制或分享
- 计算并显示 PGA、PGV、PGD、JMA 计测震度、烈度、LPGM 和 Sva30
- 记录原始传感器输入、重力估计、滤波中间结果和计算指标，支持诊断 JSON/CSV 导出
- 公开或私密测站模式、自动定位和手动经纬度
- 测站 UUID 导入与复制
- 动态水平校准和指北校准指引
- 可设置打开应用时自动开始测量，并提供电池优化设置入口

计算实现基于本地保存的 SeisJS 网页模块进行对照；不同传感器、采样率和设备处理仍需通过实际数据持续验证。

## 系统与构建要求

- Android 14 或更高版本（`minSdk 34`）
- JDK 17
- Android SDK Platform 35 和 Build Tools
- Gradle 8.11.1（仓库附带 Gradle Wrapper）
- Android Gradle Plugin 8.9.1

## 构建

在仓库根目录执行：

Linux、macOS 或 Git Bash：

```bash
./gradlew :app:assembleDebug
```

Windows PowerShell：

```powershell
.\gradlew.bat :app:assembleDebug
```

需要配置 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT`，并安装 Android SDK Platform 35、Build Tools 和 Android SDK Command-line Tools。

Debug APK 输出到：

```text
app/build/outputs/apk/debug/app-debug.apk
```

项目忽略本地 APK 和构建输出。安装后首次使用时，按系统提示授予通知和定位权限；自动定位需要定位权限。后台持续采集由前台服务运行，Android 厂商的电池管理策略也可能影响服务连续性。

## 使用

1. 启动应用并按需要设置测站 UUID、公开/私密模式及位置来源。
2. 点击“开始测量”开始采集并连接上报服务。
3. 点击“停止测量”结束在线测量。
4. 点击“开始离线测量”只采集和计算，不上传服务器；结束后应用会保存独立 JSON 文件，可在主界面复制或分享最近一次结果。
5. 通过诊断导出获取传感器原始数据和计算中间结果，用于本地排查。

“自动获取位置”只刷新位置状态。只有开始在线测量后才会连接服务器并上报。

## 数据与接口

在线测站上报使用：

```text
wss://seisjs.wolfx.jp/seis_push
```

上报 JSON 使用 SeisJS 测站协议字段。私密测站会以零坐标上报；公开测站按设置使用自动或手动位置。接口字段和调用说明见 [Wolfx SeisJS API 使用指南](https://wolfx.jp/zh/docs/seisjs-api)。

应用在本机处理传感器数据、测站 UUID、位置状态和连接状态。UUID 保存在应用私有存储中，上报时使用协议要求的加密 UUID 字段。离线测量 JSON 和诊断导出保存在本机，可能包含时间戳、传感器时间序列及位置状态；分享前请检查文件内容。

## 结构与文档

采集、计算、定位和网络上报均由 `SensorForegroundService` 控制，界面读取服务发布的状态快照：

```text
MainActivity
    └── 显示服务状态与设置

SensorForegroundService
    ├── Android 传感器采集
    ├── 重力估计与传感器输入处理
    ├── SeisComputationEngine
    ├── 定位状态
    ├── NativeWebSocketClient（在线测量）
    └── DiagnosticRecorder
```

- [架构说明](docs/ARCHITECTURE.md)
- [诊断记录格式与使用方式](docs/DIAGNOSTICS.md)
- [隐私与公开发布说明](docs/PRIVACY.md)
- `reference/web/`：用于逐样本对照的 SeisJS 网页计算模块和样式快照，不是 Android 运行时依赖

仓库不应包含真实设备诊断数据、真实测站 UUID、个人坐标、签名文件、密钥或个人截图。
