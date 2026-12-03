基于上游 CarWithin 1.0.7 的社区分支，面向钱江鸿150 7 寸仪表。

## 本版功能特点（v1.5 · 手把按键抓包诊断版）

**这是诊断版，目的只有一个：查清钱江手把键到底发什么信号。**

改动：
- 监听 **所有** MPRemoteCommand：play / pause / togglePlayPause / stop / nextTrack / previousTrack / skipForward / skipBackward / seekForward / seekBackward / like / dislike / bookmark
- 监听 **系统音量变化**（AVRCP 绝对音量键走这条路）
- 记录 **音频路由**（蓝牙 A2DP 才有 AVRCP 媒体键通道）
- 每个事件都写进日志：`收到手把原始按键：xxx` / `收到手把 SELECT（音量…）` / `诊断：音频路由变化 → …`

按键仍按 v1.4 映射工作（SELECT 音量键=移动光标，ENTER=确认），但你测试时我只看日志。

## 请这样测试（关键）

1. 装本版，iPhone 蓝牙连仪表（QJ-037AD0），断开 AirPods
2. 打开「手把按键控制投屏（实验）」开关
3. 启动 CarPlay 出画
4. **把开关开着，依次按手把的 SELECT 和 ENTER 各几次**
5. 导出诊断日志发我

我会从日志里看：按 SELECT/ENTER 时到底触发了哪个命令、音量有没有变、音频路由是什么——从而判断能不能适配，或必须放弃。

## 前提与说明

iPhone 同一时刻媒体键只给一个目标：开启本功能时 AirPods 音乐会停止（iOS 机制）。本版**没有增加任何音乐控制功能**。

未签名 IPA，Sideloadly 等工具签名安装，沿用相同 Apple ID 与 Bundle ID 覆盖升级。安装后到 iPhone「设置 → 隐私与安全性 → 本地网络」允许 CarWithin。

本项目与 Apple、钱江及上游作者无官方关联。
