# GDrive Player 数据与交互协议约定

本文档定义 GDrive Player 与 Google Drive 交互、有声书识别、自然排序、分页展开、人物图映射与离线缓存的核心约定，供 Android 维护及后续 **iOS（Swift / SwiftUI / AVPlayer）** 等跨平台客户端保持行为一致。

---

## 1. 鉴权与网络边界

- **直连架构**：客户端直接请求 Google 官方 OAuth 与 Drive REST API v3，不经过任何第三方中转服务器。
- **OAuth 2.0 PKCE**：
  - 授权端点：`https://accounts.google.com/o/oauth2/v2/auth`
  - 令牌端点：`https://oauth2.googleapis.com/token`
  - 权限范围（Scope）：仅 `https://www.googleapis.com/auth/drive.readonly`
  - 移动端客户端类型：Android 使用 Android OAuth Client，iOS 使用 iOS OAuth Client；两者均采用 PKCE（`S256`）+ 反向 Client ID 自定义 Scheme 回调（`com.googleusercontent.apps.<CLIENT_ID_PREFIX>:/oauth2redirect`），**无需 Client Secret**。
- **配置注入**：仓库不内置真实 Client ID；Android 通过 `local.properties` / `-POAUTH_CLIENT_ID` 注入，iOS 建议通过 gitignored `Config.xcconfig` 注入，并在 App 内提供运行时配置入口。

---

## 2. Google Drive API v3 列表、分页与根目录判定

- **统一列表字段**：
  ```text
  nextPageToken,files(id,name,mimeType,size,modifiedTime,thumbnailLink,iconLink,parents)
  ```
- **媒体下载直链**：
  ```text
  https://www.googleapis.com/drive/v3/files/{fileId}?alt=media
  ```
  需携带 `Authorization: Bearer <access_token>`，支持 HTTP `Range` 分片拖动。
- **分页规则**：
  - 常规浏览列表默认 `pageSize = 200`，进入文件夹后自动在后台继续拉齐剩余 `nextPageToken` 分页。
  - 书架扫描、整本展开、文件夹选择器统一使用 Drive API 最大 `pageSize = 1000` 循环翻页至 `nextPageToken` 为空（文件列表上限 50 页 / 最多 50,000 条；文件夹列表上限 20 页 / 最多 20,000 个子目录），按 `file.id` 去重。
- **根目录（My Drive）识别**：
  - Drive API `files.list` 返回的 `parents` 是根目录的**真实不透明 ID**，而不是字面量 `"root"`。
  - 客户端需通过 `GET /drive/v3/files/root?fields=id&supportsAllDrives=true` 解析并缓存真实 `rootFolderId`，同时检查目标目录自身 `parents` 是否为空；根目录音频**不得**被当成整本有声书展开或自动建书。

---

## 3. 有声书书架与自然章节排序

- **目录即书籍**：云盘中任意包含音频文件的非根目录文件夹识别为一本书，以 `folderId` 为主键独立记忆 `currentFileId`、`positionMs`、`durationMs`、`lastPlayedAt`，单书上限 5000 集。
- **自然排序规则（`ChapterUtils`）**：
  - 同时识别阿拉伯数字与中文数字章节号（如 `第2章` < `第10章`、`第二十一回`、`ch5` < `ch51`、`EP03`）。
  - 比较时按「文本段 + 数值段」自然序排序，避免字典序下 `第10章` 排在 `第2章` 之前。
- **全入口队列展开与无感拼接（`QueueSplicer`）**：
  - 无论从文件夹、连播整本、书架、最近播放、迷你条冷启动还是搜索直达进入，均在初始起播后于后台拉齐所属目录全部音频并自然排序。
  - 围绕当前播放项索引，先替换当前项之后的队列、再替换当前项之前的队列，确保不打断当前播放且完整队列跨过第 50 集直达末尾。

---

## 4. 唱片人物图映射约定

