# Keep default Android optimization rules; no extra keep rules needed for Phase 0.
-keep class com.orca.browser.RustBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-keepclassmembers class com.orca.browser.CosmeticBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class com.orca.browser.YoutubeBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class com.orca.browser.MediaBridge {
    @android.webkit.JavascriptInterface <methods>;
}
