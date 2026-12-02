# 用 GitHub Actions 编译 CarWithin 定制版

本仓库在作者 CarWithin **v1.0.7** 基础上加了钱江鸿150 7 寸仪表适配与全系 PXC 仪表的连接稳定性修复，并配置了 GitHub Actions 在 macOS runner 上自动编译出未签名 IPA。

改动内容见 [README-QJ-HONG150.md](README-QJ-HONG150.md)。

## 仓库里有什么

- **钱江鸿150 适配补丁**：`MotorcycleProfile` / `PxcConnection` / `ReceiverViewController`，菜单里是「钱江鸿150 7 寸（实验）」
- **双通道心跳与自动重连修复**：`PxcConnection` / `CfmotoOutput`
- **`.github/workflows/build-ipa.yml`**：macOS 编译 + 打包 IPA 的工作流
- **不含配件认证身份文件**：构建时从上游公开安装包提取，见下文

## 如何编译出 IPA

### 方式一：GitHub Actions（推荐，无需 Mac）

1. 把本仓库 fork 到你自己的账号，或直接使用本仓库。
2. 到 **Actions** 页签，手动点 **Run workflow**（或向 `main` 推送触发）。
3. 等 `Build CarWithin QJ Hong150 IPA` 跑完，通常 1–3 分钟。
4. 在本次运行的 **Artifacts** 里下载 `CarWithin-QJ-Hong150-unsigned`，解压得到 `CarWithin-QJ-Hong150.ipa`。

### 方式二：本地 macOS + Xcode

```sh
python3 Tools/generate_project.py
xcodebuild -project TDSCarKit.xcodeproj -scheme TDSCarKit \
  -configuration Release -sdk iphoneos \
  -arch arm64 \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO \
  -derivedDataPath build/source
```

需要 `python3` 与 Xcode。装到真机还要在 Xcode 里配置自己的开发团队、Bundle ID 与签名。

公开构建的 Bundle ID 必须是 `com.hanlinzhou.SameDeviceCarPlayPoC`，与官方包一致才能覆盖安装。

## 配件认证身份从哪来

本机 CarPlay 会话需要有效的配件认证身份（`certificate.p7b`、`leaf.cer`、`private.x963`）。这些文件**不在源码里，也不在 git 历史里**——上游 `SOURCE-BUILD.md` 明确要求它们不得提交到公开仓库。

工作流的做法是：在构建时从上游已公开发布的 [CarWithin 1.0.7 安装包](https://github.com/xmz28/CarWithin/releases/download/v1.0.7/CarWithin-1.0.7-unsigned.ipa) 中提取这三个文件，临时放入 `App/BundledIdentity/`，随后打包进 App。这与上游文档描述的「内置文件可以从安装包提取」一致，因此构建产物能够正常启动本机 CarPlay 会话。

本地编译时的准备方式见 [`App/BundledIdentity/README.md`](App/BundledIdentity/README.md)。

## 安装

1. 用 Sideloadly 等侧载工具签名安装 IPA。**沿用与现有版本相同的 Apple ID 和 Bundle ID**，否则无法覆盖安装。
2. 首次启动后，到 iPhone「设置 → 隐私与安全性 → 本地网络」允许 CarWithin。
   - 覆盖安装或重新签名后，这个权限常被重置
   - 若列表里没有 CarWithin，删除重装并接受首次弹窗
   - 漏掉这步会报 `Network.NWError -65555 NoAuth`，表现为「连不上」
3. 免费 Apple ID 签发的包 7 天后过期，重新用同一个 IPA、同一个账号签一次即可。

## 使用

### 钱江鸿150 7 寸

- iPhone 加入仪表热点（名称与密码见仪表投屏二维码）
- 仪表停在投屏二维码 / 手机互联页面
- 强制退出「钱江智行」App，避免占用投屏端口
- CarWithin「当前输出」选「钱江 → 钱江鸿150 7 寸（实验）」
- 「输出设置」里仪表 IP 留空，走网关（该车实测为 `192.168.2.1`）
- 启动本机 CarPlay

### 其他 EasyConn/PXC 车型

双通道心跳与自动重连对所有 PXC/EasyConn 档位生效，直接选择对应车型的预设即可，无需额外设置。

## 排查

| 现象 | 原因与处理 |
| --- | --- |
| `Network.NWError -65555 NoAuth` | iOS 本地网络权限未授予，开启「设置 → 隐私与安全性 → 本地网络 → CarWithin」 |
| 停在「仪表未完成媒体协商」 | 选错了预设档位；钱江鸿150 必须用「钱江鸿150 7 寸（实验）」 |
| 出画后周期性断开 | 旧版本无心跳修复。日志出现「双通道保活已开启」即为新版本；固件看门狗行为无法 100% 保证消除，但会自动重连恢复 |
| 探测无应答 | 仪表当时没停在投屏页，或仪表 IP 不正确。检查仪表页面状态后重试 |

诊断日志从「设置 → 诊断与实验 → 日志 → 复制日志」导出，提交前请自行遮挡无关个人信息。

## 已知限制

- 双通道心跳针对固件看门狗，来自 MOTO-HUB 对同协议仪表的实测修复思路；不同车型固件是否完全兼容仍需实车验证。即使心跳未能阻止 reset，自动重连也会尝试恢复画面。
- 源码编译出的 IPA 与官方包一样需要自行签名。
- 覆盖安装或换签名后，iOS 可能重置「本地网络」权限，需重新允许。
- 自行车骑行中请勿操作手机；投影画面与操作都在手机上，注意安全。

## 许可

沿用上游 AGPL-3.0-only。第三方声明见 `LICENSE`、`THIRD_PARTY_NOTICES.txt`、`LICENSES`。
