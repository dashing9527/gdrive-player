# GDrive Player · Google Drive Audiobook & Media Player（个人谷歌云盘听书与影音播放器）

[简体中文](README.md) | [English](README.en.md)

An open-source native Android media player for personal Google Drive libraries. Your phone connects directly to official Google APIs with zero third-party relay servers and requests read-only access only (`drive.readonly`).

## Core Features

- **Google OAuth 2.0 PKCE Sign-In / Sign-Out**: Bring your own OAuth Client ID (inject via `local.properties` or `-POAUTH_CLIENT_ID` at build time for Android custom scheme, or paste a Desktop OAuth Client ID in-app using `LOOPBACK` mode without recompiling). No Client Secret is required for Android PKCE, and access tokens refresh automatically.
- **Audiobook Bookshelf & Natural Chapter Continuous Play**: Scan Drive folders into books with one tap; each book remembers its own playback position independently. Supports natural sorting of both Arabic and Chinese numerals (`第2章` < `第10章`, `ch5` < `ch51`), finished-episode badges, "Start from Latest Unfinished", and full-folder queue expansion across all entry points (up to 5,000 episodes per book) so playback never stops at page 1.
- **Vinyl Character Art Rotation & Lightbox Preview**: Supports `DrivePlayer/vinyl.json` mapping and zero-config "Auto-Match Drive Image Folder" fuzzy scoring. Multiple portraits rotate automatically while playing and stay synced across the main vinyl disc, mini player bar, notification, and lock screen (notification/lock-screen artwork is portrait-aware 1:1 center-cropped to avoid distortion). Tap the large vinyl disc to preview and pinch-zoom all bound portraits.
- **Auto Pre-Caching & Offline Audio Cache**: Serially pre-caches the next episode, current episode, and upcoming chapters in the background while playing (enabled by default, next 5 episodes, Wi-Fi only; configurable 0–10 episodes and Always/Wi-Fi-only network policy). Seamless local cache playback via `ResolvingDataSource`, plus manual single/next-5/full-book caching and LRU cache size limits.
- **Audiobook Listening Controls**: Sleep timer (minutes or "Stop after current episode" with 5-second volume fade-out), separate audio/video skip intro & outro seconds, chapter bookmarks, lock-screen/notification `±15s` and Bluetooth headset controls, and automatic playback resume after external audio interruptions (including short-video apps taking permanent audio focus).
- **3-Tab Media Library & Streaming**: Audio / Video / Image tabs with per-category default view ("By Folder" or "All"), global search, video HTTP Range seeking with fullscreen landscape support, pinch-to-zoom image viewer, and dark/light Vinyl Studio themes.

## Tech Stack

- **Language & UI**: Kotlin 2.0 + Jetpack Compose (Material 3) + Navigation Compose
- **Networking & Auth**: OkHttp 4 + Chrome Custom Tabs + OAuth 2.0 PKCE (`https://www.googleapis.com/auth/drive.readonly`)
- **Media & Images**: AndroidX Media3 (ExoPlayer / UI / OkHttpDataSource / MediaSession) + Coil Compose
- **Android SDK**: `minSdk = 26` (Android 8.0+), `targetSdk = 34`, `compileSdk = 34`

## Quick Start: Install Public Release APK (No Recompile Needed)

Don't want to set up an Android build environment? Download the signed public Release APK directly from GitHub Releases (contains no built-in Client ID):

