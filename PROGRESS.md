# Orca Progress Log

## 2026-12-09 — Phase 0: Foundation (Prompt 1)
- Created Gradle Kotlin DSL project structure (`settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `app/build.gradle.kts`, `app/proguard-rules.pro`, `.gitignore`) targeting `minSdk 28`, `compileSdk 34`, `targetSdk 34`, package `com.orca.browser`, zero third-party dependencies.
- Created `MainActivity` (plain `Activity`, `Theme.DeviceDefault.NoActionBar`) and `activity_main.xml` displaying Android version/API level, WebView package/version, `Build.SUPPORTED_ABIS`, 64-bit status, total/available RAM, and Orca version name, with a **Copy** button.
- Created `RULES.md` and `PROGRESS.md`.
- Generated `orca-personal.jks` signing key (alias `orca`, 30-year validity) and configured both debug and release builds in `app/build.gradle.kts` to sign with it.
- Added Gradle wrapper files (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.properties`, `gradle/wrapper/gradle-wrapper.jar`).
- Created `.github/workflows/build.yml` to build debug and release APKs on push to `main` or manual dispatch, upload both as workflow artifacts, and publish the release APK to the rolling `latest` GitHub Release.
- Local build and git push skipped per user instruction ("put all files in the orca folder i will manually do things to upload to github"); ready for manual upload to GitHub and verification in GitHub Actions.

## 2026-12-09 — Phase 1a: Browser Core (Prompt 2)
- Added no-compiler desk-check rule to `RULES.md`.
- Moved the Phase 0 device info screen into `DeviceInfoActivity` (`activity_device_info.xml`), opened from the `⋮` menu.
- Added `UrlResolver` (`http`/`https` passthrough, domain/localhost/`https://` completion, and Google search fallback) and `BrowserTab` (single-WebView wrapper with safe settings, cookie/3P-cookie support, `http`/`https`-only navigation, inline main-frame error page with Retry, strict SSL cancellation, and fullscreen video callbacks).
- Built `MainActivity` and `activity_main.xml` with Back, Forward, Reload/Stop, Home, address bar, `⋮` menu (`PopupMenu`), 3 dp loading progress bar, vector icon drawables, immersive fullscreen video handling, and `configChanges` rotation preservation.
- Updated `AndroidManifest.xml` with `INTERNET` permission, `usesCleartextTraffic="true"`, `configChanges` on `MainActivity`, and `DeviceInfoActivity` declaration.
- Desk-checked all Kotlin/XML files and created `TESTS.md` with Prompt 2 test steps.

## 2026-12-09 — Phase 1b: Tabs and Saved Session (Prompt 3)
- Updated `BrowserTab` so `webView` and `savedState` (`Bundle`) are nullable, added `ensureWebView()`, `suspend()` (using `saveState`/`restoreState`), `CookieManager.flush()` on page finish, `setSupportMultipleWindows(false)` with Phase 3.5 comment, and link/image-link long-press detection (`HitTestResult` + `requestFocusNodeHref`).
- Created `TabManager` with `MAX_TABS = 10` and `MAX_LIVE_TABS = 3` (LRU eviction of non-active WebViews, single active attached WebView, `onPause`/`onResume` per tab without `pauseTimers()`).
- Created `SessionStore` saving/restoring `session.json` (`id`, `url`, `title`, `activeIndex`) via `org.json` and atomic temp-file write/rename, restoring only the active tab's WebView on startup.
- Added the 36 dp tab strip row (`HorizontalScrollView` + fixed `+` button, `item_tab_chip.xml`, `ic_add.xml`, `ic_close.xml`) to `activity_main.xml` and `MainActivity`, plus **New tab** in the `⋮` menu, long-press link `PopupMenu`, `onTrimMemory` non-active suspension, and `CookieManager.flush()` + session saving in `onPause`/`onStop`.
- Desk-checked all modified and created files and added Prompt 3 steps to `TESTS.md`.

