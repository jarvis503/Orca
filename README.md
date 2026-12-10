# Orca Browser

Orca is a lightweight, fast Android browser built for low-RAM devices (such as 2 GB RAM tablets running Android 9+), using plain Android Views, system WebView, and a small Rust ad-block engine.

## Features
- **Fast, lightweight UI:** Tab strip, navigation toolbar, progress bar, error/SSL pages, and fullscreen video with picture-in-picture support.
- **Tabs & RAM management:** Up to 10 tabs, session restore across restarts, live-tab ceiling, and automatic RAM budget (`300–1000 MB`, default `700 MB`) that suspends background tabs before memory gets tight.
- **History & Downloads:** Searchable local history (300-row view, 90-day auto-prune) and an Android `DownloadManager`-free foreground download engine with pause/resume/cancel/retry.
- **Incognito mode:** Separate `:incognito` process and isolated WebView profile (`FLAG_SECURE`, no saved history/session/downloads, wiped completely on close).
- **Ad & tracker blocking:** Rust `adblock` engine via JNI with fast-start binary cache (`engine.dat`), automatic fallback domain blocker, weekly Wi-Fi filter updates, Shield site toggle, cosmetic element hiding (ad boxes and cookie banners), and a cross-site redirect/external-app prompt bar.
- **YouTube playback & codec controls:** Avoids software-decoded AV1 (default ON, optional H.264-only mode), removes YouTube video/feed ads, supports quality selection (`Auto`, `480p`, `720p`, `1080p`), and keeps audio playing in the background with a Pause notification.
- **Diagnostics:** Built-in Device info screen with live RAM/process metrics and a local crash log viewer.

## What each prompt built
- **Prompt 1 (Phase 0):** Project skeleton, Gradle build, GitHub Actions CI, `DeviceInfoActivity`, and personal signing keystore.
- **Prompt 2 (Phase 1a):** Single-tab WebView core, address bar & URL/search resolver, error pages, SSL block, and fullscreen video.
- **Prompt 3 (Phase 1b):** Multi-tab strip (`TabManager`), LRU tab suspension (`MAX_LIVE_TABS`), `SessionStore`, and long-press link menu.
- **Prompt 4 (Phase 1c):** `HistoryStore` (SQLite) and `HistoryActivity` with debounced search and grouping.
- **Prompt 5 (Phase 1d):** `DownloadCenter`, `DownloadStore`, `DownloadService`, `DownloadsActivity`, and image saving.
- **Prompt 6 (Phase 2.1):** `Prefs`, `SettingsActivity`, search engine picker, Light/Dark/System themes, desktop mode, PiP, Clear data, and Google sign-in UA fix.
- **Prompt 7 (Phase 2.2):** `IncognitoActivity` (`:incognito` process), isolated storage, and `IncognitoWipe`.
- **Prompt 8 (Phase 3.1):** `AdBlockEngine` interface, `AdBlock` pipeline, `DomainBlockEngine` (`basic`), `shouldInterceptRequest`, and Shield dialog.
- **Prompt 9 (Phase 3.2):** Rust `orca_adblock` JNI library (`adblock` crate), ARM builds in CI, and fast-start binary caching.
- **Prompt 10 (Phase 3.3):** `FilterSources`, `FilterUpdater`, weekly `FilterUpdateJobService`, Ad blocking Settings rows, and Device info memory stats.
- **Prompt 11 (Phase 3.4 + 3.5):** `androidx.webkit` document-start injection, `CosmeticBridge` + `orca_cosmetic.js` element hiding, and the 5-second countdown Redirect & app-launch guard bar.
- **Prompt 12 (Phase 4.1 + 4.2):** `YoutubeBridge`, `orca_codec.js` (AV1 / H.264 switch), `orca_youtube.js`, and `googlevideo.com` protection.
- **Prompt 13 (Phase 4.3):** `orca_ytplayer.js` (quality preference + background visibility), `orca_media.js`, `MediaBridge`, `BackgroundPlayback`, and normal/incognito media foreground services.
- **Prompt 14 (Phase 5 + 6):** `MemoryUsage`, `MemoryGuard` RAM budget, startup deferral & StrictMode, `CrashLogger`, adaptive vector app icon, size audit, and documentation.
