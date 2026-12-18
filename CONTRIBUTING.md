# 贡献指南

1. 使用 JDK 17 与 Android SDK 34。
2. 提交前运行：
   ```powershell
   .\gradlew.bat --no-daemon testDebugUnitTest assembleDebug
   ```
3. 修改前先阅读 [DISCLAIMER.md](DISCLAIMER.md) 与 [COMPLIANCE.md](COMPLIANCE.md)，不要在代码中加入付费内容破解、硬编码凭据、用户数据上传或隐蔽统计。
4. 不要提交 `local.properties`、`.gradle`、`build`、APK、日志、数据库、Cookie、`*.jks`/`*.keystore` 等文件。
5. 提交第三方内容相关代码时，请确认其许可和平台条款允许，并在 PR 中说明用途与风险。
