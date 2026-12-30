package io.github.aiexile.flykit.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.menu.ProvideCouiMenuBackdrop
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import io.github.aiexile.flykit.Capability
import io.github.aiexile.flykit.CornerRadii
import io.github.aiexile.flykit.EdgeSettings
import io.github.aiexile.flykit.R
import io.github.aiexile.flykit.SidebarTool

internal data class AppEntry(val packageName: String, val label: String, val icon: ImageBitmap?) {
    val isTool = SidebarTool.find(packageName) != null
}

private enum class Panel { Exclusions, Help, Restart, Motion }

@Composable
internal fun EdgeScreen(
    settings: EdgeSettings,
    apps: List<AppEntry>?,
    loadFailed: Boolean,
    retry: () -> Unit,
    save: (EdgeSettings) -> Unit,
    restartScope: () -> Unit,
) {
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    val resolver = LocalContext.current.contentResolver
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { Framework.check(resolver) }
    val unsupported = Framework.hooks[Capability.Gesture] == false
    val dismiss = { panel = null }
    val self = LocalContext.current.packageName
    val app = LocalContext.current.applicationContext
    val updates = remember(app) { UpdateSession(app) }
    LaunchedEffect(updates) { updates.refresh() }
    val launchable = remember(apps, self) { apps?.filterNot { it.packageName == self } }
    val excludable = remember(apps) { apps?.filterNot { it.isTool } }
    val available = remember(launchable, settings.apps) {
        launchable?.count { it.packageName in settings.apps } ?: 0
    }
    CouiTheme {
        ProvideCouiMenuBackdrop { backdrop ->
            Box(backdrop.fillMaxSize().background(CouiPageDefaults.themeColors().background)) {
                IrisPages(
                    updates = updates,
                    allowPrompt = panel == null,
                    showHelp = { panel = Panel.Help },
                    restartScope = { panel = Panel.Restart },
                    detail = { page, back ->
                        when (page) {
                            DetailPage.Preview -> TriggerPreview(settings.side, back)
                            DetailPage.Updates -> UpdatePage(updates, back)
                            DetailPage.Shortcuts, DetailPage.Enable -> ShortcutPage(
                                apps = launchable, settings = settings, requestedEnable = page == DetailPage.Enable,
                                loadFailed = loadFailed, retry = retry, onDismiss = back,
                                save = save,
                            )
                        }
                    },
                    features = { open ->
                        FlymeGuide()
                        Group {
                            FeatureSwitch(
                                title = "启用侧滑小窗",
                                summary = if (unsupported) "当前固件的手势接口不可用" else "从屏幕下角向内斜滑",
                                icon = ImageVector.vectorResource(R.drawable.ic_floating_window),
                                checked = settings.enabled,
                                first = true, last = true,
                                destination = DetailPage.Enable,
                                onChange = if (unsupported && !settings.enabled) null else { enabled ->
                                    if (enabled && available == 0) open(DetailPage.Enable)
                                    else save(settings.copy(enabled = enabled))
                                },
                            )
                        }
                        Group(title = "轮盘") {
                            FeatureLink(
                                title = "轮盘快捷项",
                                summary = when {
                                    loadFailed -> "无法读取应用，进入后重试"
                                    apps == null -> "正在读取应用…"
                                    available == 0 -> "选择工具和应用，最多 ${EdgeSettings.MAX_APPS} 个"
                                    else -> "已选 $available / ${EdgeSettings.MAX_APPS} · 工具与应用"
                                },
                                icon = CouiIcons.Filled.Grid,
                                first = true,
                                destination = DetailPage.Shortcuts,
                            ) { open(DetailPage.Shortcuts) }
                            Divider()
                            FeatureLink(
                                title = "动效风格",
                                summary = settings.wheelStyle.label,
                                icon = ImageVector.vectorResource(R.drawable.ic_wheel_motion),
                            ) { panel = Panel.Motion }
                            Divider()
                            FeatureSwitch(
                                title = "松手关闭轮盘",
                                summary = "未选中图标时，松手即收起",
                                icon = ImageVector.vectorResource(R.drawable.ic_wheel_close),
                                checked = settings.closeOnRelease,
                                onChange = { save(settings.copy(closeOnRelease = it)) },
                            )
                            Divider()
                            FeatureLink(
                                title = "停用名单",
                                summary = when {
                                    loadFailed -> "无法读取应用，轻触重试"
                                    settings.excluded.isEmpty() -> "在指定应用中暂停手势"
                                    else -> "已停用 ${settings.excluded.size} 个应用"
                                },
                                icon = ImageVector.vectorResource(R.drawable.ic_exclusions),
                                last = true,
                            ) { if (loadFailed) retry() else panel = Panel.Exclusions }
                        }
                        val sides = listOf("左右下角", "左下角", "右下角")
                        Group(title = "手势") {
                            ChoiceRow(
                                title = "触发角",
                                summary = sides[settings.side],
                                current = settings.side.toString(),
                                options = sides.mapIndexed { i, name -> i.toString() to name },
                                icon = ImageVector.vectorResource(R.drawable.ic_trigger_corners),
                                first = true,
                                onSelect = { save(settings.copy(side = it.toInt())) },
                            )
                            Divider()
                            FeatureSwitch(
                                title = "横屏停用",
                                summary = "",
                                icon = ImageVector.vectorResource(R.drawable.ic_landscape_off),
                                checked = settings.portraitOnly,
                                onChange = { save(settings.copy(portraitOnly = it)) },
                            )
                            Divider()
                            FeatureLink(
                                title = "查看触发范围", summary = "",
                                icon = ImageVector.vectorResource(R.drawable.ic_trigger_area), last = true,
                                destination = DetailPage.Preview,
                            ) { open(DetailPage.Preview) }
                        }
                        Group(title = "系统小窗") { WindowSettings() }
                    },
                    settings = { EnvironmentPage() },
                )
                when (panel) {
                    Panel.Motion -> WheelStyleDialog(settings, launchable, dismiss) { style ->
                        save(settings.copy(wheelStyle = style))
                        dismiss()
                    }
                    Panel.Restart -> CouiAlertDialog(
                        visible = true, title = "重启作用域",
                        message = "仅重启系统界面（SystemUI），状态栏和导航栏会短暂消失。此操作需要 Root 授权。",
                        confirmText = "重启", dismissText = "取消",
                        onConfirm = { dismiss(); restartScope() }, onDismiss = dismiss,
                    )
                    Panel.Help -> CouiAlertDialog(
                        visible = true, title = "使用说明",
                        message = "在 LSPosed 中启用模块，进入 FlyKit「设置」申请「侧滑手势与小窗关闭作用域」，授权后重启系统界面。\n\n在「系统小窗」中可选择单击或双击小窗外部关闭。单击关闭时会拦截小窗外的触摸。双击关闭时，单击和滑动可操作下层应用，双击的第一下也会传给下层。\n\n要使用长按迷你窗或禁用小窗左右边缘缩放，还需申请迷你窗与小窗缩放作用域，授权后软重启 Android。开启后仍可拖动两个下角调整大小。\n\n在「轮盘快捷项」中选择工具和应用，长按图标拖动排序。修改自动保存。\n\n在应用内从下角向内斜滑，滑到图标上松手即可选中。滑回原来的屏幕角可直接收起轮盘。默认也可以先松手再点选，开启「松手关闭轮盘」后，在空白处松手就会收起。\n\n点「更多」搜索工具和应用，点「编辑」增删轮盘快捷项，点「完成」保存。\n\n在桌面、最近任务、系统通话界面、分屏、游戏模式和游戏应用中，手势自动停用。展开通知栏或控制中心时也会停用。小窗和工具支持情况由系统决定。",
                        confirmText = "知道了", onConfirm = dismiss, onDismiss = dismiss,
                    )
                    Panel.Exclusions -> ExclusionPicker(
                        apps = excludable, initial = settings.excluded, loadFailed = loadFailed,
                        onDismiss = dismiss,
                        onChange = { save(settings.copy(excluded = it)) },
                    )
                    null -> Unit
                }
            }
        }
    }
}

