# 构建产物与第三方组件说明

## 构建信息

| 项目 | 值 |
|---|---|
| 应用名 | 由声 / Yousheng |
| 包名 | `com.yousheng.app` |
| 版本名 | 1.1.2 |
| versionCode | 4 |
| 构建类型 | release 构建 + 外部 release 签名配置（延续 v1.1.1 证书以支持覆盖升级） |
| minSdk / targetSdk / compileSdk | 24 / 34 / 34 |

## 第三方组件

| 组件 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| AndroidX AppCompat | 1.6.1 | Apache 2.0 | 界面兼容 |
| AndroidX RecyclerView | 1.3.2 | Apache 2.0 | 列表 |
| OkHttp | 4.12.0 | Apache 2.0 | 网络请求 |
| AndroidX Media3 (ExoPlayer/Session/UI) | 1.4.1 | Apache 2.0 | 播放与媒体会话 |
| AndroidX Media | 1.6.0 | Apache 2.0 | 媒体兼容 |
| AndroidX WorkManager | 2.9.0 | Apache 2.0 | 后台下载/同步 |
| JUnit | 4.13.2 | Eclipse Public License 1.0 | 仅单元测试 |

未使用任何广告、第三方统计、崩溃上报或推送 SDK。

## 网络请求目标

运行时可能请求的域名包括：

- `music.163.com`：网易云搜索、播放解析、歌词、账号同步/写回
- `api.bilibili.com`、`www.bilibili.com`、B 站 CDN：搜索、收藏夹同步/写回与媒体
- 酷我、酷狗、QQ 音乐、5sing、Audius、Jamendo 等音源接口与对应媒体 CDN
- `github.com`、`raw.githubusercontent.com`、`gh-proxy.com`、`cdn.jsdelivr.net`：版本清单与更新包下载/镜像回退

具体可用域名随第三方接口变化；应用不把用户数据发送到项目作者自建服务器。

## 本地存储

| 位置 | 内容 | 卸载是否清除 |
|---|---|---|
| SharedPreferences | 设置、搜索历史、主题、同步映射、昵称、统计、更新设置 | 是 |
| `yousheng_library.db` | 收藏、历史、下载记录、歌单 | 是 |
| WebView 存储 | 登录平台 Cookie / 会话 | 是 |
| `Android/data/com.yousheng.app/files/update` | 更新安装包 | 是 |
| `Music/由声` | 用户主动下载的音频 | 否（系统媒体） |
| 应用缓存/分享目录 | 歌词分享卡片、封面缓存 | 是 |

## 权限

| 权限 | 用途 |
|---|---|
| `INTERNET`、`ACCESS_NETWORK_STATE` | 网络音源、同步与更新 |
| `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MEDIA_PLAYBACK` | 后台播放 |
| `POST_NOTIFICATIONS` | 播放控制通知（Android 13+） |
| `WAKE_LOCK` | 后台播放期间保持唤醒 |
| `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` | 本地音乐扫描 |
| `WRITE_EXTERNAL_STORAGE`（maxSdk 28） | 旧系统下载写入 |
| `REQUEST_INSTALL_PACKAGES` | 用户确认后的应用内更新 |

未申请定位、相机、麦克风、通讯录、短信权限。

## 在线更新安全

- 清单与 APK 地址必须为 HTTPS
- 安装前校验 64 位 SHA-256、包名、versionCode 与签名证书
- 支持缓存复用、断点续传与自动重试
- 默认清单地址为 GitHub Releases 的 `latest/download/version.json`；可用 `-PyoushengUpdateUrl` 覆盖

## 签名说明

v1.1.1 及此前发布包使用本机 Android debug 签名。v1.1.2 起，`assembleRelease` 需要外部提供的签名配置（见 `RELEASE-SIGNING.md`），并继续使用 v1.1.1 的同一张证书，以支持现有用户覆盖升级；更换签名会导致客户端签名校验和系统安装校验拒绝不同签名的安装包，需要单独设计迁移方案。

当前发布包（v1.1.2）及 v1.1.1 签名证书：

- 证书主体：`C=US, O=Android, CN=Android Debug`
- 证书 SHA-256：`26:17:5D:D0:5E:DF:87:10:F8:3E:AA:09:2B:6B:EE:BF:11:C4:71:E8:53:FC:22:D1:A6:71:81:23:16:F6:7E:CC`

该签名是 Android 调试签名，不能作为来源可信证明；请以本仓库发布页的 APK、SHA-256 与发布记录为准。
