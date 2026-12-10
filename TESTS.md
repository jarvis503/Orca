# Orca Manual Test Checklist

Run these checks on the tablet once the APK is installed.

## FIRST BUILD CHECKLIST
Before running the feature sections below, check these right after your first GitHub Actions build:
1. **GitHub build is green:** Confirm the **Build Orca APK** workflow finished with green checkmarks, `liborca_adblock.so` built for both `arm64-v8a` and `armeabi-v7a`, and inspect the **Report APK sizes and largest entries** log step.
2. **APK installs cleanly:** Install `app-release.apk` on your tablet and confirm the new Orca adaptive whale-fin icon appears in the Android launcher.
3. **Device info baseline:** Open Orca → tap **⋮ → Device info**, and confirm:
   - **Android** and **WebView** versions show properly
   - **ABIs** matches your tablet (`arm64-v8a` or `armeabi-v7a`)
   - **Ad block engine** transitions from `basic` to `Rust (adblock), lists loaded: yes`
   - **Last crash** shows `None`
4. Proceed through the Prompt test sections below in order (Prompt 2 through Prompt 14).

## Prompt 2 — Browser Core (Phase 1a)
1. **Launch & Home:** Open Orca. Confirm Google (`https://www.google.com`) loads automatically and the address bar shows its full URL.
2. **Domain entry:** Tap the address bar (confirm existing text selects all), type `example.com`, and press Go. Confirm `https://example.com` opens.
3. **Search entry:** Type `cats` in the address bar and press Go. Confirm a Google search for `cats` opens.
4. **Do not overwrite while typing:** Start loading a slow page, tap the address bar, and begin typing. Confirm the address bar does not replace what you are typing when the page updates.
5. **Toolbar navigation:** Tap **Back**, **Forward**, **Reload** (confirm it turns into **Stop** while loading and the thin progress bar appears), and **Home** (returns to Google). Confirm Back and Forward look dimmed when unavailable.
6. **Scheme guard:** Tap an external-app link (such as a `mailto:` or `intent:` link) if encountered. Confirm it does not crash or leave Orca.
7. **Error page & SSL:** Turn off Wi-Fi and open a site (or open an invalid address like `https://nonexistent.invalid`). Confirm Orca shows its built-in error page with a **Retry** link. Turn Wi-Fi back on and tap **Retry** to confirm it loads. (On a site with a bad SSL certificate, confirm Orca cancels and shows the error page instead of continuing.)
8. **Fullscreen video & rotation:** Play a video (for example on YouTube) and tap fullscreen. Confirm the video fills the whole screen with toolbar and system bars hidden. Rotate the tablet while playing or loading a page and confirm the page/video is not lost. Press the tablet **Back** button to exit fullscreen first, then press **Back** again to go back in page history.
9. **Menu & Device Info:** Tap **⋮** → confirm **Settings (coming soon)** is disabled (greyed out), and tap **Device info** → confirm the device info screen opens and **Copy** copies all lines.

## Prompt 3 — Tabs & Saved Session (Phase 1b)
1. **Open 3 tabs:** Tap **+** (or **⋮ → New tab**) twice so 3 tabs are open. Confirm the new tab loads Google and focuses + selects all in the address bar, and that the active tab chip looks distinct from inactive chips.
2. **Switch & close tabs:** Load different sites in 3 tabs, switch between them, and close the middle tab with **✕**. Confirm the tab to its left becomes active.
3. **Close all tabs:** Close every remaining tab one by one. Confirm Orca never shows zero tabs and opens a fresh Google tab when the last tab is closed.
4. **Tab limit & low-RAM tab suspension:** Open 5 tabs (load a distinct page in each). Confirm the oldest tabs still reload/restore cleanly when selected. Keep tapping **+** up to 10 tabs and confirm the 11th attempt shows **"Tab limit reached"**.
5. **Press Home and return:** With multiple tabs open, press the tablet **Home** button, wait 10–15 seconds, and return to Orca. Confirm all tabs and pages are still there.
6. **Force-stop & login persistence:** Log into a site in one tab, then open Android **Settings → Apps → Orca → Force stop**, and reopen Orca. Confirm all open tabs return (inactive tabs load when you tap them) and your login still works.
7. **Long-press a link:** Long-press a link on any page (including an image link). Confirm a menu appears with **Open in new tab** and **Copy link**, and test both.
8. **Rotation with multiple tabs:** Open 3 tabs and rotate the tablet between portrait and landscape. Confirm tabs and the current page stay intact and the tab strip scrolls cleanly.
9. **Fullscreen video in a tab:** Play a video in one of the tabs and tap fullscreen. Confirm both the tab strip and toolbar disappear, and pressing **Back** exits fullscreen without closing the tab.