@Composable
internal fun AppIcon(app: AppEntry, modifier: Modifier = Modifier, size: Dp = 34.dp) {
    val icon = modifier.shortcutIcon(size)
    if (app.icon != null) {
        Image(app.icon, app.label, icon)
    } else {
        Image(CouiIcons.Filled.Grid, app.label, icon,
            colorFilter = ColorFilter.tint(CouiTheme.colorScheme.onSurfaceVariant))
    }
}

internal fun Modifier.shortcutIcon(edge: Dp): Modifier = size(edge).clip(CouiShape(edge * .26f))

@Composable
internal fun rememberCornerRadii(): CornerRadii {
    val context = LocalContext.current
    return remember(context, LocalConfiguration.current) { CornerRadii.read(context) }
}

@Composable
private fun TriggerPreview(side: Int, dismiss: () -> Unit) {
    val radii = rememberCornerRadii()
    val accent = CouiTheme.colorScheme.accentOnSurface
    Box(
        Modifier.fillMaxSize().background(CouiTheme.colorScheme.surface)
            .clickable(onClickLabel = "关闭预览", onClick = dismiss),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            for (corner in 1..2) {
                if (side != 0 && side != corner) continue
                val radius = radii.forSide(corner == EdgeSettings.LEFT).dp.toPx()
                withTransform({
                    translate(if (corner == 1) 0f else size.width, size.height)
                    if (corner == 2) scale(-1f, 1f, Offset.Zero)
                }) {
                    drawCircle(accent, radius, Offset.Zero)
                    val start = Offset(radius * .86f, -radius * .86f)
                    val end = Offset(radius * 1.44f, -radius * 1.44f)
                    for (point in listOf(start, end + Offset(-14.dp.toPx(), 0f), end + Offset(0f, 14.dp.toPx()))) {
                        drawLine(accent, point, end, 3.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
        }
        Column(Modifier.safeDrawingPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text = "从着色区域向内斜滑", kind = CouiTextKind.ItemTitle, color = CouiTheme.colorScheme.onSurface)
            Text(text = "滑动 ${EdgeSettings.DISTANCE_DP} dp 后展开 · 轻触关闭", kind = CouiTextKind.ItemSummary,
                color = CouiTheme.colorScheme.onSurfaceVariant)
        }
    }
}
