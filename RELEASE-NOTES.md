基于上游 CarWithin 1.0.7 的社区分支。新增钱江鸿150 7 寸仪表适配（亿连 EasyConn/PXC，channel=38501，800×480），为所有 EasyConn/PXC 档位加入双通道心跳保活（CAR_CTRL / CAR_DATA 每 2 秒 `0x70000000`）与断线自动重连。

**本次更新新增「手把按键控制投屏」实验功能。**

## 本次构建包含

- 新增「钱江 → 钱江鸿150 7 寸（实验）」预设
- 补齐 PXC 握手应答：`0x10040 → 0x10041`、`0x10450` 时间同步、偶数未命名命令回 `cmd+1`、媒体配置后补发 `0x201D0 SWITCH_FRONT`
- 全系 PXC 档位双通道主动保活 + TCP reset 后自动重连
- **手把按键控制投屏（实验，默认关闭）**：在「设置 → 后台与手把按键」打开后，用摩托车手把的媒体键控制 CarPlay 界面：
  - ◀ / ▶ 单击 = 光标上 / 下
  - ★（播放/暂停键）单击 = 确认
  - 双击 ◀ / ▶ = 返回 / 主页
  - 原理是让 App 成为 iPhone 的「正在播放」以接收蓝牙 AVRCP 媒体键，因此**开启后 iPhone 上其它音乐 App 会被暂停**；不需要时把开关关掉即可恢复

## 安装

未签名 IPA，需用 Sideloadly 等工具自行签名安装。**沿用与现有版本相同的 Apple ID 与 Bundle ID**（`com.hanlinzhou.SameDeviceCarPlayPoC`）以便覆盖安装。

安装后请到「设置 → 隐私与安全性 → 本地网络」允许 CarWithin，否则会报 `NWError -65555 NoAuth`，表现为「连不上」。

## 使用

iPhone 加入仪表热点（名称与密码见仪表投屏二维码）→ 仪表停在投屏二维码页 → 强制退出「钱江智行」→ 在「当前输出」选「钱江 → 钱江鸿150 7 寸（实验）」→ 启动本机 CarPlay。

- 声音与触控默认仍在 iPhone 上完成。
- 需要手把键控制界面时，再到「设置 → 后台与手把按键」打开开关（会暂停 iPhone 上的音乐）。
- 长按确认键在仪表盘 / 投屏界面之间切换是仪表固件功能，不受本 App 影响。

## 校验

`CarWithin-QJ-Hong150.ipa` 的 SHA256 会打印在构建日志中，可用 `shasum -a 256` 或 `certutil -hashfile` 核对。

## 说明

仓库已公开，完整改动说明见 [README-QJ-HONG150.md](README-QJ-HONG150.md)，构建方式见 [README-GITHUB-BUILD.md](README-GITHUB-BUILD.md)。

iOS 版的钱江鸿150 已在单台实车确认出画；手把按键功能为实验性，需实车验证按键映射是否匹配你的车型。

本项目与 Apple、钱江及上游作者无官方关联。
