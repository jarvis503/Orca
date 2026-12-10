# GitHub Upload Checklist (Private Repo)

Because Orca includes a personal APK signing keystore (`orca-personal.jks`), **always upload this project to a PRIVATE GitHub repository**. Never make the repository public.

## 1. Files and folders you MUST upload
Make sure hidden files/folders (starting with `.`) are visible when selecting/copying:
- `.github/` (especially `.github/workflows/build.yml`)
- `.gitignore`
- `build.gradle.kts`
- `settings.gradle.kts`
- `gradle.properties`
- `gradlew` and `gradlew.bat`
- `gradle/wrapper/gradle-wrapper.jar` and `gradle/wrapper/gradle-wrapper.properties`
- `orca-personal.jks`
- `app/` (source code, `build.gradle.kts`, `proguard-rules.pro`, `src/main/...`)
- `rust/` (`rust/orca_adblock/Cargo.toml` and `rust/orca_adblock/src/lib.rs`)
- `RULES.md`, `PROGRESS.md`, `TESTS.md`, `README.md`, `UPLOAD_CHECKLIST.md`

## 2. Generated folders you must NOT upload
If any of these folders appear on your PC, do not upload them (GitHub Actions creates fresh ones during the build, and `.gitignore` already ignores them):
- `rust/**/target/`
- `app/src/main/jniLibs/`
- `app/src/main/assets/filters/`
- `build/` and `app/build/`
- `.gradle/`
- `local.properties`

## 3. Quick check on `.gitignore`
Before committing/uploading, verify `.gitignore` has:
- `!orca-personal.jks` at the bottom (so Git does NOT skip your signing key)
- No line ignoring `*.jar` or `gradle-wrapper.jar` (already verified: neither is ignored)
- Lines ignoring `rust/**/target/`, `app/src/main/jniLibs/`, and `app/src/main/assets/filters/`

## 4. Finding your APK after a green build
1. Open your repository on GitHub → click the **Actions** tab → open the latest **Build Orca APK** workflow run.
2. Wait until all steps show green checkmarks (~5–15 minutes on the very first run while Rust compiles).
3. Scroll down to **Artifacts** on that workflow run page (or open **Releases → Orca Latest** on the right side of the repo page for `orca-release.apk`):
   - Download **`orca-release-apk`** (`app-release.apk`) for daily use on your tablet (smaller and faster).
   - **`orca-debug-apk`** (`app-debug.apk`) is only needed if testing debug logs.
