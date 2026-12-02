基于上游 CarWithin 1.0.7 的社区分支。新增钱江鸿150 7 寸仪表适配（亿连 EasyConn/PXC，channel=38501，800×480），并为所有 EasyConn/PXC 档位加入双通道心跳保活（CAR_CTRL / CAR_DATA 每 2 秒 `0x70000000`）与断线自动重连。

本 Release 同时提供 **iOS（IPA）** 与 **Android（APK）** 两个附件。

## 本次构建包含

### iOS

- 新增「钱江 → 钱江鸿150 7 寸（实验）」预设
- 补齐 PXC 握手应答：`0x10040 → 0x10041`、`0x10450` 时间同步、偶数未命名命令回 `cmd+1`、媒体配置后补发 `0x201D0 SWITCH_FRONT`
- 全系 PXC 档位双通道主动保活 + TCP reset 后自动重连

### Android

- 新增「钱江鸿150 7 寸（实验）」档位（800×480@30 FPS / 4 Mbps / H.264）
- 新增 EasyConn 会话实现：10930 探测、10922/10921/10920 反向通道、`0x10040 → 0x10041`、时间同步、偶数未命名命令回 `cmd+1`、`0x201D0 SWITCH_FRONT`
- 通过 mDNS（`_EasyConn._tcp.`）发现仪表，未收到应答时回退到网关地址
- 双通道主动保活 + TCP reset 后自动重连（连续 3 分钟无法恢复才停止）
- 台铃 / 极核档位同步启用双通道保活，原有握手与媒体协商逻辑保持不变
- 修正 `compileSdk` 指向未发布的 Android SDK Platform 37 的问题，改为 36

## 安装

### iOS

未签名 IPA，需用 Sideloadly 等工具自行签名安装。**沿用与现有版本相同的 Apple ID 与 Bundle ID**（`com.hanlinzhou.SameDeviceCarPlayPoC`）以便覆盖安装。

安装后请到「设置 → 隐私与安全性 → 本地网络」允许 CarWithin，否则会报 `NWError -65555 NoAuth`，表现为「连不上」。

### Android

下载 `CarWithin-Android.apk` 后在手机上允许「安装未知来源应用」。最低 Android 8.0（API 26）。发行包使用 Android 调试签名，因此可直接覆盖安装升级。

## 使用

### iOS

iPhone 加入仪表热点（名称与密码见仪表投屏二维码）→ 仪表停在投屏二维码页 → 强制退出「钱江智行」→ 在「当前输出」选「钱江 → 钱江鸿150 7 寸（实验）」→ 启动本机 CarPlay。

声音与触控仍在 iPhone 上完成。

### Android

手机在系统「设置 → WLAN」加入仪表热点 `QJ-xxxxxx` → 仪表停在「手机互联」二维码页 → 强制退出「钱江智行」→ CarWithin「当前输出」选「钱江鸿150 7 寸（实验）」→ 点「查找 EasyConn 仪表」→ 回首页「启动本机 CarLife」。

安卓版需要手机自带兼容的 CarLife 车联组件（首版以 OPPO Car+ 为测试环境）。

## 校验

`CarWithin-QJ-Hong150.ipa` 与 `CarWithin-Android.apk` 的 SHA256 会打印在构建日志中，可用 `shasum -a 256` 或 `certutil -hashfile` 核对。

## 说明

仓库已公开，完整改动说明见 [README-QJ-HONG150.md](README-QJ-HONG150.md)，构建方式见 [README-GITHUB-BUILD.md](README-GITHUB-BUILD.md)，安卓版细节见 [android/README.md](android/README.md)。

iOS 版的钱江鸿150 已在单台实车确认出画；安卓版为协议移植实现，尚未经过实车验证。

本项目与 Apple、钱江及上游作者无官方关联。