支持三种来源（全局默认 + 书架单本书独立覆盖）：`JSON`、`AUTO_FOLDER`、`OFF`。

### 4.1 JSON 映射（`DrivePlayer/vinyl.json`）

- **查找路径**：优先云盘根目录 `DrivePlayer/vinyl.json`，其次根目录 `vinyl.json`；缺失或 JSON 非法时静默回退默认黑胶唱片。
- **结构约定**（完整示例见 [docs/vinyl.example.json](vinyl.example.json)）：
  ```json
  {
    "第01章 初遇.mp3": ["人物/主角.jpg", "人物/女主.png"],
    "第02章 决战": "人物/反派.webp",
    "凡人修仙传*": ["立绘/韩立.jpg", "立绘/南宫婉.jpg"],
    "default": ["封面/默认小说图.jpg"]
  }
  ```
- **匹配优先级**（不区分大小写）：精确文件名（含扩展名）→ 精确文件名（去扩展名）→ 通配符（`*` / `?`）→ 最长前缀 → `default` / `*` 兜底。
- **图片引用格式**：支持相对 `vinyl.json` 目录的路径、以 `/` 开头的云盘根路径、纯图片文件名，以及 Google Drive `fileId`。

### 4.2 自动匹配图片文件夹（`AUTO_FOLDER`）

- 为全局或单本书指定一个云盘图片文件夹，对音频名与图片名做**去章节号、去标点、不区分大小写**后的模糊打分：
  1. 去扩展名精确相等（最高分）
  2. 互为包含（图片名出现在音频名中或反之）
  3. 分词/关键词命中
  4. 最长公共子串 ≥ 2 字（适配无分隔符中文人名）
- 未命中任何图片时，以音频名为稳定种子随机抽取可配置张数（`1 / 2 / 3 / 4 / 6 / 全部`）。

### 4.3 轮换与锁屏/通知栏展示

- 单张图固定显示；多张图仅在播放态按设定间隔（5s / 10s / 15s / 30s）轮换，暂停时冻结在当前图与当前旋转角度。
- App 内大唱片/迷你条使用原图居中裁圆；系统锁屏/通知栏封面按 **1:1 方形** 裁切（竖版人物图偏上约 `22%` 裁切保留人脸，最大边 `512px`），避免系统媒体卡片拉伸变形。

---

## 5. 离线缓存、自动预缓存与播放控制

- **离线缓存与无缝命中**：
  - 缓存文件存放在应用私有目录（免外部存储权限），下载先写 `.tmp`，校验完整（`copied >= contentLength`）后原子重命名为 `.cache`，启动时清理遗留 `.tmp`。
  - 队列内始终使用规范 Drive URL，底层数据源在打开流时动态解析：本地缓存存在则读 `file://`，被删除则自动回退远程 URL，不产生死链。
- **自动预缓存**：
  - 默认开启，网络条件默认「仅 Wi-Fi」（可选「始终（Wi-Fi 与移动网络）」），默认预缓存后续 5 集（可配 0~10 集）。
  - 优先级：`下一集（遵循随机/循环顺序）→ 当前集 → 后续第 2~N 集`，起播延迟 3 秒避让当前缓冲，单任务串行下载；暂停/停止/切书/切网/关闭开关立即取消底层 HTTP 请求；LRU 驱逐始终保护当前播放集与刚缓存集。
- **听小说辅助约定**：
  - 跳过片头/片尾（按音频/视频分别配置，用户手动拖动进度条后豁免当集自动跳过）。
  - 睡眠定时支持「按分钟」与「播完本集自动停」，暂停前 5 秒音量平滑淡出并在暂停后恢复原音量。
  - 音频打断恢复：除系统短暂失焦（导航/语音/来电）自动续播外，外部短视频等永久抢占焦点停止后亦可自动检测静默并重新申请焦点恢复（严格排除手动暂停、睡眠定时、拔耳机与自然播完）。
