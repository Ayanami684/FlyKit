package io.github.aiexile.flykit.ui

import android.content.SharedPreferences
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.aiexile.flykit.R
import io.github.aiexile.flykit.SideResize
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The service retains this listener for the process lifetime. Keep activities out of it.
private object Framework : XposedServiceHelper.OnServiceListener {
    var service by mutableStateOf<XposedService?>(null)
        private set
    init { XposedServiceHelper.registerListener(this) }
    override fun onServiceBind(service: XposedService) { this.service = service }
    override fun onServiceDied(service: XposedService) {
        if (this.service === service) this.service = null
    }
}

@Composable
internal fun SideResizeSwitch() {
    val service = Framework.service
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var resumed by remember { mutableStateOf(false) }
    var prefs by remember(service) { mutableStateOf<SharedPreferences?>(null) }
    var scoped by remember(service) { mutableStateOf(false) }
    var checked by remember(service) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    LaunchedEffect(service, resumed) {
        if (service == null || !resumed) return@LaunchedEffect
        try {
            val (store, active) = withContext(Dispatchers.IO) {
                service.getRemotePreferences(SideResize.GROUP) to ("system" in service.scope)
            }
            checked = store.getBoolean(SideResize.KEY, false)
            scoped = active
            prefs = store
        } catch (error: RuntimeException) {
            prefs = null
            Log.w("FlyKit", "Cannot read window settings", error)
        }
    }
    val store = prefs
    FeatureSwitch(
        title = "禁用左右边缘缩放",
        summary = when {
            store == null -> "请在 LSPosed 中启用 FlyKit"
            !scoped -> "需勾选「系统框架」并软重启"
            else -> "保留左右下角缩放，重新打开小窗生效"
        },
        icon = ImageVector.vectorResource(R.drawable.ic_resize_sides),
        checked = checked, first = true, last = true,
        onChange = if (store == null || saving) null else { value ->
            saving = true
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    runCatching { store.edit().putBoolean(SideResize.KEY, value).commit() }.getOrDefault(false)
                }
                saving = false
                if (saved) checked = value
                else Toast.makeText(context, "保存失败，请检查 LSPosed", Toast.LENGTH_SHORT).show()
            }
        },
    )
}
