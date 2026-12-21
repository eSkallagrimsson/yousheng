# 由声 · Yousheng

**非官方的多源音乐播放器 · Android 原生（Java + Media3 / ExoPlayer）**

> 本项目仅供个人学习、技术研究与互操作演示，与任何音乐平台均无关联。仓库不托管任何音乐、歌词或封面内容；请仅访问和使用你有权访问的内容，并遵守所在地区法律与平台条款。详见 [DISCLAIMER.md](DISCLAIMER.md) 与 [COMPLIANCE.md](COMPLIANCE.md)。

![Version](https://img.shields.io/badge/version-1.1.2-2fd3c6)
![Android](https://img.shields.io/badge/Android-7.0%2B-3ddc84)
![License](https://img.shields.io/badge/license-MIT-lightgrey)

[下载最新版 APK](https://github.com/eSkallagrimsson/yousheng/releases/latest) · [问题反馈](https://github.com/eSkallagrimsson/yousheng/issues)

**当前版本**：v1.1.2（versionCode 4）  
**包名**：`com.yousheng.app`  
**系统要求**：Android 7.0（API 24）及以上 · targetSdk 34

---

## 这是什么

「由声」是一个把多个来源的搜索、播放、歌词、收藏、歌单、下载和账号同步集中到一个界面的 Android 音乐播放器。

它不内置音源内容，也不与任何平台合作或关联。应用只负责把用户输入的搜索和账号数据请求到第三方网络接口，并把结果显示、播放和管理。

## 功能

### 搜索与发现
- 多来源搜索：酷我、哔哩哔哩、网易云、QQ 音乐、酷狗、Audius、5sing、Jamendo（可在设置中分别启用）
- 渐进式搜索：哪个来源先返回就先显示，不等待全部来源
- 来源、时长筛选与相关度/标题/时长排序
- 同曲多源合并，长按可切换音源
- 搜索历史、热门搜索圆角标签，支持单条删除与清空
- 发现页：今日推荐（12 首短批次）、每日推荐（30 首，可换一批）、排行榜
- 唱片架：真实歌单封面、标题、播放量预加载与按天缓存，加载时骨架占位

### 播放
- Media3 ExoPlayer 播放，前台服务 + 媒体通知 + 锁屏控制
- 播放队列底部面板：拖动排序、左滑移除与撤销、清空撤销、下拉关闭、下一首播放、加入队列
- 歌词底部面板：当前行跟随、点击关闭、播放切歌后标题与正文同步
- 倍速 0.75x–2x、睡眠定时、均衡器预设
- 随机/列表循环/单曲循环、播放状态持久化
- 歌词：LRC 解析、逐行高亮、点击跳转、手动滚动暂停自动居中、时间偏移
- 网易云翻译/罗马音歌词（网易云提示 `tlyric`/`romalrc` 时显示）
- 播放解析与缓冲状态提示、失败重试与换源
- 封面主色动态配色、分组底部“更多”面板
- 歌词分享卡片：深色/浅色模板、生成前预览、保存到相册
- 仅 Wi-Fi 预取下一首

### 资料库
- 收藏、最近播放、本地音乐扫描
- 歌单：新建、重命名、删除、添加歌曲、批量移除、随机播放全部、长按拖动排序
- 下载：后台任务进度、暂停/继续、失败重试、文件大小、文件位置、打开播放、删除文件与记录、8 秒撤销
- 本地音频导入与歌单 JSON 导入导出（不覆盖已有歌单）
- 备份与恢复：导出/恢复 JSON
- 设置：搜索、主题（深色/浅色/跟随系统）、音质偏好、同步范围、缓存清理、诊断日志

### 账号与同步
- WebView 登录：网易云、哔哩哔哩、QQ 音乐、酷狗、酷我、5sing
- 网易云：同步歌单、喜欢的歌曲、听歌记录
- 哔哩哔哩：同步收藏夹、观看记录
- 同步进度、当前歌单、取消、上次同步时间、同步日志
- 同步歌单可在本地添加、移除、排序、重命名；本地新增歌曲会保留
- 用户主动确认后，手动把网易云/B 站同步歌单修改写回云端
- 网易云收藏变化可手动写回；本地取消收藏有覆盖状态，不会被同步补回
- 同步范围可单独开关网易云/哔哩哔哩

> 账号同步和写回依赖平台接口，可能随时变化；写回操作会修改云端数据，请自行确认后再使用。建议先备份或使用测试账号。

### 界面与多端
- 浅色/深色/跟随系统主题
- 横屏和平板播放页双栏布局
- 宽屏主页面居中限宽
- 列表与按钮适配大字号、48dp 触控区与基础朗读描述
- 页面转场动画、圆角卡片、底部弹层

### 在线更新
- 启动后自动静默检查（12 小时内最多一次）
- 支持“跳过此版本”，手动检查仍可再次看到
- 清单要求 HTTPS；下载后校验 SHA-256、包名、versionCode 与签名证书
- 已缓存的合法 APK 直接安装；下载支持断点续传与自动重试
- 首次安装权限授权后，返回应用自动继续安装
- 默认清单地址：`https://github.com/eSkallagrimsson/yousheng/releases/latest/download/version.json`
- 可通过构建参数覆盖：`-PyoushengUpdateUrl=https://.../version.json`

`version.json` 格式：

```json
{
  "versionCode": 4,
  "versionName": "1.1.2",
  "apkUrl": "Yousheng-v1.1.2.apk",
  "sha256": "<64位SHA-256>",
  "changelog": "新增与修复内容"
}
```

`apkUrl` 支持相对文件名或绝对 HTTPS URL。客户端在 GitHub 直连失败时会尝试 GitHub 镜像（`apkUrlMirror`、gh-proxy、jsDelivr）并在安装前继续校验 SHA-256 与签名。

## 构建

需要 JDK 17、Android SDK 34。项目使用 Gradle 8.7：

```powershell
.\gradlew.bat --no-daemon testDebugUnitTest assembleDebug
```

APK 输出：`app/build/outputs/apk/debug/app-debug.apk`

指定更新清单地址：

```powershell
.\gradlew.bat --no-daemon assembleDebug -PyoushengUpdateUrl=https://example.com/yousheng/version.json
```

## 项目结构

- `app/src/main/java/com/yousheng/app/`：应用代码
- `app/src/main/res/`：布局与资源
- `app/src/test/`：JVM 单元测试
- `tools/`：图标生成脚本
- `.github/workflows/android.yml`：CI 测试与构建

## 隐私与权限

详见 [BUILD-INFO.md](BUILD-INFO.md)、[SECURITY.md](SECURITY.md) 与 [COMPATIBILITY.md](COMPATIBILITY.md)。

- 收藏、历史、歌单、搜索历史、登录 Cookie 保存在设备本地；
- 诊断日志只在本机，由用户主动分享；
- 应用不集成广告、统计、崩溃上报 SDK；
- 需要网络、前台播放、通知、音频读取与安装更新权限。

## 法律与合规

- 本项目不提供任何内容授权，也不保证第三方接口的合法性、稳定性或持续可用性。
- 请勿用于商业用途、批量抓取、盗版传播或任何侵权用途。
- 权利人如认为本仓库存在问题，请通过 Issues 联系，我们会及时处理。
- 完整说明见 [DISCLAIMER.md](DISCLAIMER.md)、[COMPLIANCE.md](COMPLIANCE.md)。

## 许可证

本项目代码采用 [MIT License](LICENSE)。第三方依赖与运行时访问的服务/内容受各自许可证和条款约束；MIT 许可证不授予任何第三方音乐、歌词、封面或商标权利。