## Prompt 4 — Browsing History (Phase 1c)
1. **Visit 3 sites:** Open 3 different websites, then tap **⋮ → History**. Confirm all 3 appear under **"Today"** with title and URL.
2. **Duplicate URLs & reload:** Visit the same website twice (or reload it, or visit with a `#section` fragment), then open **History**. Confirm there is only **one** entry for that URL.
3. **Search:** Type part of a page title or URL into the History search box. Confirm the list filters shortly after typing stops. Clear search to see all entries again.
4. **Tap to open:** Tap an entry in History. Confirm History closes and the page opens in the **current tab**.
5. **Long-press menu:** Open History and long-press an entry. Test **Open in new tab**, **Copy link**, and **Delete** (confirm the deleted entry disappears right away and stays gone after reopening History).
6. **Clear all:** Tap **Clear all**, tap **Cancel** first to confirm nothing is deleted, then tap **Clear all → Delete**. Confirm **"No history"** appears.
7. **Error pages excluded:** Turn off Wi-Fi, try to open `https://nonexistent.invalid` so the built-in error page appears, turn Wi-Fi back on, and check **History**. Confirm the failed page is **not** in history.
8. **Persistence across restart:** Visit a site, force-stop or close Orca, reopen Orca, and open **History**. Confirm your history is still there.

## Prompt 5 — Downloads with Pause & Resume (Phase 1d)
1. **Basic file download:** Download a PDF or ZIP file from a website. Confirm the "Downloading…" toast appears, the notification shows progress and disappears when finished, "Download complete" toast appears, and the file is visible in the tablet's **Files** app under **Downloads**.
2. **Pause and resume large file:** Download a large file (about 100 MB), open **⋮ → Downloads**, tap **Pause**, wait a moment, then tap **Resume**. Confirm the percentage continues from where it paused instead of restarting from 0%.
3. **Network drop & resume:** Start a large download, turn off Wi-Fi mid-download, and confirm it changes to **Failed**. Turn Wi-Fi back on and tap **Resume** to confirm it continues and finishes.
4. **Force-stop recovery:** Start a download, force-stop Orca from Android **Settings → Apps → Orca → Force stop**, and reopen Orca. Open **Downloads** and confirm the interrupted item is **Paused** (did not auto-start) and **Resume** continues it.
5. **Concurrency limit (2 active):** Start 3 downloads at the same time. Confirm 2 show **Running** progress and the 3rd shows **Waiting…** until one finishes.
6. **Download image:** Long-press an image on a webpage and tap **Download image**. Confirm the image saves to the **Downloads** folder.
7. **Logged-in download:** Download a file from a website you are logged into. Confirm the file downloads properly (not a login page).
8. **Unsupported `blob:` link:** Tap a `blob:` or `data:` download link. Confirm Orca shows **"This kind of download is not supported yet"** and does not crash.
9. **Open file:** Tap **Open** on a completed PDF or image in **Downloads**. Confirm an app opens it (or shows **"No app can open this file"** if none is installed).
10. **Cancel, Remove from list, Delete file:** Long-press an active/paused download → **Cancel** (confirm it disappears and partial file is removed). On a completed item, test **Remove from list** (row disappears, file stays in Downloads) vs **Delete file** (confirm dialog, row and file in Downloads are both removed).
11. **Clear finished:** Tap **Clear finished** in **Downloads**. Confirm completed/failed rows disappear while files already saved remain in the **Downloads** folder.

