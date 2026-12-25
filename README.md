# Wolfx SeisJS Android

原生 Android 采集器，面向 Android 14 及以上系统，用设备加速度计记录地面振动，并通过 Wolfx SeisJS WebSocket 接口上报测站数据。

## 功能

- Android 原生前台服务持续采集，支持息屏运行
- 原始加速度计采集与本地重力分离
- 网页兼容的输入量化、滤波、PGA、PGV、PGD、JMA 震度、CSIS 烈度和 LPGM/Sva30 计算
- 公开/私密测站模式
- 自动定位和手动经纬度
- UUID 导入、复制和加密上报标识
- 开机恢复测量、电池优化设置
- 动态水平校准和指北校准界面
- 上报 JSON 预览、复制、测试发送和诊断 JSON/CSV 导出
- 本地状态模型驱动的原生界面

## 要求

- Android 14 或更高版本
- Android SDK 35
- JDK 17
- Gradle 8.11.1

项目使用 Android Gradle Plugin 8.9.1、OkHttp 4.12.0。

## 构建

需要 JDK 17、Android SDK 35 和可用的 Android SDK 环境变量。项目包含 Gradle Wrapper：

```bash
./gradlew :app:assembleDebug
```

Windows PowerShell：

```powershell
.\gradlew.bat :app:assembleDebug
```

如果系统没有配置 Android SDK，请设置 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT`，并确保 SDK Platform 35、Build Tools 和 Android SDK Command-line Tools 已安装。

构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。项目仓库忽略本地 APK 和构建输出。

## 运行结构

```text
MainActivity
    └── 只读取前台服务发布的状态模型

SensorForegroundService
    ├── 原始加速度计、旋转向量
    ├── 本地重力估计与网页兼容输入量化
    ├── SeisComputationEngine
    ├── LocationManager
    ├── NativeWebSocketClient
    └── DiagnosticRecorder
```

采集、计算、位置更新和上报由 `SensorForegroundService` 控制。界面读取 `ServiceState`、`MetricsState`、`LocationState`、`ConnectionState` 和 `StationSettings`。

## 上报接口

测站上报使用：

```text
wss://seisjs.wolfx.jp/seis_push
```

所有正式上传字段保持 SeisJS 网页协议格式。公开测站会上传位置，私密测站将纬度和经度设置为 `0`。服务器字段说明见 [Wolfx SeisJS API 使用指南](https://wolfx.jp/zh/docs/seisjs-api)。

## 诊断记录

主界面可以导出诊断 JSON 或 CSV。诊断记录包含：

- 原始加速度计值
- 重力估计值
- 量化后的线性加速度
- 采样间隔和采样率
- 滤波后的加速度、速度、位移
- PGA、PGV、PGD
- JMA 窗口样本数、阈值幅值和原始震度
- 采样时间戳和传感器时间戳

诊断文件用于本地算法对照，项目仓库不包含真实设备诊断数据。

## 隐私

- UUID 首次运行时在本机生成，也可以由用户手动导入。
- UUID 会保存在应用私有存储中。
- 正式上报使用加密 UUID 字段。
- 私密测站不会上报真实经纬度。
- 公开测站会根据用户设置上传定位信息。
- 诊断导出可能包含传感器时间序列和位置状态，分享前请先检查文件内容。
- 本仓库不包含真实 UUID、真实经纬度、设备序列号、API 密钥、签名文件或个人诊断文件。

## 网页算法参考

`reference/web/` 保存了用户提供的 SeisJS 网页计算模块和样式快照，用于逐样本对照。它不是 Android 运行时依赖，也不包含网页的完整第三方依赖和跟踪脚本。

## 许可证

当前仓库未声明项目许可证。代码的公开使用、再分发和衍生修改请先确认相关权利；网页参考文件的权利归原项目所有。
