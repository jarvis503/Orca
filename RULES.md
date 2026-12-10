# Orca Project Rules

**In every future task, read `RULES.md` first.**

## Hard Rules (apply now and forever)
1. **Language:** Kotlin. **minSdk 28** (Android 9). `compileSdk` and `targetSdk` **34**.
2. **UI Toolkit:** No Jetpack Compose, no Flutter, no React Native. Use plain Android Views (XML layouts).
3. **Zero extra libraries for now:** Use only the Android framework and the Kotlin standard library. Any library added in the future must be approved in a prompt from Claude.
   - **Approved exception (Prompt 11):** `androidx.webkit:webkit` (`1.18.0`) is the only approved external library so Orca can inject scripts at document start via `WebViewCompat.addDocumentStartJavaScript`. No other AndroidX, AppCompat, or Compose libraries are permitted.
4. **Light is the main goal:** Small APK, low RAM, fast start on slow eMMC storage. No analytics, no crash reporters, no ads, no network calls except what a feature needs.
5. **Scope discipline:** Do one task at a time and do not add features that were not requested.
6. **Project invariants:** Never silently change `minSdk`, package name (`com.orca.browser`), or dependencies.

## Workflow & Reporting Rules
- **Plain language:** Always report results in plain, short language for a non-coder.
- **One task at a time:** Complete and verify one task before starting the next.
- **No compiler locally:** No compiler is available. Write simple code, avoid clever tricks, and desk-check every task.
- **Progress log:** Log every change in `PROGRESS.md` with the date.
- **Git commits:** Write clear, descriptive git commit messages.
- **New dependencies:** Any new dependency approved in a prompt must be named in your report with its reason and approximate size.

## Signing Key Note
- `orca-personal.jks` (alias `orca`) is committed directly to this repository **ONLY because the repository is private and the app is for personal use**.
- Keeping this single key lets every GitHub Actions build sign debug and release APKs with the same signature, so Android updates the app in place without needing to uninstall it and lose data.
- Never make this repository public while `orca-personal.jks` and its signing passwords are in the repository history.
