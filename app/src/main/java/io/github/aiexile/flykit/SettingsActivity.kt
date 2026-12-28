package io.github.aiexile.flykit

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import io.github.aiexile.flykit.ui.AppEntry
import io.github.aiexile.flykit.ui.EdgeScreen
import io.github.aiexile.flykit.ui.finishLaunchAnimation
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : ComponentActivity() {
    private val store by lazy { getSharedPreferences(ConfigProvider.STORE, MODE_PRIVATE) }
    private var settings by mutableStateOf(EdgeSettings())
    private var apps by mutableStateOf<List<AppEntry>?>(null)
    private var loadFailed by mutableStateOf(false)
    private var loading: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        splashScreen.finishLaunchAnimation()
        enableEdgeToEdge()
        setContent {
            EdgeScreen(settings, apps, loadFailed, ::loadApps, ::save)
        }
    }

    override fun onStart() {
        super.onStart()
        settings = EdgeSettings.read(store, packageName)
        loadApps()
    }

    private fun loadApps() {
        loading?.cancel()
        loadFailed = false
        loading = lifecycleScope.launch {
            try {
                apps = applicationContext.launcherApps()
            } catch (error: RuntimeException) {
                ensureActive()
                loadFailed = true
            }
        }
    }

    private fun save(updated: EdgeSettings) {
        if (updated == settings) return
        updated.writeTo(store)
        settings = updated
        contentResolver.notifyChange(ConfigProvider.URI, null, 0)
    }
}

// The module process only enumerates launcher activities, with the same checks as Zoom.
private suspend fun Context.launcherApps() = withContext(Dispatchers.IO) {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val pm = packageManager
    val size = (40 * resources.displayMetrics.density).toInt().coerceIn(48, 160)
    val entries = linkedMapOf<String, AppEntry>()
    for (match in pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))) {
        ensureActive()
        val info = match.activityInfo ?: continue
        val pkg = info.packageName
        if (!info.exported || !info.enabled || !info.applicationInfo.enabled || info.permission != null ||
            info.applicationInfo.flags and ApplicationInfo.FLAG_SUSPENDED != 0 ||
            pkg == "com.android.systemui" || pkg in entries) continue
        val name = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
        val icon = runCatching { info.loadIcon(pm).toBitmap(size, size).asImageBitmap() }.getOrNull()
        entries[pkg] = AppEntry(pkg, name, icon)
    }
    val collator = Collator.getInstance()
    entries.values.sortedWith { a, b -> collator.compare(a.label, b.label) }
}
