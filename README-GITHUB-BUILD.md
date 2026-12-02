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

## 已知限制

- 此补丁解决了「能否出画」。实车显示约 6–8 秒后仪表会主动断开 TCP（errno 54），这是 EasyConn/PXC 部分固件的看门狗行为，升仕 368G、春风 450NK、五羊本田 NWT150 同样存在，尚未修复。
- 源码编译出的 IPA 与官方包一样需要自行签名；免费 Apple ID 签发的包 7 天后过期，需重签。
- MFi 身份文件仅供你自己在本人的车上编译测试使用，请勿公开分发。

## 许可

沿用上游 AGPL-3.0-only。第三方声明见 `LICENSE`、`THIRD_PARTY_NOTICES.txt`、`LICENSES`。
