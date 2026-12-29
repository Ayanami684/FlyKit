package io.github.aiexile.flykit.ui

import android.os.Build
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import io.github.aiexile.flykit.BuildConfig
import io.github.aiexile.flykit.DeviceInfo
import io.github.aiexile.flykit.LogExport
import io.github.aiexile.flykit.ScopeDiagnostics
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@Composable
internal fun EnvironmentPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val device by produceState<DeviceInfo?>(null) { value = DeviceInfo.read(context.contentResolver) }
    var collecting by remember { mutableStateOf(false) }
    var saved by rememberSaveable { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(true) }
    var report by remember { mutableStateOf<Bundle?>(null) }
    LaunchedEffect(attempt) {
        Framework.refresh()
        checking = true
        report = ScopeDiagnostics.check(context.contentResolver)
        checking = false
    }
    val result = report
    Group(title = "运行环境") {
        val framework = Framework.description ?: when {
            checking -> "正在检测…"
            result == null -> "未获取到框架信息"
            else -> "${result.getString("framework")} · API ${result.getInt("api")}"
        }
        SettingRow("Xposed 框架", framework, first = true)
        Divider()
        SettingRow("模块版本", "FlyKit ${BuildConfig.VERSION_NAME} · libxposed API ${XposedService.API_102}")
        Divider()
        ScopeRow("侧滑手势与小窗关闭作用域", ModuleScope.Gesture)
        Divider()
        ScopeRow("小窗缩放作用域", ModuleScope.Resize, last = true)
    }
    Group(title = "设备信息") {
        SettingRow("当前设备", device?.name ?: "正在读取…", first = true)
        Divider()
        SettingRow("系统版本", "Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）")
        Divider()
        SettingRow("固件版本", Build.DISPLAY)
        Divider()
        SettingRow("处理器", device?.processor ?: "正在读取…", last = true)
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

@Composable
private fun ScopeRow(title: String, scope: ModuleScope, last: Boolean = false) {
    val granted = Framework.granted?.contains(scope.target)
    val status = when {
        Framework.service == null -> "请先在 LSPosed 中启用 FlyKit"
        Framework.pending == scope -> "请在 LSPosed 中确认申请"
        Framework.readFailed -> "读取失败，点击重试"
        granted == null -> "正在查询…"
        granted -> "已授权，${scope.restart}"
        Framework.pending != null -> "未授权，请先完成另一项申请"
        Framework.failed == scope -> "未获授权，点击重新申请"
        else -> "未授权，点击申请"
    }
    val summary = "${scope.label} · $status"
    if (Framework.pending == null && (Framework.readFailed || granted == false)) {
        FeatureLink(title, summary, last = last) {
            if (Framework.readFailed) Framework.refresh() else Framework.requestScope(scope)
        }
    } else {
        SettingRow(title, summary, last = last)
    }
}