## 2026-12-09 — Phase 1c: Browsing History (Prompt 4)
- Created `HistoryStore` using framework `SQLiteOpenHelper` (`orca_history.db`, `history` table + `last_visit` index), single-thread background `Executor`, fragment stripping, SQLite 3.22-compatible transaction upsert, parameterized `LIKE` search, `recordingEnabled` flag for future incognito, and 90-day / 5000-row `prune()` at app start.
- Updated `BrowserTab` with `isShowingErrorPage` and `lastRecordedUrl` so `onPageFinished` records only valid `http`/`https` main-frame visits, skips inline error pages, and avoids double-counting reloads.
- Created `HistoryActivity` (`activity_history.xml`, `item_history_header.xml`, `item_history_entry.xml`, `item_history_footer.xml`) with debounced search (250 ms), day-grouped `BaseAdapter` (`Today`, `Yesterday`, `d MMM yyyy`), 300-entry limit + footer note, tap-to-open, long-press menu (Open in new tab / Copy link / Delete), Clear all confirmation `AlertDialog`, and full cleanup in `onDestroy()`.
- Updated `MainActivity` (`⋮ → History`, `startActivityForResult`/`onActivityResult`, `prune()` on startup, `onVisitRecorded`) and `AndroidManifest.xml`.
- Desk-checked all created and edited files and added Prompt 4 steps to `TESTS.md`.

## 2026-12-09 — Phase 1d: Downloads with Pause & Resume (Prompt 5)
- Created `DownloadTask` (`QUEUED`, `RUNNING`, `PAUSED`, `COMPLETED`, `FAILED`, size/status formatting) and `DownloadStore` (`SQLiteOpenHelper` `orca_downloads.db`, single-thread executor, no cookies stored, interrupted active tasks paused on startup).
- Created `FileSaver` isolating API 28 (`Environment.getExternalStoragePublicDirectory`, `renameTo`/copy, `DownloadManager.addCompletedDownload`, `WRITE_EXTERNAL_STORAGE` runtime check) vs API 29+ (`MediaStore.Downloads` with `IS_PENDING`).
- Created `DownloadService` (foreground `dataSync` service with channel, single ongoing progress notification, API 29+ 3-arg `startForeground`, stops itself when no tasks are active).
- Created `DownloadCenter` (singleton with 2-download thread pool, `.part` files, `HttpURLConnection` with 15s/30s timeouts, 32 KB buffer, manual 5-redirect loop with fresh `CookieManager.getCookie` and Referer, `Range` + `If-Range` resume, 206/200/416 handling, 50 MB free-space check, 500 ms UI throttle, 2 s DB save throttle, completion/failure toasts).
- Created `DownloadsActivity` (`activity_downloads.xml`, `item_download_row.xml`, `ic_download.xml`) with Clear finished, live progress list, Pause/Resume/Open action button, long-press menu (Cancel, Copy link, Remove from list, Delete file confirmation), and `ACTION_VIEW` opening.
- Wired `DownloadListener`, `blob:`/`data:` guard, image long-press **Download image**, `⋮ → Downloads`, API 28 storage permission flow, and API 33+ `POST_NOTIFICATIONS` request into `BrowserTab`, `MainActivity`, `AndroidManifest.xml`, and `strings.xml`.
- Desk-checked all created/modified files, fixed `controls` race condition on rapid pause/resume, and added Prompt 5 steps to `TESTS.md`.

## 2026-12-09 — Whole-Project Review & Settings Screen (Prompt 6 / Phase 2.1)
- **Whole-project review (Task 0):** Inspected every Kotlin, XML, drawable, and manifest file; found and fixed a duplicated `val retryUrl = if (` line in `BrowserTab.showErrorPage` that would have failed compilation.
- Created `Prefs` (`SharedPreferences` wrapper `"orca_prefs"`), `ThemeHelper` (`Theme.Orca.Light` / `Theme.Orca.Dark` + `SYSTEM` night mask), `UserAgentHelper` (strips `; wv` and `Version/x.y ` for Google sign-in, and rewrites to desktop Linux Chrome UA when Desktop site is enabled), `styles.xml`, and `arrays.xml`.
- Updated `UrlResolver` to use the chosen search engine's home page and search template (`Google`, `DuckDuckGo`, `Brave`).
- Created `SettingsActivity` (`PreferenceFragment` + `res/xml/preferences.xml`, `activity_settings.xml`, `dialog_clear_data.xml`) with General (Search engine, Dark mode), Pages (Text size 80/100/120/150%, Desktop site), Video (PiP toggle + `FEATURE_PICTURE_IN_PICTURE` check), Privacy (Clear browsing data dialog for History, Cookies & site data, Cache), and About (version name).
- Updated `BrowserTab` (`applySettings`, `textZoom`, UA, `useWideViewPort`/`loadWithOverviewMode`) and `TabManager` (`applySettings()`, `clearCacheOnLiveTabs()`, search-engine home URLs).
- Applied `ThemeHelper.apply` across all 5 Activities, enabled `Settings` in the `⋮` menu, added live theme recreation + settings sync in `MainActivity.onResume`, and added PiP (`supportsPictureInPicture`, `onUserLeaveHint`, `onPictureInPictureModeChanged`, clean `onStop` exit if PiP closed) in `MainActivity` and `AndroidManifest.xml`.
- Desk-checked all changes and added Prompt 6 steps to `TESTS.md`.

