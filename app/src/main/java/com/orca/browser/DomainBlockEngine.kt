package com.orca.browser

import android.content.Context
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class DomainBlockEngine(context: Context) : AdBlockEngine {

    private val appContext = context.applicationContext
    private val loadStarted = AtomicBoolean(false)

    @Volatile
    private var ready: Boolean = false

    @Volatile
    private var blockedDomains: Set<String> = emptySet()

    override val name: String = "basic"

    override val isReady: Boolean
        get() = ready

    fun startLoading() {
        if (!loadStarted.compareAndSet(false, true)) return
        Thread {
            try {
                appContext.assets.open(BLOCKLIST_ASSET).bufferedReader(Charsets.UTF_8).use { reader ->
                    val set = HashSet<String>(4096)
                    reader.forEachLine { rawLine ->
                        val commentIdx = rawLine.indexOf('#')
                        val clean = (if (commentIdx >= 0) rawLine.substring(0, commentIdx) else rawLine)
                            .trim()
                            .lowercase(Locale.US)
                        if (clean.isNotEmpty()) {
                            set.add(clean)
                        }
                    }
                    blockedDomains = set
                    ready = true
                }
            } catch (_: Exception) {
                ready = false
            }
        }.start()
    }

    override fun shouldBlock(request: BlockRequest): Boolean {
        if (!ready) return false
        if (!request.isThirdParty) return false
        if (request.type == ResourceType.DOCUMENT) return false
        if (request.pageHost.isNullOrBlank()) return false

        val host = request.host.trim().lowercase(Locale.US).trimEnd('.')
        if (host.isEmpty()) return false

        val domains = blockedDomains
        var candidate = host
        while (candidate.contains('.')) {
            if (domains.contains(candidate)) {
                return true
            }
            val dotIdx = candidate.indexOf('.')
            if (dotIdx < 0 || dotIdx + 1 >= candidate.length) break
            candidate = candidate.substring(dotIdx + 1)
        }
        return false
    }

    companion object {
        private const val BLOCKLIST_ASSET = "blocklist_domains.txt"
    }
}
