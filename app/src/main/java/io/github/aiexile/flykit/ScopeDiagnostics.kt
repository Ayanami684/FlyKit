package io.github.aiexile.flykit

import android.content.ContentResolver
import android.os.Bundle
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** No stored "active" flag. Every check waits for the currently running SystemUI. */
internal object ScopeDiagnostics {
    const val HOST = Zoom.HOST
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Bundle>>()

    @JvmStatic fun report(token: String, reply: Bundle) {
        pending[token]?.complete(reply)
    }

    suspend fun check(resolver: ContentResolver, trace: Boolean = false): Bundle? = withContext(Dispatchers.IO) {
        val token = (if (trace) "trace-" else "") + UUID.randomUUID().toString()
        val response = CompletableDeferred<Bundle>()
        pending[token] = response
        try {
            val request = ConfigProvider.PROBE.buildUpon().appendPath(token).build()
            resolver.notifyChange(request, null, 0)
            withTimeoutOrNull(2500) { response.await() }
        } catch (_: SecurityException) {
            null
        } finally {
            pending.remove(token)
        }
    }
}