## Prompt 6 — Settings Screen & Working Settings (Phase 2.1)
1. **Open Settings & About:** Tap **⋮ → Settings**. Confirm all 5 sections (**General**, **Pages**, **Video**, **Privacy**, **About**) appear and **Orca** under **About** shows version `0.1.0` and is non-clickable.
2. **Search engine:** Change **Search engine** to **DuckDuckGo** (or **Brave**), go back, open a **New tab** (tap **+**), and search for `cats`. Confirm the new tab opened DuckDuckGo's home page and the search went to DuckDuckGo. Repeat or switch back to Google.
3. **Dark mode:** Change **Dark mode** to **Light**, then **Dark**, then **System**. Confirm Settings switches right away and returning to the browser updates the tab strip, toolbar, **History**, **Downloads**, and **Device info** screens to match.
4. **Text size:** Set **Text size** to **150%**, return to a webpage, and confirm text becomes noticeably larger without restarting Orca. Change back to **100%** and confirm it shrinks back.
5. **Desktop site:** Open `wikipedia.org`, then turn **Desktop site** ON in Settings and return. Confirm the active tab reloads and shows the desktop layout; turn it OFF and confirm it returns to mobile layout.
6. **Clear browsing data:**
   - Open **Clear browsing data** → confirm the warning *"Clearing cookies logs you out of websites."* appears and all 3 checkboxes start unchecked.
   - Tick **only History** and tap **Clear** → confirm `"Cleared"` toast appears, History is empty, and any logged-in website stays logged in.
   - Log into a site, then open **Clear browsing data**, tick **Cookies and site data**, and tap **Clear** → confirm the site is now logged out.
7. **Google account sign-in:** Visit `accounts.google.com` in mobile mode and try signing in. Confirm Google does not block Orca as an unsupported WebView.
8. **Picture-in-picture:** Play a video fullscreen, then press the tablet **Home** button. Confirm the video shrinks into a floating PiP window (if the tablet does not support PiP, confirm the Settings row is disabled and says *"Not supported on this device"*). Test both expanding PiP back to fullscreen and closing PiP with **X** (then reopening Orca to confirm there is no black/frozen screen).

## Prompt 7 — Incognito Mode (Phase 2.2)
1. **Separate login/cookie store:** Log in to a website in normal mode, then tap **⋮ → New incognito tab** and open that same website. Confirm you are **not** logged in inside incognito.
2. **Wiped on close:** Log in to a website inside incognito, close incognito, then open **New incognito tab** again and visit that site. Confirm you are **not** logged in again, while the normal browser is still logged in.
3. **No history recorded:** Visit 2–3 pages in incognito, close incognito, then open **⋮ → History** in normal mode. Confirm none of the incognito pages appear in History.
4. **Screenshots & recent-apps privacy:** While in incognito, try taking a tablet screenshot (confirm Android blocks it) and open the tablet's recent-apps switcher. Confirm **"Orca Incognito"** appears as its own separate entry with a blank/hidden preview.
5. **Close incognito & Back behavior:**
   - Open 2 tabs in incognito and close them one by one with **✕**. Confirm closing the last tab closes incognito and removes it from recent apps.
   - Reopen incognito and test **⋮ → Close incognito**.
   - Reopen incognito and press the tablet **Back** button on the first page (no back history). Confirm incognito closes immediately.
