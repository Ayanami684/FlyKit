package io.github.aiexile.flykit.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import io.github.aiexile.flykit.Capability
import io.github.aiexile.flykit.DeviceInfo
import io.github.aiexile.flykit.LogExport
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
    val checking = Framework.checking
    val hooks = Framework.hooks
    val result = hooks.ui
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
        ScopeRow("迷你窗与小窗缩放作用域", ModuleScope.Resize, last = true)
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
    Group(title = "功能兼容性") {
        Capability.entries.forEachIndexed { index, feature ->
            if (index != 0) Divider()
            val scope = if (feature.system) ModuleScope.Resize else ModuleScope.Gesture
            val restart = if (feature.system) "软重启 Android" else "重启系统界面"
            val source = hooks.source(feature)
            val status = when {
                checking -> "正在检测…"
                Build.VERSION.SDK_INT != 37 -> "仅适配 Android 17"
                Framework.granted?.contains(scope.target) == false -> "未授权${scope.label}"
                source == null -> "${scope.label}未回应，请检查作用域或$restart"
                hooks[feature] == null -> "诊断版本不匹配，请$restart"
                hooks[feature] == false -> "接口不可用"
                feature == Capability.Gesture && !source.getBoolean("initialized") -> "已挂载，等待导航初始化"
                feature == Capability.Gesture && !source.getBoolean("interior") -> "部分可用，仅支持导航边缘"
                feature == Capability.Gesture -> "已挂载，已加载 ${source.getInt("slots")} 个快捷项"
                feature == Capability.Audio || feature == Capability.Resize -> "接口匹配"
                else -> "已挂载"
            }
            SettingRow(feature.title, status, first = index == 0, last = index == Capability.entries.lastIndex)
        }
    }
    Group(title = "诊断") {
        SettingRow("重新检测", "向系统界面和系统框架请求运行状态", enabled = !checking, first = true,
            onClick = { Framework.check(context.contentResolver) })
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
