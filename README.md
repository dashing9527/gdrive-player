# GDrive Player · 个人谷歌云盘听书与影音播放器 (Google Drive Audiobook & Media Player)

[简体中文](README.md) | [English](README.en.md)

一款面向个人自用的开源 Android 原生 Google 云盘（Google Drive）媒体播放器。手机直连 Google 官方 API，不经过任何第三方中转服务器，仅申请只读权限（`drive.readonly`）。

## 核心功能

- **Google OAuth 2.0 PKCE 登录 / 退出**：支持自定义 OAuth Client ID（推荐通过 `local.properties` 或构建参数 `-POAUTH_CLIENT_ID` 在编译期注入以注册 Android 反向 Scheme；也支持 `assets/oauth_config.json` 与 App 内设置页配合桌面客户端 `LOOPBACK` 模式使用），无需 Client Secret，自动刷新访问令牌。
- **有声小说书架与自然章节连播**：一键扫描云盘目录成书，每本书独立记忆进度互不覆盖；支持中英文数字自然排序（`第2章` < `第10章`、`ch5` < `ch51`）、已听完标记与「从最新未听开始」；全入口自动翻页展开完整目录队列（最高 5000 集），播完自动连播下一集。
- **黑胶唱片人物图轮换与预览**：支持云盘 `DrivePlayer/vinyl.json` 映射与「自动匹配云盘图片文件夹」模糊打分模式，多图按设定间隔轮换并在大唱片、迷你条、通知栏与锁屏实时同步（通知栏/锁屏 1:1 偏上防变形裁切），点击大唱片支持全屏双指缩放与左右滑动预览。
- **自动预缓存与离线缓存**：播放音频时后台串行自动预缓存下一集及后续章节（默认开、后续 5 集、仅 Wi-Fi，可配 0~10 集与移动网络开关），切集经 `ResolvingDataSource` 无缝命中本地缓存，支持单集/后 5 集/整本手动缓存与 LRU 容量管理。
- **听小说专属控制**：睡眠定时（分钟定时 + 播完本集自动停 + 暂停前 5 秒音量淡出）、按音/视频分别配置跳过片头片尾、章节书签、锁屏/通知栏 `±15s` 与蓝牙耳机线控、以及外部音频打断（含短视频永久失焦）后自动恢复播放。
- **媒体库三视图与在线播放**：音频 / 视频 / 图片三选项卡（支持「按文件夹」与「全部」独立默认视图配置）、全局搜索、视频 HTTP Range 拖动与横竖屏全屏、图片双指缩放与滑动浏览、深色/浅色黑胶工作室主题。

## 技术栈

- **语言与 UI**：Kotlin 2.0 + Jetpack Compose (Material 3) + Navigation Compose
- **网络与鉴权**：OkHttp 4 + Chrome Custom Tabs + OAuth 2.0 PKCE（`https://www.googleapis.com/auth/drive.readonly`）
- **媒体播放与图片**：AndroidX Media3（ExoPlayer / UI / OkHttpDataSource / MediaSession）+ Coil Compose
- **目标版本**：`minSdk = 26`（Android 8.0+），`targetSdk = 34`，`compileSdk = 34`

## 快速上手：直接下载 Release APK 安装（免重编译）

不想配置 Android 开发环境？可直接从 GitHub Releases 下载已签名的公开 Release APK（不含任何预设 Client ID）：