## 2026-12-09 — Incognito Mode (Prompt 7 / Phase 2.2)
- Created `IncognitoActivity` (`MainActivity` subclass with `isIncognito = true`, `onNewIntent` for opening a new tab when already running) declared in `AndroidManifest.xml` with `android:process=":incognito"`, `taskAffinity`, `singleTask`, `Orca Incognito` label, dark theme, `configChanges`, and PiP support.
- Created `IncognitoWipe` to clear live WebView cache/history/form data, delete `WebStorage`, remove and flush cookies with a 2-second `Handler` timeout, recursively delete `app_webview_incognito` (and any `*incognito*` cache folders without touching normal `cacheDir`), and call `finishAndRemoveTask()` + `Process.killProcess()`.
- Updated `MainActivity` (`open class`), `BrowserTab`, `TabManager`, `activity_main.xml`, and `strings.xml` so incognito deletes leftovers and sets `WebView.setDataDirectorySuffix("incognito")` before any WebView exists, sets `FLAG_SECURE`, forces `Theme.Orca.Dark`, disables autofill/personalized keyboard learning/`saveFormData`, displays the **Incognito** badge at the left of the tab strip, skips session/history/downloads, shows **New incognito tab** in normal mode and **New tab / Close incognito** in incognito, closes when the last tab or Back on first page is triggered, and cleans up stale `app_webview_incognito` in normal startup if `:incognito` is not running.
- Desk-checked all files and added Prompt 7 steps to `TESTS.md`.