6. **Downloads blocked in incognito:** Tap a download link (or check image long-press) in incognito. Confirm a toast says **"Downloads are not available in incognito yet"** and **Download image** is not shown.
7. **Normal tabs preserved & backgrounding incognito:** Open tabs in normal mode, use incognito, press **Home** while in incognito and return (confirm incognito tabs are still there while running), then close incognito and check normal mode (confirm all normal tabs are untouched).
8. **Fullscreen video, rotation & tab limit in incognito:** Play a fullscreen video in incognito, rotate the tablet in incognito, and open 4+ tabs in incognito to confirm the live-tab limit and suspension work normally.

## Prompt 8 — Ad-Blocking Pipeline & Domain Blocker (Phase 3.1)
1. **News site blocking:** Open an ad-heavy news website (e.g. a major news portal) and wait for it to finish loading. Confirm the Shield icon in the toolbar looks solid (active), tap it, and confirm **"Blocked on this page:"** shows a number greater than 0 while the page layout and images look normal.
2. **Per-site Shield off / on:** Tap **Turn off for this site** in the Shield dialog. Confirm the Shield icon dims, the page reloads, ads appear, and tapping the Shield shows `0` blocked. Tap **Turn on for this site** and confirm blocking resumes.
3. **Global master switch:** Open **⋮ → Settings → Ad blocking** and turn **Block ads and trackers** OFF. Return to the browser and reload — confirm the Shield icon is dimmed, no requests are blocked, and the Shield dialog says *"Ad blocking is turned off in Settings."* Turn it back ON.
4. **Incognito isolation:** With Shield ON, open **⋮ → New incognito tab** and visit an ad-heavy site → confirm blocking works. Turn Shield off for that site inside incognito, close incognito, and check normal mode → confirm the site is **still blocked** in normal mode.
5. **First-party content, Google Search & YouTube:** Verify a website's own images/scripts load properly, Google Search works normally, and YouTube videos still play without breaking.
6. **Allowlist persistence & dialog rotation:** Turn Shield off for one site in normal mode, force-stop and reopen Orca, and confirm Shield is still off for that site. Open the Shield dialog and rotate the tablet between portrait and landscape to confirm the dialog stays cleanly on screen.

## Prompt 9 — Rust Ad-Block Engine (Phase 3.2)
1. **First launch engine transition & memory:** After installing the new APK on the tablet, open **⋮ → Device info** immediately. Confirm **Ad block engine** starts as `basic` (`lists loaded: no`), wait up to about a minute on first launch while the cache builds, then reopen **Device info** and confirm it changes to `Rust (adblock), lists loaded: yes`. Note **Total RAM** and **Available RAM** in Device info both before and after the Rust engine loads.
2. **Fast-start on restart:** Force-stop Orca, reopen it, and check **Device info** (or tap the **Shield** button) right away — confirm **Rust (adblock)** is ready almost immediately from cached `engine.dat` without waiting for a rebuild.
3. **Shield dialog engine line & higher block count:** Open an ad-heavy news website and tap the **Shield** button. Confirm the dialog shows `Engine: Rust (adblock)` and that **Blocked on this page:** is noticeably **higher** than with the basic blocker in Prompt 8.
4. **Normal browsing compatibility:** Open common sites (Google, Wikipedia, a shopping site, and a news site) and confirm they load and look normal without broken layouts.
5. **Shield switch & cookie banners:** Toggle Shield off/on for a site and confirm the site reloads and stops/resumes blocking as before. Notice that most cookie banners still show (element hiding / cosmetic filters come in a later prompt).
6. **Incognito shares cached engine safely:** After normal mode has loaded `Rust (adblock)` at least once, open **⋮ → New incognito tab** and tap **Shield** on a page — confirm it also shows `Engine: Rust (adblock)` and blocks requests without writing files.
7. **Fallback resilience:** In a build without `liborca_adblock.so` or without `assets/filters/`, confirm Orca never crashes and continues blocking with `basic`.