1. 下载最新的 `gdrive-player-v*.apk` 并安装到 Android 手机（Android 8.0+，首次安装需允许「安装未知来源应用」）。
2. 在 [Google Cloud Console](https://console.cloud.google.com/) 启用 **Google Drive API** 并配置 OAuth 同意屏幕（添加 `drive.readonly` 范围，若为测试态请将自己的 Google 账号加入测试用户）。
3. 进入 **凭据 → 创建凭据 → OAuth 客户端 ID**，应用类型选择 **桌面应用（Desktop app）**，创建后复制生成的 **Client ID** 与 **Client Secret**（Google 桌面应用客户端在换取/刷新令牌时需要提供 Client Secret）。
4. 打开 App，在登录页点 **「配置 OAuth Client ID」**（公开包默认已选中 **本地回环 (LOOPBACK)** 模式），粘贴桌面应用的 **Client ID** 与 **Client Secret** 保存，即可直接点击登录使用，全程无需重新编译。

> 如果你希望使用 **Android 类型 OAuth 客户端（自定义 Scheme、无需 Client Secret）**，请按下方 [本地构建与测试方法](#本地构建与测试方法) 将自己的 Android Client ID 写入 `local.properties` 后自行编译。

## 本地构建与测试方法

环境要求：JDK 17、Android SDK（Platform 34）、Gradle 8.14+（已内置 Gradle Wrapper）。

### 1. 配置 OAuth Client ID（推荐 `local.properties`）

本开源仓库**不包含**任何真实的 OAuth Client ID 或密钥。请先复制模板文件：

```bash
cp local.properties.example local.properties
```

在 `local.properties`（已被 `.gitignore` 忽略）中填入你自己的 Android OAuth Client ID：

```properties
OAUTH_CLIENT_ID=你的ClientID.apps.googleusercontent.com
```

### 2. 运行测试与构建 Debug APK

```bash
# 运行单元测试并构建 Debug APK
./gradlew testDebugUnitTest assembleDebug

# 或通过命令行参数临时指定 Android OAuth Client ID（会自动同步 AndroidManifest 回调 scheme）
./gradlew assembleDebug -POAUTH_CLIENT_ID=你的ClientID.apps.googleusercontent.com

# 构建不含任何内置 Client ID 的公开正式签名 Release APK（推荐通过环境变量传入签名参数，避免密码进入命令历史）
RELEASE_STORE_FILE=/path/to/release.jks \
RELEASE_STORE_PASSWORD=*** \
RELEASE_KEY_ALIAS=*** \
RELEASE_KEY_PASSWORD=*** \
./gradlew assembleRelease -PPUBLIC_RELEASE=true
```

构建完成后，Debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`（ADB 安装：`adb install -r app/build/outputs/apk/debug/app-debug.apk`），Release APK 位于 `app/build/outputs/apk/release/app-release.apk`。

> 若未配置 `OAUTH_CLIENT_ID`，项目仍可正常编译并通过测试；但使用 **Android 自定义 Scheme** 登录时，必须通过 `local.properties` 或 `-POAUTH_CLIENT_ID` 重新编译以便 `AndroidManifest.xml` 注册对应的反向 Client ID Scheme。若不重新编译，可在登录页点「配置 OAuth Client ID」（或「我的 → OAuth Client ID 配置」）改用 **本地回环 (LOOPBACK)** 配合 Google「桌面应用」类型 Client ID 登录。

## OAuth 2.0 Client ID 配置指南

本项目采用 Google 官方推荐的 **Android 类型 OAuth 2.0 客户端 + PKCE**，**无需 Client Secret**。

### 1. 准备 Google Cloud 项目

1. 打开 [Google Cloud Console](https://console.cloud.google.com/)，选择或新建一个项目。
2. 进入 **API 和服务 → 库**，搜索并启用 **Google Drive API**。
3. 进入 **API 和服务 → OAuth 同意屏幕**，配置应用名称并添加 `https://www.googleapis.com/auth/drive.readonly` 范围（若处于「测试中」状态，请把自己的 Google 账号加入测试用户列表）。

### 2. 获取签名证书 SHA-1

查看本机 Debug 签名 SHA-1：

```bash
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
```

在输出中找到 `SHA1:` 后面的指纹（格式如 `XX:XX:XX:...`）。

### 3. 创建 Android OAuth 客户端 ID

1. 进入 **API 和服务 → 凭据 → 创建凭据 → OAuth 客户端 ID**。
2. 应用类型选择 **Android**。
3. 填写：
   - **软件包名称（Package name）**：`com.jackma.driveplayer`
   - **SHA-1 证书指纹**：填入上一步获取的 SHA-1
4. 展开底部 **高级设置（Advanced Settings）**，勾选 **启用自定义 URI 架构（Enable custom URI scheme）**（Google 新建 Android 客户端默认关闭，不勾选会报 `400: invalid_request`）。
5. 点击创建/保存，复制生成的 Client ID（形如 `1234567890-xxxx.apps.googleusercontent.com`）。

### 4. 重定向 Scheme 说明

Google Android OAuth 客户端要求回调 URI 使用 **反向 Client ID**：

```text
com.googleusercontent.apps.<CLIENT_ID_PREFIX>:/oauth2redirect
```

例如 Client ID 为 `1234567890-xxxx.apps.googleusercontent.com` 时，回调 URI 为：

```text
com.googleusercontent.apps.1234567890-xxxx:/oauth2redirect
```

- 在 `app/build.gradle.kts` 中已自动根据 `OAUTH_CLIENT_ID` 注入 `AndroidManifest.xml` 的 `intent-filter` scheme。
- 使用 **Android 自定义 Scheme** 时（包括通过 `assets/oauth_config.json` 或 App 内粘贴），**必须**将相同的 `OAUTH_CLIENT_ID` 写入 `local.properties` 或通过 `-POAUTH_CLIENT_ID=...` 重新编译安装，否则系统无法路由浏览器回调（App 会在发起登录前主动校验并提示）。
- 登录页「配置 OAuth Client ID」按钮与「我的 → OAuth Client ID 配置」支持随时查看或切换 Client ID 与回调模式；若使用 Google「桌面应用」类型 Client ID，切换为 **本地回环 (LOOPBACK)** 模式即可免重编译直接登录。

## 唱片人物图配置（支持 JSON 映射与自动匹配文件夹）

听有声小说时，可将角色立绘/人物图绑定到音频文件，在播放器大唱片、迷你播放条、列表唱片徽标及锁屏通知栏展示；绑定多张图时播放期间自动轮换，点击播放器大唱片可打开预览并全屏双指缩放/左右滑动查看。

可在「我的 → 设置 → 唱片人物图与轮换」设置全局默认来源，也可在「书架 → 某本书 → 人物图」为每本书单独配置（JSON 映射 / 自动匹配文件夹 / 关闭）。

### 方式 A：自动匹配云盘图片文件夹（零配置推荐）
1. 在设置页或书架单本书的「人物图」弹窗中，将来源切为 **「自动匹配文件夹」**，直接浏览选择云盘中存放角色立绘/封面的图片文件夹。
2. App 会自动对音频文件名与文件夹内图片文件名进行 **模糊匹配打分**（不区分大小写，自动去除章节号与标点）：
   - 精确去扩展名相等（最高分）
   - 互为包含（如图片名 `韩立.jpg` 出现在音频 `第051章_韩立大战南宫婉.mp3` 中）
   - 分词/关键词命中（如 `韩立_金丹期.png` 中的 `韩立`）
   - 公共子串 ≥ 2 字（适配无分隔符的中文人名/地名）
3. 若该章节未命中任何图片，则按章节名稳定随机抽取可配置张数（`1 / 2 / 3 / 4 / 6 张` 或 `全部`，默认 3 张），按设定间隔轮换。

### 方式 B：云盘 JSON 映射（`DrivePlayer/vinyl.json`）
1. 在 Google 云盘根目录创建 `DrivePlayer/vinyl.json`（也可直接放在云盘根目录 `vinyl.json`）。缺失或格式错误时 App 会静默回退到默认黑胶唱片，不会报错或崩溃。
2. JSON 格式与示例（完整示例见 [docs/vinyl.example.json](docs/vinyl.example.json)）：

```json
{
  "第01章 初遇.mp3": ["人物/主角.jpg", "人物/女主.png"],
  "第02章 决战": "人物/反派.webp",
  "凡人修仙传*": ["立绘/韩立.jpg", "立绘/南宫婉.jpg"],
  "三体_": ["1A2B3C4D5E6F7G8H9I0J"],
  "default": ["封面/默认小说图.jpg"]
}
```

- **值格式**：支持单张字符串（固定显示）或字符串数组（播放时定时轮换，暂停时停在当前图）。
- **图片引用**：支持相对 `vinyl.json` 所在目录路径、以 `/` 开头的云盘根路径、纯图片文件名（云盘内按文件名查找），以及 Google Drive `fileId`。
- **匹配优先级**（不区分大小写）：精确文件名（含扩展名）→ 精确文件名（不含扩展名）→ 通配符（`*` / `?`）→ 最长前缀 → `default` / `*` 兜底。
- **缓存与轮换**：在「设置 → 唱片人物图与轮换」可配置轮换间隔（5s / 10s / 15s / 30s，默认 10s）及手动刷新配置（即时失效重载）；图片通过本地内存 + 100MB 磁盘缓存复用，不会反复下载。

## 版本记录与发版规范

> 每次发版必须递增 `app/build.gradle.kts` 中的 `versionCode` 与 `versionName`，确保手机可直接覆盖安装并保留 Google 账号登录绑定与本地播放记录。

- **v1.5.1 (`versionCode = 8`)**：
  - **彻底修复 >50 集目录只加载第一页导致播到第 50 集停止的问题**：
    - `DriveRepository` 默认分页提升至 `200`，并新增 `listAllFilesInFolder` / `listAllFoldersInFolder`（使用 Drive API v3 最大 `pageSize = 1000` 循环翻页至 `nextPageToken` 耗尽，覆盖书架根目录扫描、单书章节拉取、文件夹选择器与后台队列展开）。
    - `BrowserViewModel` 进入文件夹后自动在后台拉齐剩余分页，不再停留在第 1 页 50 条。
    - 消除 `pendingFolderExpansion` 与 `MediaController.setMediaItems` 的竞态：`DriveFile` 解析并携带 `parents`，`LastAudioSession` 持久化 `folderId`/`folderName`；`AudioPlayerScreen` 在 `setMediaItems` 后置触发全入口（文件夹/连播整本/书架/最近播放/续播/迷你条冷启动/搜索直达未入库单集）全目录展开（缺失 `folderId` 时由服务反查 `files.get?fields=parents`），新请求通过序号校验并取消旧 worker，`AudioPlaybackService` 经 `QueueSplicer` 围绕当前播放集前后无感拼接为完整自然排序队列（不打断播放、自动建书与同步预缓存），单书与会话队列上限提升至 5000 集且进度写盘节流防卡顿。
- **v1.5.0 (`versionCode = 7`)**：
  - **音频自动预缓存**：播放音频时在后台串行预缓存下一集、当前集及后续章节（默认开启、预缓存后续 5 集、仅 Wi-Fi），3 秒起播避让避免抢占当前播放带宽；预缓存完成后切集经 `ResolvingDataSource` 无缝命中本地缓存，支持暂停/停止/切书/切网即时取消（含底层 OkHttp `Call.cancel()`）、失败静默重试、去重与 LRU 容量上限保护（保护当前集与刚缓存集）。
  - **预缓存设置项**：设置页新增「播放时自动预缓存」开关（默认开）、「自动预缓存集数」（0~10 集，默认后续 5 集）、「自动预缓存网络条件」（仅 Wi-Fi / 始终含移动网络，默认仅 Wi-Fi），改完即时生效并持久化。
  - **通知栏/锁屏封面 1:1 防变形裁切与多图同步轮换**：`AudioPlaybackService` 统一托管当前曲目的多图轮换并同步写入 `MediaMetadata` 与 `LiveAudioState`（暂停即停在当前图、播放时按设置间隔同步轮换），经 `SquareCenterCropBitmapLoader` 将竖版人物图按 1:1 偏上 22% 中心裁切（不拉伸、保留人脸，最大 512×512）后再交由 `CacheBitmapLoader` 渲染；App 内唱片保持原图显示并与通知栏/锁屏实时对齐。
- **v1.4.2 (`versionCode = 6`)**：
  - 修复打开抖音等短视频 App 抢占永久音频焦点（`AUDIOFOCUS_LOSS`）并停止/退出后本应用音频不自动恢复播放的问题：`AudioFocusController` 在音频播放被外部抢占暂停后，通过 `AudioManager.AudioPlaybackCallback` + 低频有界轮询（最长 30 分钟、1.5 秒连续静默防抖）检测外部音频结束并自动重新申请焦点恢复播放；严格区分用户手动暂停、睡眠定时（分钟/播完本集停）、拔耳机（含等待期间 `ACTION_AUDIO_BECOMING_NOISY` 监听）与自然播完，杜绝误续播与双音轨重叠。
- **v1.4.1 (`versionCode = 5`)**：
  - 修复一集播完后偶发不自动播下一集的问题：从最近播放/搜索点播归属书架的章节自动带入整本队列、书架扫描补齐分页至最多 1000 集且局部浏览不缩减已有章节、`AudioPlaybackService` 显式关闭 `pauseAtEndOfMediaItems` 并增加 `STATE_ENDED` 兜底推进与切集瞬时网络异常自动重试、新队列不再误继承旧会话 `REPEAT_MODE_ONE`。
  - 全新设计「黑胶工作室」桌面启动图标（Adaptive Icon 前景/背景/单色层 + `mdpi`~`xxxhdpi` 全密度普通/圆形 PNG）。
- **v1.4.0 (`versionCode = 4`)**：
  - **唱片人物图轮换与点击放大预览**：支持读取云盘 `DrivePlayer/vinyl.json`（1 张固定 / 多张定时轮换 / 精确+通配+前缀+fileId 匹配），大唱片、迷你条、列表唱片同步显示并保留暂停旋转角度；点击大唱片可预览全部绑定人物图并全屏双指缩放/左右滑动。
  - **小说书架与自然章节连播**：新增「书架」Tab（支持一键扫描云盘书架、文件夹自动成书、每本书独立记忆进度、从最新未听开始），支持中英文数字章节号自然排序（`第2章` < `第10章`、`ch5` < `ch51`）及已听完标记。
  - **播完本集自动停 + 渐弱淡出**：睡眠定时新增「播完本集自动停」，到点暂停前 5 秒音量平滑淡出并自动恢复音量。
  - **跳过片头片尾**：设置中可分别配置音频/视频跳过片头与片尾秒数（默认关闭，手动拖动进度不受干扰）。
  - **离线缓存**：支持缓存当前集 / 后续 5 集 / 整本到应用私有目录（无网直接播、不重复下载），设置页提供离线缓存管理与容量上限控制。
  - **章节书签与锁屏/耳机增强**：支持任意时间点添加/跳转/删除书签；锁屏/通知栏显示书名+章节名+封面+进度+上下集/±15s，支持蓝牙/耳机线控；修复嵌套 inset 叠加、极端窄屏 `±15s` 裁切及视频页音频扩展名补全。
- **v1.2.0 (`versionCode = 3`)**：
  - 修复音频播放页底部控制栏与 `-15s/+15s` 在小屏/大字体/横屏下的挤压换行问题（4 列等宽单行胶囊 + `navigationBarsPadding` + 自适应唱片尺寸与纵向滚动）。
  - 播放队列抽屉打开时自动滚动定位并高亮当前播放曲目，顶部增加「定位当前」按钮与动态均衡器条。
  - 媒体库三选项卡（音频/视频/图片）默认均按「按文件夹」展示；在设置中新增音频/视频/图片三项独立默认视图设置（改完即时生效）以及「视频页显示音频文件」开关（默认关闭）；严格过滤「全部音频/全部视频/全部图片」不再混入文件夹或其他类型。
  - 迷你播放条、媒体库列表及最近播放的当前播放项新增明显可见的旋转黑胶徽章与跳动均衡器动画（暂停时自动静止）。
- **v1.1.0 (`versionCode = 2`)**：
  - 修复被导航播报、微信语音、来电、闹钟等短暂打断后不自动续播的音频焦点问题（独立 `AudioFocusController` 完整处理 `AUDIOFOCUS_GAIN` / `LOSS_TRANSIENT` / `CAN_DUCK` / `LOSS` 与延迟焦点，并启用 `WAKE_MODE_NETWORK` 与拔耳机暂停）。
  - 修复后台播放/切歌后切回 App 界面停留在旧集数与旧进度的问题（以 `AudioPlaybackService` 实时状态为单一数据源，前后台切换 `ON_START`/`ON_RESUME` 自动对齐）。
  - 全新黑胶工作室视觉重设计（暖琥珀单一语义色、旋转唱片进度环签名物件、悬浮实时迷你播放条、图片双列网格、深色/浅色双主题）。
  - 新增媒体库三选项卡（音频/视频/图片 + 全部列表/按文件夹切换）、最近播放与杀进程断点续播、「我的」与「设置」页面。
- **v1.0.0 (`versionCode = 1`)**：首个 MVP 版本，支持 Google OAuth PKCE 登录、云盘浏览/搜索、音视频播放与图片查看。

## 跨平台与 iOS 移植说明

本项目的所有云盘数据与交互约定均已整理在 [docs/PROTOCOL_AND_DATA_SPEC.md](docs/PROTOCOL_AND_DATA_SPEC.md)，便于后续开发 **iOS 版（Swift / SwiftUI / AVPlayer）** 或其他端时与现有 Google 云盘资源无缝互通：

- **复用同一套云盘目录与配置**：只需在 Google Cloud 同项目下新增一个 **iOS 类型 OAuth 客户端 ID**（Bundle ID + 反向 Client ID URL Scheme + `ASWebAuthenticationSession` PKCE），即可直接读取相同的云盘小说文件夹与 `DrivePlayer/vinyl.json`。
- **关键对齐模块**：
  - 鉴权与 Drive API v3：`drive.readonly` + `files.list`（含 `parents`、`pageSize = 1000` 循环翻页）+ `files.get("root")` 根目录真实 ID 过滤。
  - 播放与锁屏：`AVQueuePlayer` + `AVAudioSession(.playback)` + `MPNowPlayingInfoCenter`（锁屏封面 1:1 偏上 22% 裁切）+ `MPRemoteCommandCenter`（`±15s` / 上下集 / 线控）。
  - 算法复用：中英文自然章节排序、人物图 JSON + 模糊匹配打分、无感队列拼接、自动预缓存与 LRU 规则详见 [docs/PROTOCOL_AND_DATA_SPEC.md](docs/PROTOCOL_AND_DATA_SPEC.md)。

## 参与贡献

欢迎提交 Issue 与 Pull Request，贡献规范与本地验证步骤请参见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