1. Download the latest `gdrive-player-v*.apk` and install it on your Android phone (Android 8.0+; allow "Install unknown apps" on first install).
2. In [Google Cloud Console](https://console.cloud.google.com/), enable the **Google Drive API** and configure the OAuth Consent Screen (add the `drive.readonly` scope; if in Testing mode, add your own Google account as a test user).
3. Go to **Credentials → Create Credentials → OAuth client ID**, choose **Desktop app**, and copy both the generated **Client ID** and **Client Secret** (Google Desktop clients require the Client Secret when exchanging and refreshing OAuth tokens).
4. Open the app, tap **"配置 OAuth Client ID"** (Configure OAuth Client ID) on the login screen—**Local Loopback (LOOPBACK)** mode is selected by default in the public APK—paste your Desktop **Client ID** and **Client Secret**, save, and sign in directly without recompiling.

> If you prefer an **Android OAuth Client (Custom URI Scheme, no Client Secret)**, follow [Local Build & Testing](#local-build--testing) below to inject your Android Client ID via `local.properties` and build locally.

## Local Build & Testing

Requirements: JDK 17, Android SDK (Platform 34), Gradle 8.14+ (wrapper included).

### 1. Configure OAuth Client ID (Recommended: `local.properties`)

This open-source repository contains **no** real OAuth Client IDs or secrets. Copy the template first:

```bash
cp local.properties.example local.properties
```

Fill in your own Android OAuth Client ID in `local.properties` (ignored by `.gitignore`):

```properties
OAUTH_CLIENT_ID=YOUR_CLIENT_ID.apps.googleusercontent.com
```

### 2. Run Unit Tests & Build APKs

```bash
# Run unit tests and build Debug APK
./gradlew testDebugUnitTest assembleDebug

# Or pass an Android OAuth Client ID via Gradle property (auto-syncs AndroidManifest scheme)
./gradlew assembleDebug -POAUTH_CLIENT_ID=YOUR_CLIENT_ID.apps.googleusercontent.com

# Build a sanitized signed public Release APK (pass signing credentials via environment variables)
RELEASE_STORE_FILE=/path/to/release.jks \
RELEASE_STORE_PASSWORD=*** \
RELEASE_KEY_ALIAS=*** \
RELEASE_KEY_PASSWORD=*** \
./gradlew assembleRelease -PPUBLIC_RELEASE=true
```

Outputs: Debug APK at `app/build/outputs/apk/debug/app-debug.apk` (install via `adb install -r app/build/outputs/apk/debug/app-debug.apk`), Release APK at `app/build/outputs/apk/release/app-release.apk`.

> The project compiles and passes tests even without `OAUTH_CLIENT_ID`. However, using **Android Custom Scheme** requires compiling with `local.properties` or `-POAUTH_CLIENT_ID` so `AndroidManifest.xml` registers the reversed Client ID scheme. Without recompiling, tap **"配置 OAuth Client ID"** on the login screen (or **我的 → OAuth Client ID 配置**) and use **LOOPBACK** mode with a Google **Desktop app** Client ID & Client Secret.

## OAuth 2.0 Client ID Setup Guide

For local builds, this app uses Google's recommended **Android OAuth 2.0 Client + PKCE** (**no Client Secret needed**).

### 1. Prepare a Google Cloud Project

1. Open [Google Cloud Console](https://console.cloud.google.com/) and select or create a project.
2. Go to **APIs & Services → Library**, search for and enable **Google Drive API**.
3. Go to **APIs & Services → OAuth consent screen**, configure your app name, and add the `https://www.googleapis.com/auth/drive.readonly` scope (if in Testing mode, add your Google account to Test Users).

### 2. Get Your Signing Certificate SHA-1

Retrieve your local Debug keystore SHA-1:

```bash
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
```

Copy the `SHA1:` fingerprint (e.g., `XX:XX:XX:...`).

### 3. Create an Android OAuth Client ID

1. Go to **APIs & Services → Credentials → Create Credentials → OAuth client ID**.
2. Choose **Android** as the Application type.
3. Fill in:
   - **Package name**: `com.jackma.driveplayer`
   - **SHA-1 certificate fingerprint**: paste the SHA-1 from Step 2.
4. Expand **Advanced Settings** at the bottom and check **Enable custom URI scheme** (disabled by default for new Android clients; leaving it unchecked causes `400: invalid_request`).
5. Click Create/Save and copy the generated Client ID (e.g., `1234567890-xxxx.apps.googleusercontent.com`).

### 4. Redirect URI Scheme Notes

Google Android OAuth clients require the **reversed Client ID** as the redirect URI scheme:

```text
com.googleusercontent.apps.<CLIENT_ID_PREFIX>:/oauth2redirect
```

For example, `1234567890-xxxx.apps.googleusercontent.com` maps to:

```text
com.googleusercontent.apps.1234567890-xxxx:/oauth2redirect
```

- `app/build.gradle.kts` automatically injects the matching `intent-filter` scheme into `AndroidManifest.xml` from `OAUTH_CLIENT_ID`.
- Whenever using **Android Custom Scheme** (including via `assets/oauth_config.json` or in-app paste), you **must** build with the same `OAUTH_CLIENT_ID` via `local.properties` or `-POAUTH_CLIENT_ID=...` so Android can route the browser callback (the app checks this before launching the browser and warns immediately).
- Use the login screen's **"配置 OAuth Client ID"** button or **我的 → OAuth Client ID 配置** to switch to **LOOPBACK** mode with a Desktop Client ID & Client Secret at any time without recompiling.

## Vinyl Character Art Configuration (JSON Mapping & Auto-Match Folder)

Bind character portraits or book covers to audiobook episodes and display them on the vinyl player disc, mini bar, active list rows, notification, and lock screen. Multi-image bindings rotate automatically during playback; tap the main vinyl disc to preview and pinch-zoom all bound images.

Configure globally in **Profile → Settings → Vinyl Character Art & Rotation**, or per book in **Bookshelf → Book Card → Art** (`JSON` / `Auto-Match Folder` / `Off`).

### Mode A: Auto-Match Drive Image Folder (Zero-Config Recommended)

1. Switch the source to **Auto-Match Folder** in Settings or per-book settings and pick the Google Drive folder containing your portraits/covers.
2. The app performs case-insensitive **fuzzy scoring** between audio filenames and image filenames (stripping chapter numbers and punctuation):
   - Exact stem match (highest score)
   - Mutual substring containment (e.g., `HanLi.jpg` inside `Ch051_HanLi_vs_NangongWan.mp3`)
   - Token / keyword match
   - Common substring ≥ 2 characters (ideal for unsegmented CJK character names)
3. When no image matches an episode, the app deterministically picks a configurable number of random images (`1 / 2 / 3 / 4 / 6` or `All`, default `3`) from the folder and rotates them at the configured interval.

### Mode B: Drive JSON Mapping (`DrivePlayer/vinyl.json`)

1. Create `DrivePlayer/vinyl.json` in your Google Drive root (or `vinyl.json` directly in root). Missing or malformed JSON silently falls back to the default vinyl disc without crashing.
2. Format & example (see [docs/vinyl.example.json](docs/vinyl.example.json)):

```json
{
  "第01章 初遇.mp3": ["人物/主角.jpg", "人物/女主.png"],
  "第02章 决战": "人物/反派.webp",
  "凡人修仙传*": ["立绘/韩立.jpg", "立绘/南宫婉.jpg"],
  "三体_": ["1A2B3C4D5E6F7G8H9I0J"],
  "default": ["封面/默认小说图.jpg"]
}
```

- **Values**: Single string (fixed image) or array of strings (rotates while playing, freezes on pause).
- **Image references**: Path relative to `vinyl.json`, Drive root path starting with `/`, bare image filename, or Google Drive `fileId`.
- **Priority** (case-insensitive): Exact filename with extension → Exact stem → Wildcard (`*` / `?`) → Longest prefix → `default` / `*` fallback.
- **Caching & Rotation**: Configure interval (`5s / 10s / 15s / 30s`, default `10s`) and manual refresh in Settings; images are cached in memory + 100 MB disk cache.

## Version History & Release Rules

> Every release increments `versionCode` and `versionName` in `app/build.gradle.kts` so existing installs can upgrade in place while preserving Google sign-in and local playback history.

- **v1.5.1 (`versionCode = 8`)**: Fixed >50-episode folder truncation across all entry points (DriveRepository `pageSize=200/1000` full pagination, real Drive `rootFolderId` exclusion, race-free post-`setMediaItems` queue splicing via `QueueSplicer`, search & legacy session `files.get?fields=parents` lookup, 5,000-episode cap, 10s throttled progress persistence).
- **v1.5.0 (`versionCode = 7`)**: Added serial background audio auto pre-caching (next-episode-first, 0–10 episodes, Wi-Fi-only / Always network policy, instant OkHttp cancellation) and 1:1 portrait-aware (22% top-biased, max 512px) notification/lock-screen artwork cropping with synced multi-image rotation.
- **v1.4.2 (`versionCode = 6`)**: Added automatic audio playback resume after external permanent focus loss (`AUDIOFOCUS_LOSS`, e.g., short-video apps) via `AudioPlaybackCallback` + bounded 1.5s silence debounce while strictly respecting manual pause, sleep timer, and headphone unplug.
- **v1.4.1 (`versionCode = 5`)**: Fixed occasional auto-next interruption after episode end and redesigned the Vinyl Studio adaptive launcher icon.
- **v1.4.0 (`versionCode = 4`)**: Added Bookshelf, natural chapter sorting, vinyl character art rotation & pinch-zoom preview, sleep timer end-of-episode stop with 5s fade-out, skip intro/outro, offline audio cache, bookmarks, and lock-screen `±15s` / headset enhancements.
- **v1.2.0 (`versionCode = 3`)**: Adaptive audio player layout, auto-scroll queue drawer, per-category default folder/all views, and spinning vinyl badges.
- **v1.1.0 (`versionCode = 2`)**: Explicit `AudioFocusController`, live service UI sync across background/foreground, Vinyl Studio UI redesign, 3-tab library, recent history, and settings.
- **v1.0.0 (`versionCode = 1`)**: Initial MVP with Google OAuth PKCE, Drive browsing/search, audio/video playback, and image viewer.

## Cross-Platform & iOS Porting Guide

All Drive API, sorting, pagination, artwork mapping, and caching conventions are documented in [docs/PROTOCOL_AND_DATA_SPEC.md](docs/PROTOCOL_AND_DATA_SPEC.md) so a future **iOS client (Swift / SwiftUI / AVPlayer)** can share the exact same Google Drive library and `DrivePlayer/vinyl.json`:

- **Shared Cloud Library**: Add an **iOS OAuth Client ID** under the same Google Cloud project (Bundle ID + reversed Client ID URL scheme + `ASWebAuthenticationSession` PKCE) to read the same audiobook folders and `vinyl.json`.
- **Key Modules to Align**:
  - Auth & Drive API v3: `drive.readonly`, `files.list` with `parents` and `pageSize = 1000` pagination, `files.get("root")` real root ID filtering.
  - Playback & Lock Screen: `AVQueuePlayer` + `AVAudioSession(.playback)` + `MPNowPlayingInfoCenter` (1:1 top-biased 22% artwork crop) + `MPRemoteCommandCenter` (`±15s` / prev / next).
  - Shared Algorithms: Natural CJK/Arabic chapter sorting, vinyl JSON + fuzzy scoring, non-disruptive queue splicing, and auto pre-cache / LRU rules in [docs/PROTOCOL_AND_DATA_SPEC.md](docs/PROTOCOL_AND_DATA_SPEC.md).

## Contributing

Issues and Pull Requests are welcome! Please see [CONTRIBUTING.md](CONTRIBUTING.md) for setup, local verification, and privacy guidelines.

## License

This project is licensed under the [MIT License](LICENSE).
