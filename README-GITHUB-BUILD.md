# 用 GitHub Actions 编译 CarWithin 鸿150 定制版

这个仓库在作者 CarWithin 1.0.7 基础上加了钱江鸿150 7 寸仪表适配，并在 GitHub Actions 上自动编译出未签名 IPA。

## 已包含的内容

- `App/BundledIdentity/` 下的三个 MFi 身份文件（从官方 1.0.7 IPA 提取，用于本机 CarPlay 认证）
- 钱江鸿150 适配补丁（`MotorcycleProfile` / `PxcConnection` / `ReceiverViewController`，菜单里是「钱江鸿150 7 寸（实验）」）
- `.github/workflows/build-ipa.yml`：macOS 编译 + 打包 IPA 工作流

## 如何编译出 IPA

1. 在 GitHub 网页新建一个空仓库（建议 private，避免公开分发身份文件），不要勾选初始化 README。
2. 在本目录执行（把地址换成你自己的仓库）：

   ```sh
   git init
   git add .
   git commit -m "CarWithin QJ Hong150 build"
   git remote add origin https://github.com/<你的账号>/<仓库名>.git
   git push -u origin main
   ```

3. 到仓库的 **Actions** 页，等 `Build CarWithin QJ Hong150 IPA` 跑完（约 3–8 分钟）。
4. 在本次运行的 **Artifacts** 里下载 `CarWithin-QJ-Hong150-unsigned`，解压得到 IPA。
5. 用 Sideloadly 签名安装到 iPhone。Bundle ID 用 `com.hanlinzhou.SameDeviceCarPlayPoC`，和你现有版本保持一致即可覆盖安装。

## 使用

- iPhone 加入仪表热点 `QJ-xxxxxx`（密码见仪表投屏二维码，实测为 `88888888`）
- 仪表停在手机互联二维码页，退出钱江智行
- CarWithin「当前输出」选「钱江鸿150 7 寸（实验）」，仪表 IP 留空走网关 `192.168.2.1`
- 启动本机 CarPlay

## 通用双通道心跳与自动重连（第三版）

参照 ridedaemon-lib 的做法，把原先只给 `qjHong150` 的保活能力扩展到**所有 EasyConn / PXC 仪表档位**：

- 10922 上收到 `0x10000` 的 CAR_CTRL、收到 `0x20000` 的 CAR_DATA 都登记为主动保活目标
- 每 2 秒在已登记的连接上各发一次 `0x70000000` 空帧（与 MOTO-HUB 的 `PxcHeartbeat` 一致）
- 同一 socket 被多条逻辑通道引用时自动去重；断开或会话结束时取消定时器并清空引用
- 所有 PXC/EasyConn 输出 TCP reset 后自动重连，连续 3 分钟无法恢复才停止
- P2C 的 `0x201D0 SWITCH_FRONT` 仍只给原本需要它的 NS125LA / 钱江鸿150 变体，其他车型的控制面行为不变
- 非 EasyConn/PXC 输出（浏览器、AirPlay、CarLife、Yunmo、ThinkerRide、首驱、Erya 等）不使用 `PxcConnection`，不受本次修改影响

日志中会出现：

```text
双通道保活已开启（每 2 秒，CAR_CTRL/CAR_DATA）
```

## 已知限制

- 主动心跳针对固件看门狗，来自 MOTO-HUB 对同协议仪表的实测修复思路；不同车型固件是否完全兼容仍需实车验证。即使心跳未能阻止 reset，自动重连也会尝试恢复画面。
- 源码编译出的 IPA 与官方包一样需要自行签名；免费 Apple ID 签发的包 7 天后过期，需重签。
- 覆盖安装或换签名后，iOS 可能重置「本地网络」权限；若日志出现 `NWError -65555 NoAuth`，到「设置 → 隐私与安全性 → 本地网络」重新允许 CarWithin，必要时删除重装并接受权限弹窗。
- MFi 身份文件仅供你自己在本人的车上编译测试使用，请勿公开分发。

## 许可

沿用上游 AGPL-3.0-only。第三方声明见 `LICENSE`、`THIRD_PARTY_NOTICES.txt`、`LICENSES`。
