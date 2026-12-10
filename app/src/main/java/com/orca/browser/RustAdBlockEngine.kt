package com.orca.browser

class RustAdBlockEngine : AdBlockEngine {

    @Volatile
    private var ready: Boolean = false

    override val name: String = "Rust (adblock)"

    override val isReady: Boolean
        get() = ready

    fun markReady(ready: Boolean) {
        this.ready = ready
    }

    fun load(datPath: String): Boolean {
        return try {
            val ok = RustBridge.nativeLoad(datPath)
            ready = ok
            ok
        } catch (_: Throwable) {
            ready = false
            false
        }
    }

    override fun shouldBlock(request: BlockRequest): Boolean {
        if (!ready) return false
        if (request.type == ResourceType.DOCUMENT) return false
        return try {
            RustBridge.nativeCheck(
                request.url,
                request.pageUrl ?: request.url,
                mapResourceType(request.type)
            )
        } catch (_: Throwable) {
            false
        }
    }

    private fun mapResourceType(type: ResourceType): String {
        return when (type) {
            ResourceType.DOCUMENT -> "document"
            ResourceType.SUBDOCUMENT -> "subdocument"
            ResourceType.SCRIPT -> "script"
            ResourceType.STYLESHEET -> "stylesheet"
            ResourceType.IMAGE -> "image"
            ResourceType.FONT -> "font"
            ResourceType.MEDIA -> "media"
            ResourceType.XHR -> "xhr"
            ResourceType.OTHER -> "other"
        }
    }
}