## Prompt 10 — Filter List Updater & Ad-Blocking Settings (Phase 3.3)
1. **Settings rows visible:** Open **⋮ → Settings → Ad blocking**. Confirm the 3 new rows appear below **Block ads and trackers**: **Update filter lists automatically** (ON by default, summary `"Wi-Fi only, about once a week"`), **Update filter lists now**, and **Filter lists** (non-clickable, showing `Rust (adblock) · not updated yet (using built-in lists)` before the first update).
2. **Manual update on Wi-Fi:** With Wi-Fi connected, tap **Update filter lists now**. Confirm a `"Updating filter lists…"` toast appears, taps while running are ignored, then a completion toast (`"Filter lists updated"` or `"Filter lists are already up to date"`) appears and the **Filter lists** summary updates to `Rust (adblock) · updated <today's date>`.
3. **Second tap uses 304 conditional check:** Tap **Update filter lists now** again straight away. Confirm it finishes quickly with `"Filter lists are already up to date"` without re-downloading full files.
4. **Offline failure safety:** Turn Wi-Fi OFF (airplane mode or disconnect), tap **Update filter lists now**, and confirm a `"Could not connect"` toast appears and ad blocking still works normally on loaded pages. Turn Wi-Fi back ON.
5. **Auto-update switch & browsing checks:** Toggle **Update filter lists automatically** OFF and back ON to confirm no crash. After an update, visit an ad-heavy news site and confirm blocking still works, normal sites (Google, Wikipedia) still look normal, and restarting Orca still loads `Rust (adblock)`.
6. **Device info memory stats & Refresh:** Open **⋮ → Device info**. Confirm the new lines **Orca memory (PSS)**, **Native memory**, **Live tabs: N of 3, total tabs: M**, **Incognito process running: no**, and `"Memory shown is for the normal process only."` are displayed and included when tapping **Copy**. Tap **Refresh** and confirm values recalculate cleanly.
7. **Incognito process detection:** Open **⋮ → New incognito tab**, leave incognito running, switch back to normal mode, open **⋮ → Device info**, tap **Refresh** if already open, and confirm **Incognito process running: yes**.
8. **Fallback resilience when native library missing:** In a build where `liborca_adblock.so` is absent, confirm **Filter lists** shows `"Basic blocker (Rust engine not loaded)"` and tapping **Update filter lists now** shows `"Rust engine is not available on this device"` without crashing.

## Prompt 11 — Element Hiding & Redirect Guard (Phase 3.4 + 3.5)
1. **Empty ad boxes and cookie banners hidden:** Open an ad-heavy news website and confirm empty ad gaps/boxes from Prompt 10 are mostly hidden. Open a European news website and confirm its cookie banner is hidden while the page can still be scrolled normally.
2. **Normal websites intact & Shield toggle:** Open Wikipedia, Google, and a shopping site and confirm nothing important is hidden. Turn **Shield** off for a site — confirm the page reloads and ad boxes/cookie banners reappear; turn it back on to hide them again.
3. **Scroll smoothness:** Scroll up and down a long dynamic page (e.g., news feed) and confirm scrolling stays smooth with no visible stutter.
4. **Auto-redirect guard bar & countdown:** Open a page that attempts an automatic cross-site redirect without a tap. Confirm the bottom bar appears with `Redirect to <host>`, **Don't open (5)** counting down every second, and **Open**. Doing nothing for 5 seconds dismisses the bar and cancels the redirect. Reload and tap **Open** — confirm the page navigates once without prompting a second time for that URL.
5. **Normal browsing & logins unaffected:** Tap regular links and log into a website (form submit + server redirect) — confirm the guard bar never interrupts normal clicks or logins.
6. **External app links (`intent:` / `market:`):** Tap a link/banner pointing to another app (e.g. `intent:` or `market:`). Confirm the bar shows **Open another app?** with **Don't open** / **Open**. Switch tabs while the bar is visible and confirm it disappears immediately.
7. **Settings switch & Incognito:** Open **⋮ → Settings → Ad blocking** and confirm **Redirect and pop-up guard** turns the guard off/on cleanly; check **Shield** dialog shows `Redirect guard: on` / `off`. Open **Incognito** and confirm both element hiding and the redirect guard behave the same as in normal mode.
8. **Fallback resilience:** In a build without `liborca_adblock.so` or filter lists, confirm Orca still runs cleanly with nothing hidden by cosmetic filters and the redirect guard still working.

