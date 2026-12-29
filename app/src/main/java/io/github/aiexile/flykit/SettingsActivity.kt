package io.github.aiexile.flykit

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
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
    private val shortcutsChanged = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == "apps") settings = EdgeSettings.read(prefs, packageName)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch(Dispatchers.IO) { ApkDownloads.cleanup(applicationContext) }
        splashScreen.finishLaunchAnimation()
        enableEdgeToEdge()
        // ColorOS 17 needs a layout update after attachment to send continuous BackEvents.
        if (Build.VERSION.SDK_INT == 37) {
            window.decorView.post { window.attributes = window.attributes }
        }
        setContent {
            EdgeScreen(settings, apps, loadFailed, ::loadApps, ::save, ::restartScope)
        }
    }

    override fun onStart() {
        super.onStart()
        store.registerOnSharedPreferenceChangeListener(shortcutsChanged)
        settings = EdgeSettings.read(store, packageName)
        loadApps()
    }

    override fun onStop() {
        store.unregisterOnSharedPreferenceChangeListener(shortcutsChanged)
        super.onStop()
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
        synchronized(store) {
            val current = EdgeSettings.read(store, packageName)
            if (current.apps != settings.apps) {
                settings = current
                return
            }
            updated.writeTo(store)
            settings = updated
        }
        contentResolver.notifyChange(ConfigProvider.URI, null, 0)
    }

    private fun restartScope() {
        lifecycleScope.launch {
            Toast.makeText(this@SettingsActivity, "正在请求重启系统界面…", Toast.LENGTH_SHORT).show()
            val result = withContext(Dispatchers.IO) { ProcessRestart.systemUi() }
            Toast.makeText(this@SettingsActivity, result, Toast.LENGTH_LONG).show()
        }
    }
}

// The module process only enumerates launcher activities, with the same checks as Zoom.
private suspend fun Context.launcherApps() = withContext(Dispatchers.IO) {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val pm = packageManager
    val size = (46 * resources.displayMetrics.density).toInt().coerceIn(48, 192)
    val tools = SidebarTool.values().filter { it.available(pm) }.map {
        AppEntry(it.id, it.title, it.icon(pm, size).asImageBitmap())
    }
    val entries = linkedMapOf<String, AppEntry>()
    for (match in pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))) {
        ensureActive()
        val info = match.activityInfo ?: continue
        val pkg = info.packageName
        if (!info.exported || !info.enabled || !info.applicationInfo.enabled || info.permission != null ||
            info.applicationInfo.flags and ApplicationInfo.FLAG_SUSPENDED != 0 ||
            pkg == "com.android.systemui" || pkg in entries) continue
        val name = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
        val icon = runCatching { Zoom.fullIcon(info.loadIcon(pm), size).asImageBitmap() }.getOrNull()
        entries[pkg] = AppEntry(pkg, name, icon)
    }
    val collator = Collator.getInstance()
    tools + entries.values.sortedWith { a, b -> collator.compare(a.label, b.label) }
}
