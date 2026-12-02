# App/BundledIdentity

配件认证身份文件（`certificate.p7b`、`leaf.cer`、`private.x963`）**不会**提交到本仓库。

它们属于 Apple 的配件认证凭据，不在 CarWithin 代码许可证的授权范围内；上游 `SOURCE-BUILD.md`
也明确要求本地身份文件不得提交到公开仓库。

本仓库的 GitHub Actions 工作流会在**构建时**从上游已公开发布的
[CarWithin 1.0.7 安装包](https://github.com/xmz28/CarWithin/releases/download/v1.0.7/CarWithin-1.0.7-unsigned.ipa)
中提取这三个文件并临时放到本目录，随后打包进 App。这与上游文档描述的「内置文件可以从安装包提取」
做法一致，构建产物因此能够正常启动本机 CarPlay 会话。

## 本地编译时如何提供身份

如果你在 macOS 上本地编译，需要自己准备身份文件：

1. 从上游已发布的安装包中提取这三个文件（它们位于 `Payload/TDSCarKit.app/`）；
2. 放入本目录 `App/BundledIdentity/`；
3. 再运行 `python3 Tools/generate_project.py` 生成工程并编译。

也可以不放入文件：App 启动后通过 `Documents/IdentityImport` 导入 Keychain。

没有身份仍可编译，但实际建立本机 CarPlay 连接需要有效身份。
