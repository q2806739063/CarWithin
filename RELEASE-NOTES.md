基于上游 CarWithin 1.0.9 源码的社区分支，保留钱江鸿150 全部定制。

## 本版功能特点（v1.7 · 修复 v1.6 启动闪退）

**修复**：v1.6 引入的「实时活动 Widget」在侧载环境下会导致 App 启动即闪退。本版已移除 Widget 扩展与实时活动代码，其余功能与 v1.6 相同。

### 从上游移植的功能

- 仪表自动启动（实验，默认关闭）：支持春风 5/6.2 寸、极核、九号、台铃 4.3 寸、首驱 4.3 寸
- 浏览器回连增强：超时重试、回连优先请求新画面、视频源中断后台恢复
- iPhone 快捷指令：车辆蓝牙连接时自动打开 CarWithin
- 大批新车型档位：NS150GX（25 款）、赛科龙 RT150E、凯越系列、春风 500SR、无极 SR150C 等
- 首帧与 ANT 修复、蓝牙音频路由修正

### 保留的定制功能

- 钱江鸿150 7 寸档位（800×480 EasyConn/PXC，channel=38501）
- 全系 PXC 双通道保活 + 断线自动重连
- PXC 握手补齐（0x10041 / 时间同步 / 0x201D0 SWITCH_FRONT）
- 手把按键抓包诊断（v1.5，默认关闭）

## 安装

未签名 IPA，Sideloadly 等工具签名安装，沿用相同 Apple ID 与 Bundle ID（`com.hanlinzhou.SameDeviceCarPlayPoC`）覆盖升级。安装后到 iPhone「设置 → 隐私与安全性 → 本地网络」允许 CarWithin。

## 使用

iPhone 加入仪表热点 → 仪表停在投屏二维码页 → 强制退出官方 App → 「当前输出」选「钱江 → 钱江鸿150 7 寸（实验）」→ 启动本机 CarPlay。

手把按键开关保持关闭即可（钱江仪表不发送标准蓝牙媒体键，实测无法控制界面）。

## 说明

完整改动见 [README-QJ-HONG150.md](https://github.com/q2806739063/CarWithin-QJ-Hong150/blob/main/README-QJ-HONG150.md)。本项目与 Apple、钱江及上游作者无官方关联。
