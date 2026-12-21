# Release 签名说明

本仓库不包含任何 keystore、密码或签名配置。`assembleRelease` 必须由外部提供签名配置。

## 本地配置

1. 准备 release keystore，文件放在仓库外，例如：

   ```text
   %USERPROFILE%\.yousheng\yousheng-release.jks
   ```

2. 在仓库外创建 `%USERPROFILE%\.yousheng\release-signing.properties`：

   ```properties
   storeFile=C:/Users/YOUR_USER/.yousheng/yousheng-release.jks
   storePassword=YOUR_STORE_PASSWORD
   keyAlias=yousheng
   keyPassword=YOUR_KEY_PASSWORD
   ```

   推荐使用 ASCII 路径；当前版本使用 `Properties.load(InputStream)` 读取配置，非 ASCII 路径可能因字符集问题解析失败。

3. 构建：

   ```powershell
   .\gradlew.bat --no-daemon assembleRelease `
     "-PyoushengUpdateUrl=https://github.com/eSkallagrimsson/yousheng/releases/latest/download/version.json" `
     "-PyoushengSigningProperties=C:/Users/YOUR_USER/.yousheng/release-signing.properties"
   ```

   也可以通过环境变量 `YOUSHENG_SIGNING_PROPERTIES` 指定配置文件；默认读取
   `%USERPROFILE%/.yousheng/release-signing.properties`。

## 证书连续性

- v1.1.1 及此前发布包使用 debug 证书：`C=US, O=Android, CN=Android Debug`
- v1.1.2 起使用外部管理的 release 签名配置，并继续使用同一张证书，避免现有安装无法覆盖升级。
- 证书 SHA-256：`26:17:5D:D0:5E:DF:87:10:F8:3E:AA:09:2B:6B:EE:BF:11:C4:71:E8:53:FC:22:D1:A6:71:81:23:16:F6:7E:CC`
- 该证书仍是 Android Debug 主体，不应当作正式来源可信证明。若未来更换成独立正式证书，必须设计迁移方案，旧版签名无法被自动覆盖。

## CI / GitHub Actions

发布时通过仓库 Secrets 注入：

- `YOUSHENG_KEYSTORE_BASE64`：keystore 的 Base64 内容
- `YOUSHENG_STORE_PASSWORD`
- `YOUSHENG_KEY_ALIAS`
- `YOUSHENG_KEY_PASSWORD`

工作流在临时目录还原 keystore 并生成临时签名 properties，构建完成后清理。不要将 keystore、properties、密码提交到仓库或上传为 Release 资产。

## 发布前校验

```powershell
apksigner verify --print-certs app\build\outputs\apk\release\app-release.apk
aapt dump badging app\build\outputs\apk\release\app-release.apk
```

同时更新：

- `app/build.gradle` 的 versionCode / versionName（或用 Gradle 属性覆盖）
- GitHub Release 的 APK、`version.json`、`.sha256`
- 仓库 `apk/` 与根目录 `version.json`（供镜像回退使用）
- README、CHANGELOG、Release Notes 与合规说明
