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

## 双通道心跳修复（第二版）

参照 ridedaemon-lib 的做法，对 `qjHong150` 变体启用主动保活：

- 两条 10922 控制连接（CAR_CTRL 收到 `0x10000`、CAR_DATA 收到 `0x20000`）都记录 socket
- 每 2 秒在两条连接上各发一次 `0x70000000` 空帧（与 MOTO-HUB 的 `PxcHeartbeat` 一致）
- 断开连接或会话结束时取消定时器并清空引用
- 该变体断线后自动重连（与 NS150LA 一致），避免一次 reset 后彻底停投
- 只影响「钱江鸿150 7 寸（实验）」，其他已验证车型字节行为不变

## 已知限制

- 双通道心跳针对固件看门狗，来自 MOTO-HUB 对 800NK/MTX800 的实测修复思路；钱江鸿150 是否同样生效需要实车验证。
- 源码编译出的 IPA 与官方包一样需要自行签名；免费 Apple ID 签发的包 7 天后过期，需重签。
- 源码编译出的 IPA 与官方包一样需要自行签名；免费 Apple ID 签发的包 7 天后过期，需重签。
- MFi 身份文件仅供你自己在本人的车上编译测试使用，请勿公开分发。

## 许可

沿用上游 AGPL-3.0-only。第三方声明见 `LICENSE`、`THIRD_PARTY_NOTICES.txt`、`LICENSES`。
