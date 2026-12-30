package io.github.aiexile.flykit

import android.content.ContentResolver
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

internal object LogExport {
    private const val COMMAND = "logcat -d -v epoch -b events -b main -b system -s " +
        "input_interaction:I input_focus:I input_cancel:I ShellRecents:V SystemGestures:V " +
        "ShellBackPreview:V wm_wallpaper_surface:I wm_on_resume_called:I wm_on_paused_called:I " +
        "wm_on_stop_called:I || exit 1; " +
        "dumpsys -t 3 activity service com.android.launcher/com.android.quickstep.TouchInteractionService || true"

    // One user-initiated dump. Never write the raw command output to storage.
    private suspend fun systemEvents(now: Long): List<GestureReport.Entry>? = coroutineScope {
        val process = try {
            ProcessBuilder("su", "-c", COMMAND).redirectErrorStream(true).start()
        } catch (_: java.io.IOException) {
            return@coroutineScope null
        } catch (_: SecurityException) {
            return@coroutineScope null
        }
        val reader = async(Dispatchers.IO) {
            try {
                process.inputStream.bufferedReader().useLines { lines ->
                    val recent = ArrayDeque<GestureReport.Entry>()
                    var launcher = false
                    lines.forEach { line ->
                        if (line.trim() == "ActiveGestureLog history:") launcher = true
                        val entry = (if (launcher) GestureReport.launcherEvent(line, now)
                            else GestureReport.systemEvent(line)) ?: return@forEach
                        if (recent.size == 3000) recent.removeFirst()
                        recent.addLast(entry)
                    }
                    recent
                }
            } catch (_: java.io.IOException) { null }
        }
        try {
            if (process.waitFor(12, TimeUnit.SECONDS) && process.exitValue() == 0) reader.await() else null
        } finally {
            if (process.isAlive) process.destroyForcibly()
            process.inputStream.close()
        }
    }

    suspend fun save(resolver: ContentResolver): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
        val hooks = ScopeDiagnostics.check(resolver, trace = true)
        val reply = hooks.ui
        val trace = reply?.getString("trace")
        val system = systemEvents(now)
        val report = buildString {
            appendLine("FlyKit ${BuildConfig.VERSION_NAME} captured=$stamp")
            appendLine("${Build.MANUFACTURER} ${Build.MODEL} Android ${Build.VERSION.RELEASE} ${Build.DISPLAY}")
            appendLine("SystemUI module=${reply?.getString("module")} ready=${reply?.getBoolean("ready")} " +
                "framework=${reply?.getString("framework")} slots=${reply?.getInt("slots")}")
            appendLine("system_server module=${hooks.system?.getString("module")}")
            appendLine(Capability.entries.joinToString(" ") { "${it.key}=${hooks[it] ?: "unknown"}" })
            appendLine("System log available=${system != null} claimAxesDp=3 revealDp=50")
            append(GestureReport.timeline(trace ?: "No SystemUI trace", system.orEmpty(), now))
        }
        val name = "FlyKit-$stamp.txt"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/FlyKit")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val file = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(file)).bufferedWriter().use { it.write(report) }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            check(resolver.update(file, values, null, null) == 1)
        } catch (e: Exception) {
            resolver.delete(file, null, null)
            throw e
        }
        val status = when {
            trace == null && system.isNullOrEmpty() -> "未获取到记录，请检查系统界面和 Root 授权"
            trace == null -> "已保存系统记录，未获取到模块记录"
            system.isNullOrEmpty() -> "已保存模块记录，未获取到系统日志"
            else -> "已保存"
        }
        "$status\nDownload/FlyKit/$name"
    }
}