## Prompt 12 — YouTube Ad Blocking & AV1 Switch (Phase 4.1 + 4.2)
1. **YouTube playback & ad blocking:** Open `m.youtube.com` and play 5–10 different videos (including ones that usually play pre-roll ads). Confirm no video ads play, and the home feed and search results show no sponsored cards. Note any ad type that still slips through (pre-roll / mid-roll / banner / feed) to report back.
2. **Shield & Settings switches work:** Turn **Shield** off for `m.youtube.com` and reload — confirm YouTube ads come back; turn Shield back on and reload. Next open **⋮ → Settings → Ad blocking → Block YouTube ads**, turn it OFF, reload YouTube and confirm ads come back; turn it back ON.
3. **Normal YouTube features work:** Verify normal playback, seeking, captions, fullscreen video, comments, and logging in all work cleanly.
4. **Codec checks in Stats for nerds:** Enable YouTube's **Stats for nerds** on a video that supports AV1:
   - With default settings (**Block AV1 video** ON, **Use H.264 only** OFF): confirm the video codec is `vp09` or `avc1`, **not** `av01`.
   - Turn **Use H.264 only** ON, reload the page, and confirm the codec becomes `avc1` (turn **Use H.264 only** back OFF afterward).
   - Turn **Block AV1 video** OFF, reload, and confirm the codec may switch to `av01` (and may stutter on the tablet); turn **Block AV1 video** back ON afterward.
5. **Embedded players, other sites & Incognito:** Open a YouTube video embedded on another website and confirm it plays cleanly without AV1/ad issues. Confirm non-YouTube websites are unaffected, and open **Incognito** to confirm both YouTube ad blocking and the AV1 codec rule behave identically there.

## Prompt 13 — YouTube Quality & Background Playback (Phase 4.3)
1. **Quality setting:**
   - Open `m.youtube.com` and play a 1080p-capable video under default **720p** (**Settings → Video → YouTube video quality**), check **Stats for nerds** and confirm resolution picks 720p (note if quality never changes).
   - Switch to **480p** and reload → confirm 480p; switch to **1080p** and reload → confirm 1080p (note whether it stutters, and test **Use H.264 only** ON/OFF to see if H.264 helps); switch to **Auto (YouTube decides)** and reload → confirm YouTube decides; test a video capped below 1080p under **1080p** setting → confirm it falls back cleanly to the best lower quality.
2. **Background playback & notification:**
   - Play a music video on `m.youtube.com`, then press tablet **Home**. Confirm audio keeps playing and a `"Background playback"` notification (`Orca` + page title + **Pause** button) appears.
   - Turn the tablet screen off and wait ~5 minutes → confirm audio keeps playing.
   - Tap **Pause** in the notification → confirm audio stops, notification disappears, and returning to Orca leaves the page healthy.
   - Turn **Background playback** OFF in **Settings → Video** → press Home while playing → confirm audio stops as before.
3. **Interaction with PiP, tabs, playlists, incognito & other sites:**
   - Play a **fullscreen** video and press **Home** → confirm it opens Picture-in-Picture (not the background audio service).
   - Switch to another tab while a video plays → confirm the music in the first tab stops (accepted).
   - Play a playlist on YouTube and lock/leave Orca → confirm the next track keeps playing in background (wait ~5–10s between tracks cleanly within the 30s grace timer).
   - Repeat background playback in **Incognito** → confirm notification says `"Incognito audio playing"` (never the page title).
   - Test a non-YouTube audio/podcast webpage → confirm background audio continues if the site allows it.
   - Test denying `POST_NOTIFICATIONS` on Android 13+ → confirm background playback works without crashing, and check battery/RAM numbers in **Device info**.

