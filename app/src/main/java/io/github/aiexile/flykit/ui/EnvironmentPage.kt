package io.github.aiexile.flykit.ui

import android.os.Build
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import io.github.aiexile.flykit.BuildConfig
import io.github.aiexile.flykit.LogExport
import io.github.aiexile.flykit.ScopeDiagnostics
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@Composable
internal fun EnvironmentPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var collecting by remember { mutableStateOf(false) }
    var saved by rememberSaveable { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(true) }
    var report by remember { mutableStateOf<Bundle?>(null) }
    LaunchedEffect(attempt) {
        checking = true
        report = ScopeDiagnostics.check(context.contentResolver)
        checking = false
    }
    val result = report
    Group(title = "运行环境") {
        val framework = when {
            checking -> "正在检测…"
            result == null -> "未获取到框架信息"
            else -> "${result.getString("framework")} · API ${result.getInt("api")}"
        }
        SettingRow("Xposed 框架", framework, first = true)
        Divider()
        SettingRow("模块版本", "FlyKit ${BuildConfig.VERSION_NAME} · libxposed API 101")
        Divider()
        SettingRow("侧滑手势作用域", "系统界面 · ${ScopeDiagnostics.HOST}")
        Divider()
        SettingRow("小窗缩放作用域", "系统框架 · system", last = true)
    }
    Group(title = "设备信息") {
        SettingRow("当前设备", "${Build.MANUFACTURER} ${Build.MODEL}", first = true)
        Divider()
        SettingRow("系统版本", "Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）")
        Divider()
        SettingRow("固件版本", Build.DISPLAY)
        Divider()
        val processor = listOf(Build.SOC_MANUFACTURER, Build.SOC_MODEL)
            .filterNot { it.isBlank() || it == Build.UNKNOWN }.joinToString(" ")
        SettingRow("处理器", processor.ifEmpty { Build.HARDWARE }, last = true)
    }
    Group(title = "诊断") {
        val status = when {
            checking -> "正在等待系统界面回应…"
            Build.VERSION.SDK_INT != 37 -> "当前系统版本不在适配范围内，需要 Android 17（API 37）。"
            result == null -> "系统界面未回应。请检查 LSPosed 作用域、全面屏手势，更新模块后需重启系统界面。"
            result.getString("module") != BuildConfig.VERSION_NAME ->
                "系统界面仍在使用 ${result.getString("module")}，请重启作用域。"
            !result.getBoolean("ready") -> "系统界面已回应，手势接口不可用。请检查固件版本。"
            else -> "手势接口已挂载，已加载 ${result.getInt("slots")} 个快捷项。"
        }
        SettingRow("系统界面", status, first = true)
        Divider()
        SettingRow("重新检测", "向当前系统界面请求运行状态", enabled = !checking,
            onClick = { attempt++ })
        Divider()
        SettingRow("收集详细日志", when {
            collecting -> "正在保存手势和系统动画记录…"
            else -> saved ?: "闪屏或误滑后点击，保存到下载/FlyKit。会请求 Root 补充系统记录，仅保存在本机。"
        }, enabled = !collecting, last = true, onClick = {
            collecting = true
            scope.launch {
                try {
                    saved = LogExport.save(context.contentResolver)
                } catch (_: Exception) {
                    ensureActive()
                    saved = "保存失败，请检查可用空间后重试"
                } finally {
                    collecting = false
                }
            }
        })
    }
}
