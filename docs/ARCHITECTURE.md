# 架构说明

## 状态流

```text
SensorForegroundService
  ├─ SensorEventListener
  │    ├─ TYPE_ACCELEROMETER
  │    └─ TYPE_ROTATION_VECTOR
  ├─ gravity estimation
  ├─ browser-compatible quantization
  ├─ SeisComputationEngine
  ├─ LocationManager
  ├─ NativeWebSocketClient
  └─ DiagnosticRecorder
          ↓
MainActivity
  └─ reads immutable state snapshots
```

## 前台服务

服务使用 Android 前台服务和部分唤醒锁，持续运行传感器采集。用户点击“开始测量”时会创建新的在线测量会话，清空上一会话的计算窗口、诊断缓存和滚动最大值，并启动 WebSocket 上报。用户点击“开始离线测量”时使用相同采集与计算链路，但不会连接或发送 WebSocket；结束时将本次会话单独保存为 JSON 文件。应用打开自动开始测量由设置项控制。服务被系统移除时会按当前测量模式请求恢复。

发布循环每秒执行一次。传感器超过 3 秒没有新样本时，服务暂停发送旧指标，避免服务器收到过期数据。应用版本 1.1.0 中，WebSocket 断开后按 5、10、20、30、60 秒的间隔尝试重连，之后保持 60 秒间隔；1008 和 1009 也进入重连流程。最大重连次数可在设置中配置，0 表示无限次，连接成功后重置连续失败次数。

## 计算链路

1. 读取原始加速度计。
2. 使用按事件间隔计算的指数低通估计重力。
3. 计算线性加速度并量化到 `0.05 m/s²` 后输入计算引擎。
4. 根据事件时间戳估计采样率。
5. 使用网页兼容的两级高通和两级低通滤波器。
6. 以梯形积分计算速度和位移。
7. 计算最近一秒窗口内的 PGA、PGV、PGD。
8. 使用频域加权计算 JMA 计测震度。
9. 在水平参考系有效时计算 LPGM 和 Sva30。
10. 生成与网页协议一致的 JSON。

## 连续性

采样时间倒退、时间断档、采样率切换和姿态参考系持续变化会触发物理连续性重置。JMA 失去有效窗口时使用 `-3` 作为内部无效值；正式 SeisJS 上报字段保持网页要求的字段格式。定位刷新动作只更新 `LocationState`，不会启动测量或 WebSocket。

## 坐标与隐私

水平参考系使用重力方向建立。设备校准界面显示水平状态和指北偏差。私密测站上报 `latitude=0`、`longitude=0`，公开测站使用用户选择的定位来源。