## Prompt 14 — RAM Budget, Startup, Crash Log & Icon (Phase 5 + 6)
1. **Memory limit setting:** Open **⋮ → Settings → Memory** and confirm **Memory limit** is present with **700 MB** selected by default (`300 MB`, `400 MB`, `500 MB`, `700 MB`, `1000 MB`).
2. **Record baseline RAM numbers (send these to Claude):** Open **⋮ → Device info** and note **Total app memory (all processes)**, **Memory limit**, **Orca memory (PSS)**, **Native memory**, and **Live tabs / total tabs** for:
   - (a) Fresh start with 1 tab on Google
   - (b) 1 tab with a YouTube video playing at 720p
   - (c) 3 tabs open
3. **RAM budget eviction at 300 MB vs 1000 MB:** Open 4 heavy tabs, set **Memory limit** to **300 MB**, return to the browser for 10–20 seconds, then open **Device info** — confirm background tabs get suspended (`Live tabs` drops below 3) and reload cleanly when tapped back. Confirm the **active** tab is never closed (and shows `"Memory limit reached by the current page"` toast at most once every 2 minutes if a single heavy page exceeds 300 MB). Set **Memory limit** to **1000 MB** and confirm background tabs stay alive longer. Reset to **700 MB** afterward.
4. **Startup speed & UI polish:** Force-stop Orca and launch it again — confirm the address bar, toolbar, and first page appear quickly. Check that toolbar icons are comfortable to tap, the dark-mode startup has no white flash, typing in the address bar resizes cleanly above the keyboard, and the launcher icon looks sharp in both portrait and landscape.
5. **Crash log viewer:** Confirm **Last crash** in **Device info** says `None` normally, and that **Clear** works cleanly. (If Orca ever crashes during testing, reopen Orca → open **Device info** → tap **Copy** and send the crash text to Claude.)

## Prompt 15 — Landscape & Portrait Optimization
1. **Browsing & rotation (3 tabs):** Open 3 tabs with pages loaded, type partial text into the address bar, and rotate between portrait and landscape. Confirm all 3 tabs, scroll positions, and the typed text + cursor position stay intact without reloading, and the tab strip scrolls so the active tab remains visible.
2. **Toolbar, tab strip & keyboard:** Confirm at `COMPACT` width (< 600 dp) **Forward** and **Home** move into **⋮** menu and toolbar buttons remain easy to tap (`>= 48 dp`), while on landscape/tablet width all toolbar buttons appear without cramping the 160 dp+ address bar. Focus the address bar or History search in landscape and confirm the keyboard stays compact (`flagNoExtractUi`) instead of covering the entire screen.
3. **Other screens in landscape & rotation:** Open **History**, **Downloads**, **Settings**, and **Device info** in landscape — confirm content centers cleanly (`640 dp` max column width rather than stretching edge-to-edge), scrolls smoothly when taller than the screen (including **Clear browsing data** dialog), and keeps search text, scroll position, and active downloads uninterrupted when rotating.
4. **Fullscreen video rotation & PiP:** Play a video and tap fullscreen — confirm it rotates to landscape automatically (when **Settings → Video → Rotate to landscape for fullscreen video** is ON) and restores orientation when exiting fullscreen, entering PiP, or pressing Home. Turn that setting OFF and confirm fullscreen stays in the current orientation.
5. **Guard bar, split-screen & Incognito:** Trigger the redirect guard bar in both portrait (`COMPACT` two-row layout) and landscape (centered `560 dp` single-row layout) and rotate while the countdown runs. Test split-screen multi-window resize if supported, and confirm **Incognito** behaves identically.
