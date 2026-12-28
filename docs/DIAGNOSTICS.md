# 诊断记录格式

诊断导出支持 JSON 和 CSV。记录由前台服务生成，保留最近一段时间的传感器样本。离线测量结束时会把诊断记录嵌入独立的离线会话 JSON，文件保存在应用私有目录，可从主界面复制或分享。

## JSON 主要字段

每条样本包含：

- `timestampNanos`
- `linearAccelerationMps2`
- `linearAccelerationGal`
- `accelerometerMps2`
- `accelerometerTimestampNanos`
- `gravityMps2`
- `gravityTimestampNanos`
- `actualIntervalMs`
- `sampleRateHz`
- `filter.accelerationGal`
- `filter.velocityCmPerSecond`
- `filter.displacementCm`
- `filter.ringSize`
- `filter.ringFilled`
- `metrics.pga`
- `metrics.pgv`
- `metrics.pgd`
- `metrics.jmaIntensity`
- `metrics.cnIntensity`
- `jma.requiredSamples`
- `jma.windowSamples`
- `jma.thresholdAmplitudeGal`
- `jma.rawIntensity`

诊断 JSON 根对象还包含 `websocket`，记录连接状态、关闭码与 reason、失败响应码、重连次数、发送次数、payload 字节数、发送队列字节数和最近连接事件。

## 使用方式

诊断数据适合用于：

- 对照 Android 传感器输入与网页 `devicemotion` 输入
- 检查事件间隔、采样率变化和时间断档
- 判断 PGA 异常来自原始输入、重力分离或滤波器
- 重放同一段样本并比较 Java 与网页计算模块

诊断数据可能包含高频传感器时间序列以及位置状态。对外分享前请先删除坐标、时间戳或其他不需要公开的字段。

## 仓库策略

真实设备诊断文件、API JSONL 记录、UUID、坐标、设备信息和截图不应提交到公共仓库。根目录 `.gitignore` 已排除常见诊断和实验文件名。
