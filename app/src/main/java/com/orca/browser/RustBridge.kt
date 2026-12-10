package com.orca.browser

object RustBridge {

    @Volatile
    private var loaded: Boolean = false

    fun tryLoad(): Boolean {
        if (loaded) return true
        synchronized(this) {
            if (loaded) return true
            return try {
                System.loadLibrary("orca_adblock")
                loaded = true
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    fun isLoaded(): Boolean = loaded

    @JvmStatic
    external fun nativeBuild(listsDir: String, outDat: String): Boolean

    @JvmStatic
    external fun nativeLoad(datPath: String): Boolean

    @JvmStatic
    external fun nativeCheck(url: String, sourceUrl: String, requestType: String): Boolean

    @JvmStatic
    external fun nativeUrlCosmetic(url: String): String

    @JvmStatic
    external fun nativeGenericSelectors(pageUrl: String, classes: String, ids: String): String

    @JvmStatic
    external fun nativeUnload()
}
