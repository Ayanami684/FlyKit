package io.github.aiexile.flykit

import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** One menu opening. Load the launcher list and visible icons on FlyKit's existing worker. */
internal class MenuCatalog(private val zoom: Zoom, snapshot: Zoom.Config, private val size: Int) {
    private val worker = zoom.worker.asCoroutineDispatcher()
    private val icons = LruCache<String, ImageBitmap>(48)
    // Keep the six existing slots available even after scrolling past the cache limit.
    private val slots = snapshot.apps.filterNot { it.pkg == BuildConfig.APPLICATION_ID }
    private val slotIcons = slots.associate { it.pkg to it.icon.asImageBitmap() }
    val original = slots.map { Zoom.Item(it.pkg, it.title, null) }
    var tools by mutableStateOf(emptyList<Zoom.Item>())
        private set
    var apps by mutableStateOf<List<Zoom.Item>?>(null)
        private set
    var failed by mutableStateOf(false)
        private set

    suspend fun load() {
        tools = withContext(worker) {
            val pm = zoom.context.packageManager
            SidebarTool.values().filter { it.available(pm) }.map { Zoom.Item(it.id, it.title, null) }
        }
        apps = withContext(worker) {
            try {
                zoom.menuApps()
            } catch (error: RuntimeException) {
                Log.w(Zoom.TAG, "Launcher list unavailable", error)
                null
            }
        }
        failed = apps == null
    }

    fun cached(item: Zoom.Item): ImageBitmap? = slotIcons[item.id] ?: icons.get(item.id)

    suspend fun icon(item: Zoom.Item): ImageBitmap? = withContext(worker) {
        cached(item) ?: try {
            val pm = zoom.context.packageManager
            val bitmap = item.activity?.let { Zoom.fullIcon(it.loadIcon(pm), size) }
                ?: SidebarTool.find(item.id)?.icon(pm, size)
            bitmap?.asImageBitmap()?.also { icons.put(item.id, it) }
        } catch (_: RuntimeException) {
            null // An application may have been removed while scrolling.
        }
    }
}
