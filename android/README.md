# CarWithin Android

**简体中文** · [English](README.en.md) · [CarWithin 项目首页](../README.md)

CarWithin 在同一台 Android 手机上接收系统 CarLife 画面，支持手机预览、触控回传和仪表投屏。

## 下载与安装

从 [GitHub Releases](https://github.com/q2806739063/CarWithin-QJ-Hong150/releases/tag/v1.0-qj-hong150) 下载 `CarWithin-Android.apk`，在手机上打开 APK 并按系统提示安装。最低安装目标为 Android 8.0（API 26）。同机 CarLife 还需要手机自带兼容的车联组件，首版以 OPPO Car+ 为测试环境。其他手机、系统版本和 Car+ 版本需要独立验证。

## 开始使用

1. 打开手机 Wi-Fi，让仪表进入其投屏或导航互联模式。
2. 在 CarWithin 首页打开「当前输出」，选择仪表类型，扫描并连接自己的仪表。首次扫描按系统提示授予附近设备或位置权限。
3. 回首页点「启动本机 CarLife」。进入 Car+ 后可回 CarWithin 查看界面或切换全屏。应用会向已连接的仪表发送画面，后续启动也会尝试重连上次成功连接的仪表。
4. 无画面时，从「当前输出」先测试动态测试图。使用结束后，在首页停止 CarLife。

「设置 → 画面帧率」可选 20、25 或 30 FPS，用于本机 CarLife 和九号 5 寸。实际帧率取决于手机和仪表。其他仪表沿用各自的投屏预设。

## 钱江鸿150 7 寸（实验）

钱江鸿150 使用亿连（EasyConn / Carbit）PXC 方案，型号 `modelid=38501`，仪表自报 `channel=38501`、`sdkVersion=0.9.20.2`，画面 800×480。

该仪表与九号、台铃不同：**仪表自身就是 Wi-Fi 热点**，手机不通过 Wi-Fi Direct 连接，而是加入仪表热点后由 CarWithin 用 mDNS（`_EasyConn._tcp.`）发现仪表。

操作顺序：

1. 在系统「设置 → WLAN」加入仪表热点 `QJ-xxxxxx`，密码见仪表投屏二维码。
2. 仪表停在「手机互联」二维码页，强制退出「钱江智行」（它会占用 10920–10922 端口）。
3. CarWithin「当前输出」选择「钱江鸿150 7 寸（实验）」，点「查找 EasyConn 仪表」。未收到 mDNS 应答时改用网关地址。
4. 回首页点「启动本机 CarLife」。

协议实现要点：

- 手机监听 10922（控制）、10921（媒体）、10920（视频），并先向仪表 10930 发 `0x70000010` 探测，等 `{"status":true}` 的 `0x70000011` 应答。
- 应答仪表的 `0x00010040`（回 `0x00010041`）、时间同步 `0x00010450`，以及未命名的偶数命令（回 `command + 1`）。
- 媒体配置回 `0x11` 时按仪表自报尺寸对齐，并在 P2C 通道补发 `0x000201d0 SWITCH_FRONT`。
- **双通道保活**：CAR_CTRL / CAR_DATA 任一通道空闲数秒后固件会主动 reset TCP，CarWithin 每 2 秒在两条通道上各发一次 `0x70000000` 空帧；断线后自动重连，连续 3 分钟无法恢复才停止。

安卓版的钱江档位为移植实现，尚未经过实车验证。日志在「诊断与实验 → 连接日志」。

## 兼容性

| 设备或功能 | 验证范围 |
|---|---|
| OPPO PHB110，Android 16 | 已验证本机 CarLife 出画与触控 |
| 九号 KZ110 5 寸 | 已验证 OPPO 同机 CarLife 到仪表出画 |
| 九号 7 寸、九号 4.3 寸 | 实验模式，待对应仪表验证 |
| 台铃 4.3 寸、极核 6.2 寸 | 已接入协议预设，待 CarWithin 真机验证 |
| 钱江鸿150 7 寸 | 协议移植完成，待实车验证 |

## 从源码构建

用 Android Studio 打开本目录。需要 JDK 21 和 Android SDK 37。首次构建由 Gradle Wrapper 下载对应版本和依赖。

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

Linux 或 macOS 使用 ./gradlew，参数相同。Debug APK 位于 app/build/outputs/apk/debug/。应用版本和构建号定义在 app/build.gradle.kts。

### 签名

发行包默认使用 Android 调试签名，因此 APK 始终可安装、可覆盖升级。发布者若要使用自己的私钥，在本目录放置 `keystore.properties`：

```properties
storeFile=carwithin-release.jks
storePassword=...
keyAlias=carwithin
keyPassword=...
```

存在该文件时 `assembleRelease` 会改用这把私钥签名。

### CI 构建

仓库提供两个 GitHub Actions 工作流：

- `build-apk.yml`：拉取代码并执行 `assembleRelease`，把 APK 作为构件上传。
- `publish-apk-release.yml`：构建 APK 并上传到指定 Release 作为附件。

两者都在 `ubuntu-latest` 上运行，使用 JDK 21 与 Android SDK 37。

Android 的「关于 → 检查更新」从仓库 Latest 读取 update.json。独立发布且不标记 Latest 的 Android 包请从 Releases 手动下载。

代码按仓库的 [AGPL-3.0](../LICENSE) 发布。复用模块和第三方文本见 [Android 第三方声明](THIRD_PARTY_NOTICES.md)。
