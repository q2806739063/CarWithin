# CarWithin — 钱江鸿150 7 寸适配分支

基于 [xmz28/CarWithin](https://github.com/xmz28/CarWithin) 源码，新增钱江鸿150 7 寸仪表（QJMOTOR 鸿150， EasyConn / Carbit，modelid 38501）的实验性适配。

## 本分支改了什么

- 新增 `MotorcycleProfile.qjHong150`，菜单名「钱江鸿150 7 寸（实验）」，投屏窗口 800×480。
- 新增 `PxcConnection.Variant.qjHong150`：
  - 应答 `0x00010040` → `0x00010041`（实车日志显示仪表在此停摆）
  - 应答 `0x00010450` 时间同步
  - 偶数未命名命令回 `cmd+1`
  - 记录 P2C 通道并在媒体配置后补发 `0x000201D0 SWITCH_FRONT`
- 实车证据：10930 探测收到 `0x70000011 {"status":true}`；仪表反连 10922；自报 `channel=38501`、`sdkVersion=0.9.20.2`、RSA 身份被接受；原版因未回 `0x10041` 在 20 秒后超时「仪表未完成媒体协商」。

## 使用方法

1. iPhone 系统设置加入仪表热点 `QJ-xxxxxx`（密码见仪表投屏二维码，实测解析为 `pwd=88888888`）。
2. 仪表停在投屏二维码 / 手机互联页面。
3. 强制退出「钱江智行」App，避免占用端口。
4. CarWithin →「当前输出」选「钱江鸿150 7 寸（实验）」，仪表 IP 留空走网关（通常是 `192.168.2.1`）。
5. 启动本机 CarPlay，导出诊断日志。声音与操作留在 iPhone。

## 编译说明

本仓库**不包含 IPA，也不包含 MFi 配件认证身份**。源码可在 macOS + Xcode 下按上游 `SOURCE-BUILD.md` 编译：

```sh
python3 Tools/generate_project.py
xcodebuild -project TDSCarKit.xcodeproj -scheme TDSCarKit \
  -configuration Release -sdk iphoneos CODE_SIGNING_ALLOWED=NO \
  -derivedDataPath build/source
```

要用在自己设备上，需要在 Xcode 里配置自己的开发团队、Bundle ID 与签名；本机 CarPlay 会话还需要有效的配件身份。未签名包仍需按上游方式重签安装。

## 许可

沿用上游 AGPL-3.0-only；第三方声明见 `LICENSE`、`THIRD_PARTY_NOTICES.txt`、`LICENSES`。本分支仅添加协议适配代码，未包含任何上游未授权分发的身份或签名材料。
