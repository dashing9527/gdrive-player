# Contributing to GDrive Player

感谢你对 GDrive Player 的关注！欢迎提交 Issue、功能建议、Bug 修复或参与跨平台（如 iOS）移植。

## 开发环境准备

- **JDK**：17
- **Android SDK**：`compileSdk = 34`、`minSdk = 26`、`targetSdk = 34`
- **Gradle**：8.14+（建议使用项目内置 Gradle Wrapper）
- **OAuth 配置**：
  1. 复制根目录下的 `local.properties.example` 为 `local.properties`（已被 `.gitignore` 忽略）。
  2. 在 `local.properties` 中填入你自己申请的 Android 类型 Google OAuth 2.0 Client ID（详见 [README.md](README.md#oauth-20-client-id-配置指南)）。

## 本地验证

提交 PR 前请至少在本地跑通单元测试与 Debug 构建：

```bash
./gradlew testDebugUnitTest assembleDebug
```

## 安全与隐私规范

- **严禁提交任何敏感信息**：包括但不限于真实的 OAuth Client ID / Client Secret、签名密钥（`.keystore` / `.jks` / 密码）、个人账号邮箱、Google Cloud 项目 ID 或本机绝对路径。
- 所有本地配置均应放入 `local.properties` 或通过 `-P` 构建参数注入。
- 本项目坚持「手机直连 Google Drive API、仅申请 `drive.readonly` 只读权限、无第三方中转服务器」的原则，不接受引入额外写权限或云端上报的改动。

## 提交与 Pull Request 建议

- 每个 PR 尽量聚焦单一主题（一个功能或一个 Bug 修复），说明改动原因、验证方式及是否影响现有数据结构。
- 若改动涉及云盘协议、`DrivePlayer/vinyl.json` 格式、自然章节排序或分页规则，请同步更新 [docs/PROTOCOL_AND_DATA_SPEC.md](docs/PROTOCOL_AND_DATA_SPEC.md)，便于后续 iOS 等客户端保持一致。
- 涉及用户可感知变更时，请同步更新 `README.md`。
