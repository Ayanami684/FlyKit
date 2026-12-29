package io.github.aiexile.flykit

import android.graphics.Bitmap
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Shared by successive windows. Store only launcher data and bounded bitmaps, never views. */
internal class MenuCache(private val zoom: Zoom) {
    class Page(val tools: List<Zoom.Item>, val apps: List<Zoom.Item>, val icons: Map<String, Bitmap>) {
        // Build the initial list on the cache worker, once per launcher snapshot.
        val collapsed = MenuRow.rows(this, "", false)
    }

    // Serialize icon work independently of gesture handling, shortcut saves and launches.
    private companion object {
        val worker = Dispatchers.IO.limitedParallelism(1)
    }
    private val size by lazy { (46 * zoom.context.resources.displayMetrics.density).roundToInt().coerceIn(1, 192) }
    private val recent = LruCache<String, Bitmap>(24)
    @Volatile var page: Page? = null
        private set
    @Volatile private var warming = false

    fun warm() {
        if (page != null || warming) return
        warming = true
        CoroutineScope(worker).launch {
            try {
                if (zoom.menuCache === this@MenuCache) prepare()
            } finally {
                warming = false
            }
        }
    }

    // Publish a complete first page atomically so reopening never waits for visible tiles.
    private fun prepare(): Page? {
        page?.let { return it }
        return try {
            val pm = zoom.context.packageManager
            val tools = SidebarTool.values().filter { it.available(pm) }.map { Zoom.Item(it.id, it.title, null) }
            val apps = zoom.menuApps()
            // Include the four small icons in the collapsed tool folder.
            val first = tools.take(11) + apps.take(if (tools.size <= 4) 20 else 12)
            val icons = buildMap {
                for (item in first) {
                    if (zoom.menuCache !== this@MenuCache) return null
                    readIcon(item)?.let { put(item.id, it) }
                }
            }
            Page(tools, apps, icons).also { page = it }
        } catch (error: RuntimeException) {
            Log.w(Zoom.TAG, "Launcher list unavailable", error)
            null
        }
    }

    private fun readIcon(item: Zoom.Item): Bitmap? = try {
        val pm = zoom.context.packageManager
        item.activity?.let { Zoom.fullIcon(it.loadIcon(pm), size) }
            ?: SidebarTool.find(item.id)?.icon(pm, size)
    } catch (_: RuntimeException) {
        null // An application may have been removed while scrolling.
    }

    suspend fun load(): Page? = page ?: withContext(worker) { prepare() }

    fun cached(item: Zoom.Item): Bitmap? = page?.icons?.get(item.id) ?: recent.get(item.id)

    suspend fun icon(item: Zoom.Item): Bitmap? = withContext(worker) {
        cached(item) ?: readIcon(item)?.also { recent.put(item.id, it) }
    }
}