## 2026-12-09 — Ad-Blocking Pipeline & Domain Blocker (Prompt 8 / Phase 3.1)
- Created `AdBlockEngine.kt` (`ResourceType`, `BlockRequest`, `AdBlockEngine` interface, and `AdBlock` per-process singleton with master switch, allowlist, host normalization, simple registrable-domain third-party check, and `ResourceType` guessing) with a placeholder comment for Prompt 9's `RustAdBlockEngine`.
- Created `DomainBlockEngine.kt` loading `app/src/main/assets/blocklist_domains.txt` (3,578 domain entries from Peter Lowe's ad-server list, with `ads.youtube.com` removed) once on a background thread and matching host + parent domains on third-party sub-resources.
- Created `app/src/main/assets/LISTS.md` documenting Peter Lowe's list source URL and download date.
- Updated `Prefs.kt`, `preferences.xml`, and `strings.xml` with **Ad blocking → Block ads and trackers** (default on) and the `shield_allowlist` set.
- Hooked `shouldInterceptRequest` (with main-frame `pageUrl` tracking, per-page `AtomicInteger` blocked counter, and `WebResourceResponse` empty GIF/JS/CSS/text responses) into `BrowserTab.kt`.
- Added the Shield toolbar button (`ic_shield.xml`, `activity_main.xml`) and `AlertDialog` in `MainActivity.kt` (showing blocked count, global-off message, per-site toggle with reload, and in-memory-only allowlist updates in incognito).
- Desk-checked all files and added Prompt 8 steps to `TESTS.md`.

## 2026-12-09 — Rust Ad-Block Engine (Prompt 9 / Phase 3.2)
- Created `rust/orca_adblock/` (`Cargo.toml`, `src/lib.rs`) using `adblock` `0.13.6` (default features) and `jni` `0.21`, implementing `nativeBuild`, `nativeLoad`, `nativeCheck`, and `nativeUnload` for `com.orca.browser.RustBridge` with `EngineBox` (`unsafe impl Send`), `Mutex<Option<EngineBox>>`, panic-safe `catch_unwind` wrappers, `SOURCES.txt` exclusion, and `#[cfg(test)]` helper tests.
- Updated `app/build.gradle.kts` (`abiFilters` for `armeabi-v7a` and `arm64-v8a`), `app/proguard-rules.pro` (keep rules for `RustBridge` and native methods), and `.gitignore` (`rust/**/target/`, `app/src/main/jniLibs/`, `app/src/main/assets/filters/`).
- Updated `.github/workflows/build.yml` to download EasyList, EasyPrivacy, uBO Unbreak, and Fanboy Cookiemonster (with `SOURCES.txt` and 100 KB size checks on required lists), set up stable Rust + `Swatinem/rust-cache@v2` + `cargo-ndk`, build both ARM `.so` libraries for API 28+, and verify their existence and sizes before Gradle builds.
- Created `RustBridge.kt` (`tryLoad` + JNI methods) and `RustAdBlockEngine.kt` (`name = "Rust (adblock)"`, type mapping, safe fallback), renamed `DomainBlockEngine.name` to `"basic"`, and updated `AdBlockEngine.kt` (`AdBlock`) with fast-start binary caching in `filesDir/adblock/` on `THREAD_PRIORITY_BACKGROUND`, `lowMemory` build skip, and strict read-only cache loading in incognito.
- Updated Shield dialog (`MainActivity.kt`, `strings.xml`) and `DeviceInfoActivity.kt` to display the active engine name and whether Rust filter lists are loaded.
- Desk-checked all Rust, YAML, Gradle, ProGuard, and Kotlin changes and added Prompt 9 steps to `TESTS.md`.

## 2026-12-09 — Filter List Updater & Ad-Blocking Settings (Prompt 10 / Phase 3.3)
- Created `FilterSources.kt` matching the 4 filter lists and minimum sizes from `.github/workflows/build.yml`.
- Created `FilterUpdater.kt` (`runUpdate`, `UpdateResult`, `UpdateStatus`) with `AtomicBoolean` single-flight locking, `RustBridge.tryLoad()` availability check, `400 MB` / `lowMemory` guard, HTTPS-only `HttpURLConnection` with `15 s` / `60 s` timeouts and up to 5 redirects, conditional `If-None-Match` / `If-Modified-Since` caching in `filesDir/adblock/lists_meta.json`, `30 MB` cap, text/header validation (`[Adblock` or `!` without NUL bytes), staged `lists_new/` + `engine_new.dat` build, and automatic rollback to `engine_prev.dat` / `lists_prev/` if `nativeLoad` fails.
- Added shared `AdBlock.storageLock`, `onRustEngineLoaded()`, `buildCurrentMetaString()`, `writeMetaFile()`, `RustBridge.isLoaded()`, and `RustAdBlockEngine.markReady()`.
- Created `FilterUpdateJobService.kt` (registered in `AndroidManifest.xml` with `BIND_JOB_SERVICE`, `exported="false"`) and `FilterUpdateScheduler.kt` (weekly, Wi-Fi unmetered, battery-not-low, non-persisted `JobScheduler` scheduled from normal `MainActivity.onCreate` only).
- Added **Update filter lists automatically**, **Update filter lists now**, and **Filter lists** info row to `preferences.xml`, `Prefs.kt`, `SettingsActivity.kt` (posting UI updates to the main thread and guarding against destroyed fragments), and `strings.xml`.
- Updated `TabManager.kt`, `activity_device_info.xml`, `DeviceInfoActivity.kt`, and `strings.xml` with **Orca memory (PSS)**, **Native memory**, **Live tabs / total tabs**, **Incognito process running**, the normal-process note, and a **Refresh** button.
- Desk-checked all created and edited files and added Prompt 10 steps to `TESTS.md`.

## 2026-12-09 — Element Hiding & Redirect Guard (Prompt 11 / Phase 3.4 + 3.5)
- Added approved `androidx.webkit:webkit:1.18.0` dependency in `app/build.gradle.kts`, enabled `android.useAndroidX=true` in `gradle.properties`, documented the exception in `RULES.md`, and added `-keepclassmembers` for `CosmeticBridge` in `app/proguard-rules.pro`.
- Extended `rust/orca_adblock/src/lib.rs` with `EngineState` (16-entry URL→exception cache), `nativeUrlCosmetic`, `nativeGenericSelectors`, `:style()`/procedural filtering, 200 KB / 500-char bounds, and `#[cfg(test)]` cosmetic unit tests.
- Created `CosmeticBridge.kt` (`@JavascriptInterface` `getPageCosmetics`, `getGenericCss` with input/token bounds and blocking state checks), `assets/orca_cosmetic.js` (top-frame IIFE, `<style id="orca-cosmetic">`, initial batched DOM scan, 800 ms throttled `MutationObserver` stopping at 60 s or hidden), and `UserScripts.kt` (`DOCUMENT_START_SCRIPT` via `WebViewCompat` with `onPageStarted` fallback).
- Added redirect & external-app guard to `Prefs.kt`, `preferences.xml`, `strings.xml`, `AndroidManifest.xml` (`<queries>`), `AdBlockEngine.kt`, `BrowserTab.kt` (10s `OnTouchListener` timestamp, cross-site auto-redirect check, safe `intent:`/`mailto:`/`tel:`/`market:` handling with `browser_fallback_url` support and `approvedUrl`), and `MainActivity.kt` + `activity_main.xml` (`guard_bar` with 5s `Don't open` countdown, single-bar enforcement, fullscreen/tab-switch/background dismissal, and `Redirect guard: on/off` in Shield dialog).
- Desk-checked all Rust, JS, XML, Gradle, and Kotlin changes and added Prompt 11 steps to `TESTS.md`.

## 2026-12-09 — YouTube Ad Blocking & AV1 Switch (Prompt 12 / Phase 4.1 + 4.2)
- Added **Block AV1 video** (default ON) and **Use H.264 only** (default OFF) under **Settings → Video**, and **Block YouTube ads** (default ON) under **Settings → Ad blocking** in `Prefs.kt`, `preferences.xml`, `strings.xml`, and `AdBlockEngine.kt`.
- Created `YoutubeBridge.kt` (`OrcaYt.getConfig(host)`), added R8 keep rule in `app/proguard-rules.pro`, and attached it to every WebView in `BrowserTab.kt`.
- Created `app/src/main/assets/orca_codec.js` (blocks `av01` and optionally `vp09`/`vp9`/`vp08`/`vp8` across `MediaSource.isTypeSupported`, `HTMLMediaElement.prototype.canPlayType`, and `MediaCapabilities.decodingInfo`) and `app/src/main/assets/orca_youtube.js` (the fragile YouTube-specific ad-blocking script with `JSON.parse` / `fetch` pruning, `ytInitialPlayerResponse` setter pruning, ad-slot CSS rules, and 500 ms visibility-gated skip/mute fallback; keep isolated for easy updates when YouTube changes).
- Updated `UserScripts.kt` to cache and inject `orca_codec.js` -> `orca_youtube.js` -> `orca_cosmetic.js` in exact order at document start (and in `onPageStarted` fallback).
- Updated `AdBlock.shouldBlock` in `AdBlockEngine.kt` to always allow `googlevideo.com` and `*.googlevideo.com` video stream requests under every engine.
- Desk-checked all Kotlin and JS files line by line and added Prompt 12 steps to `TESTS.md`.

## 2026-12-09 — YouTube Quality & Background Playback (Prompt 13 / Phase 4.3)
- Added **YouTube video quality** (`Auto`, `480p`, `720p` default, `1080p`) and **Background playback** (default ON) under **Settings → Video** in `Prefs.kt`, `arrays.xml`, `preferences.xml`, `strings.xml`, and `AdBlockEngine.kt`.
- Extended `YoutubeBridge.getConfig(host)` to append `q=<0|480|720|1080>,bg=<0|1>` while keeping existing fields compatible.
- Created `app/src/main/assets/orca_ytplayer.js` (`orca_ytplayer v1`, fragile YouTube-internal script: quality selector with max 8 × 750 ms retries per video and visibility/focus override for background playback) and `app/src/main/assets/orca_media.js` (top-frame 300 ms debounced `<video>`/`<audio>` state tracker on all sites), wired into `UserScripts.kt` (`codec -> youtube -> ytplayer -> cosmetic -> media`).
- Created `MediaBridge.kt` (`OrcaMedia`), `BackgroundPlayback.kt` (activity pause/resume policy, 30s background stop grace timer, tab-switch stop, notification Pause script), `BackgroundPlaybackService.kt`, and `IncognitoBackgroundPlaybackService.kt` (`:incognito` process, `"Incognito audio playing"` text, 4-hour `PARTIAL_WAKE_LOCK` `orca:playback`, API 29+ `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK`).
- Updated `AndroidManifest.xml`, `app/proguard-rules.pro`, `BrowserTab.kt` (`onRenderProcessGone`, `suspend`, `destroy`, `onPageStarted` cleanup), and `MainActivity.kt` (PiP-aware `onPause` / `onResume`, `setRendererPriorityPolicy`, `POST_NOTIFICATIONS` reuse, tab-switch stop).
- Desk-checked all Kotlin, JS, XML, and manifest changes and added Prompt 13 steps to `TESTS.md`.

## 2026-12-09 — RAM Budget, Startup, Crash Log, Icon & Final Review (Prompt 14 / Phase 5 + 6)
- **Task 0 (Whole-project review):** Audited every Kotlin, XML, Gradle, YAML, Rust, and JS file; caught and fixed `< 48 dp` toolbar/back buttons, missing `adjustResize` and `allowBackup="false"`, eager startup SQLite/IPC calls, and verified zero missing/unused resources or `.gitignore` conflicts.
- Created `MemoryUsage.kt` (`totalAppPssKb` across all `<package>*` processes off the main thread), `MemoryGuard.kt` (5-second resume-only polling, `lowMemory` sweep, 10-second LRU eviction skipping active & audio-playing tabs, 2-minute toast cap), **Settings → Memory → Memory limit** (`700 MB` default), and `TabManager.suspendLeastRecentlyUsedNonActive()`.
- Delayed non-critical startup work (`cleanupStaleIncognitoDataIfDead`, `HistoryStore.prune()`, `DownloadCenter` init, `FilterUpdateScheduler.scheduleIfEnabled`) by 3 seconds in `MainActivity`, enabled log-only `StrictMode` for debug builds, updated `versionName = "0.9.0"` and `orcaVersionCode` property in `app/build.gradle.kts`, and added `-PorcaVersionCode=${{ github.run_number }}` + APK size/top-15 file reporting to `.github/workflows/build.yml`.
- Created `CrashLogger.kt` (normal process only, 20 KB cap in `filesDir/last_crash.txt`), updated `DeviceInfoActivity.kt` and `activity_device_info.xml` with background-loaded `Total app memory (all processes)`, `Memory limit`, and **Last crash** + **Clear** button (included in **Copy**).
- Added adaptive vector app icon (`ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `mipmap-anydpi-v26/ic_launcher*.xml`), themed `android:windowBackground`, `48 dp` touch targets, `adjustResize`, `README.md`, `UPLOAD_CHECKLIST.md`, and Prompt 14 + First Build checklists in `TESTS.md`.

## 2026-12-09 — Landscape & Portrait Optimization (Prompt 15)
- Audited `AndroidManifest.xml` (no locked orientations or `resizeableActivity="false"`) and added `configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"` to `HistoryActivity`, `DownloadsActivity`, `SettingsActivity`, and `DeviceInfoActivity` (plus `adjustResize` on `HistoryActivity`).
- Created `ResponsiveUi.kt` defining width classes (`COMPACT < 600 dp`, `MEDIUM < 840 dp`, `EXPANDED >= 840 dp`), `isShortHeight` (`< 500 dp`), dp conversions, and `applyCenteredContentWidth` (`640 dp` centered column on `EXPANDED` and landscape `MEDIUM`).
- Added `applyLayoutForConfig()` and `onConfigurationChanged()` in `MainActivity.kt` + `activity_main.xml` to adapt toolbar buttons (moving Forward/Home into **⋮** menu at `COMPACT`), chip max widths (`120`/`160`/`200 dp`), short-height strip/progress compactness (`32 dp`/`2 dp`), 1-row (`560 dp`) vs 2-row guard bar, active-tab scrolling, and safe dismissal of open popups/dialogs without reloading pages or losing focus.
- Added `flagNoExtractUi` to `address_bar` and `history_search`, wrapped `dialog_clear_data.xml` in `ScrollView`, centered all 4 sub-activity columns cleanly on wide/landscape screens, and tracked dialogs/popups across rotation.
- Added **Rotate to landscape for fullscreen video** (`fullscreen_landscape`, default ON) to `Prefs.kt`, `preferences.xml`, `strings.xml`, and `MainActivity.kt` (`SENSOR_LANDSCAPE` in fullscreen with guaranteed `UNSPECIFIED` restoration on exit, PiP, `onStop`, and `onDestroy`).
- Desk-checked all changes and added Prompt 15 test steps to `TESTS.md`.
