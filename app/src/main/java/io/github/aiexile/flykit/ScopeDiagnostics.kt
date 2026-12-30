package io.github.aiexile.flykit

import android.content.ContentResolver
import android.os.Bundle
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal enum class Capability(val key: String, val title: String, val system: Boolean = false) {
    Gesture(HookReport.GESTURE, "侧滑手势"),
    Outside(HookReport.OUTSIDE, "点击小窗外部关闭"),
    Side(HookReport.SIDE, "禁用左右边缘缩放", true),
    Menu(HookReport.MENU, "长按迷你窗", true),
    Audio(HookReport.AUDIO, "迷你窗静音", true),
    Resize(HookReport.RESIZE, "迷你窗原生缩放", true),
}

/** One token, two independent callers. Missing or older reports never disable a switch. */
internal object ScopeDiagnostics {
    const val HOST = Zoom.HOST

    data class Results(val ui: Bundle? = null, val system: Bundle? = null) {
        fun source(feature: Capability) = if (feature.system) system else ui

        operator fun get(feature: Capability): Boolean? {
            val report = source(feature) ?: return null
            if (report.getString("module") != BuildConfig.VERSION_NAME ||
                report.getInt("protocol") != HookReport.PROTOCOL || !report.containsKey(feature.key)
            ) return null
            return report.getBoolean(feature.key)
        }

        val noMenuActions get() = this[Capability.Menu] == false ||
            (this[Capability.Audio] == false && this[Capability.Resize] == false)
    }

    internal class Request {
        val complete = CompletableDeferred<Unit>()
        private var ui: Bundle? = null
        private var system: Bundle? = null

        @Synchronized fun accept(server: Boolean, reply: Bundle) {
            if (server) system = system ?: reply else ui = ui ?: reply
            if (ui != null && system != null) complete.complete(Unit)
        }

        @Synchronized fun results() = Results(ui, system)
    }

    private val pending = ConcurrentHashMap<String, Request>()

    @JvmStatic fun report(token: String, system: Boolean, reply: Bundle) {
        pending[token]?.accept(system, reply)
    }

    suspend fun check(resolver: ContentResolver, trace: Boolean = false): Results = withContext(Dispatchers.IO) {
        val token = (if (trace) "trace-" else "") + UUID.randomUUID().toString()
        val response = Request()
        pending[token] = response
        try {
            val request = ConfigProvider.PROBE.buildUpon().appendPath(token).build()
            resolver.notifyChange(request, null, 0)
            withTimeoutOrNull(2500) { response.complete.await() }
            response.results()
        } catch (_: SecurityException) {
            Results()
        } finally {
            pending.remove(token)
        }
    }
}
