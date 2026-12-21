# 系统兼容性说明

由声面向 Android 7.0（API 24）及以上设备，针对华为 / 荣耀（EMUI、HarmonyOS）与 OPPO / 一加 / 真我（ColorOS）等厂商系统做了差异化加固。

## 已覆盖的兼容点

### 1. 安装与在线更新
- Android 8+ 先检查并申请「安装未知应用」权限，授权返回后自动继续安装。
- 系统设置页入口不可用时，回退到应用详情页。
- APK 通过 FileProvider 授权；同时兼容 `ACTION_VIEW` 与 `ACTION_INSTALL_PACKAGE` 安装器。
- FileProvider 同时配置外部与内部更新目录，外部存储不可用时仍能安装。
- 安装前校验 SHA-256、包名、versionCode 与签名证书；签名校验同时兼容 `SigningInfo` 与旧版 `signatures` 字段。

### 2. 存储与本地音乐
- Android 13+ 单独申请 `READ_MEDIA_AUDIO`；Android 12 及以下申请 `READ_EXTERNAL_STORAGE`；Android 8/9 同时申请 `WRITE_EXTERNAL_STORAGE`。
- 用户进入本地音乐时按需申请权限；永久拒绝后提供「去设置」入口。
- 下载写入：
  - Android 10+ 使用 MediaStore `RELATIVE_PATH` + `IS_PENDING`；
  - Android 9 及以下使用公共 Music/由声 目录并触发媒体扫描。
- 下载管理兼容 Android 10+ 的 MediaStore 查询路径。

### 3. 后台播放与通知
- Android 13+ 单独申请 `POST_NOTIFICATIONS`，拒绝后不阻塞播放，但提示通知可能不显示。
- Android 10+ 启动前台服务时显式指定 `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK`。
- 通知渠道设置低打扰、无声音、公共锁屏可见性与不显示角标。
- MediaSession 与音频焦点继续负责耳机、蓝牙和锁屏控制。

### 4. WebView 登录
- 不再固定为某一台 Pixel 的 UA，改为使用当前设备 WebView UA 并移除 `; wv` 标记，降低厂商 WebView 差异导致的登录风控。
- 保存 Cookie 前调用 `CookieManager.flush()`，避免部分系统尚未落盘导致登录态丢失。
- 启用 DOM Storage、第三方 Cookie（异常时安全降级）、WebChromeClient 和 WebView 返回键回退。

### 5. 凭证与网络
- 登录 Cookie 使用 Android Keystore AES-256-GCM 加密存储，旧明文自动迁移。
- `allowBackup=false`，避免凭证随云备份或换机迁移。
- 默认禁止明文流量，仅对仍返回 HTTP 播放地址的旧音源域名保留显式例外。
- 诊断日志对 Cookie、Token、Authorization 等字段脱敏。

### 6. 各厂商后台策略提示
设置 → 数据与高级 → 后台运行与电池优化，提供：

- 电池优化设置入口
- 通知设置入口
- 应用详情入口
- 华为 / 荣耀、OPPO / 一加 / 真我、小米 / Redmi、vivo / iQOO 的差异说明

## 仍需注意

- 厂商的「自启动」「关联启动」「后台高耗电」「省电策略」属于系统级设置，应用内只能提供入口与说明，不能自动替用户放行。
- 部分厂商在安装签名与旧版本不同、或安装非商店 APK 时会显示额外安全确认，这是系统行为。
- 少数旧音源仍依赖 HTTP，网络安全配置中保留了明确域名例外，后续应继续迁移。
- 真机主要验证环境为华为设备；OPPO、一加、真我、小米、vivo 建议在发布前各补一次安装、后台播放、登录和通知的回归测试。
