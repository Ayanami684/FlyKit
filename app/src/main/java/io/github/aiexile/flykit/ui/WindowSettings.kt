package io.github.aiexile.flykit.ui

import android.content.SharedPreferences
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.itos.coui.layout.Divider
import io.github.aiexile.flykit.Capability
import io.github.aiexile.flykit.OutsideDismiss
import io.github.aiexile.flykit.R
import io.github.aiexile.flykit.SideResize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun WindowSettings() {
    val service = Framework.service
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var resumed by remember { mutableStateOf(false) }
    var prefs by remember(service) { mutableStateOf<SharedPreferences?>(null) }
    val scoped = Framework.granted?.contains(ModuleScope.Resize.target)
    val systemUi = Framework.granted?.contains(ModuleScope.Gesture.target)
    var checked by remember(service) { mutableStateOf(false) }
    var miniMenu by remember(service) { mutableStateOf(false) }
    val modes = listOf("关闭", "单击关闭", "双击关闭")
    var mode by remember(service) { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    LaunchedEffect(service, resumed) {
        if (service == null || !resumed) return@LaunchedEffect
        try {
            val store = withContext(Dispatchers.IO) {
                service.getRemotePreferences(SideResize.GROUP)
            }
            checked = store.getBoolean(SideResize.KEY, false)
            miniMenu = store.getBoolean(OutsideDismiss.MINI_MENU, false)
            mode = store.getInt(OutsideDismiss.KEY, 0).takeIf { it in modes.indices } ?: 0
            prefs = store
        } catch (error: RuntimeException) {
            prefs = null
            Log.w("FlyKit", "Cannot read window settings", error)
        }
    }
    val hooks = Framework.hooks
    val outsideMissing = hooks[Capability.Outside] == false
    val sideMissing = hooks[Capability.Side] == false
    val store = prefs
    fun save(edit: SharedPreferences.Editor.() -> Unit, onSaved: () -> Unit) {
        if (store == null || saving) return
        saving = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { store.edit().apply(edit).commit() }.getOrDefault(false)
            }
            saving = false
            if (saved) onSaved()
            else Toast.makeText(context, "保存失败，请检查 LSPosed", Toast.LENGTH_SHORT).show()
        }
    }
    ChoiceRow(
        title = "点击小窗外部关闭",
        summary = when {
            store == null -> "请在 LSPosed 中启用 FlyKit"
            systemUi != true -> "${modes[mode]} · 请在「设置」中授权系统界面并重启系统界面"
            outsideMissing -> "当前固件的小窗关闭接口不可用"
            mode == 0 -> "关闭"
            mode == 2 -> "双击关闭 · 单击和滑动可操作下层应用，横屏打字时暂停双击关闭"
            else -> "${modes[mode]} · 小窗外的触摸不会传给下层应用"
        },
        current = mode.toString(),
        options = modes.mapIndexed { i, label -> i.toString() to label }.let { if (outsideMissing) it.take(1) else it },
        icon = ImageVector.vectorResource(R.drawable.ic_outside_tap),
        first = true,
        enabled = store != null && !saving && (!outsideMissing || mode != 0),
        onSelect = { value ->
            val selected = value.toInt()
            save({ putInt(OutsideDismiss.KEY, selected) }) { mode = selected }
        },
    )
    Divider()
    FeatureSwitch(
        title = "长按迷你窗",
        summary = when {
            store == null -> "请在 LSPosed 中启用 FlyKit"
            scoped == null -> "请在「设置」中检查系统框架作用域"
            !scoped -> "请在「设置」中申请系统框架作用域并软重启"
            hooks.noMenuActions -> "当前固件的迷你窗接口不可用"
            hooks[Capability.Audio] == false -> "仅支持放大、缩小原生迷你窗"
            hooks[Capability.Resize] == false -> "仅支持切换应用静音"
            else -> "切换应用静音，或放大、缩小原生迷你窗"
        },
        icon = ImageVector.vectorResource(R.drawable.ic_floating_window),
        checked = miniMenu,
        onChange = if (store == null || saving || (hooks.noMenuActions && !miniMenu)) null else { value ->
            save({ putBoolean(OutsideDismiss.MINI_MENU, value) }) { miniMenu = value }
        },
    )
    Divider()
    FeatureSwitch(
        title = "禁用左右边缘缩放",
        summary = when {
            store == null -> "请在 LSPosed 中启用 FlyKit"
            scoped == null -> "请在「设置」中检查系统框架作用域"
            !scoped -> "请在「设置」中申请系统框架作用域并软重启"
            sideMissing -> "当前固件的边缘缩放接口不可用"
            else -> "保留左右下角缩放，重新打开小窗生效"
        },
        icon = ImageVector.vectorResource(R.drawable.ic_resize_sides),
        checked = checked, last = true,
        onChange = if (store == null || saving || (sideMissing && !checked)) null else { value ->
            save({ putBoolean(SideResize.KEY, value) }) { checked = value }
        },
    )
}
