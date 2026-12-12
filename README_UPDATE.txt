ORCA UPDATE FOLDER — PROMPT 16 (Quiet Redirect & Pop-Up Guard + Multi-Window Support)
==========================================================================================

How to upload this update to GitHub:
1. Upload everything inside update/app/... into your repo root (keeping the exact app/src/... paths).
2. Open update/_paste_by_hand/.gitignore and paste its contents into .gitignore at your repo root
   (some file uploaders skip hidden dotfiles like .gitignore).
3. Replace .github/workflows/build.yml with Claude's main.yml workflow file
   (left untouched in this update).

Files included in update/:
- app/src/main/java/com/orca/browser/Prefs.kt
- app/src/main/java/com/orca/browser/AdBlockEngine.kt
- app/src/main/java/com/orca/browser/BrowserTab.kt
- app/src/main/java/com/orca/browser/TabManager.kt
- app/src/main/java/com/orca/browser/MainActivity.kt
- app/src/main/res/xml/preferences.xml
- app/src/main/res/values/strings.xml
- app/src/main/res/layout/activity_main.xml
- _paste_by_hand/.gitignore
- README_UPDATE.txt
