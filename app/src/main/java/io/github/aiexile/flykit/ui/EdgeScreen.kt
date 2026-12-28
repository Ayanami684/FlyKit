package io.github.aiexile.flykit.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.menu.ProvideCouiMenuBackdrop
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import io.github.aiexile.flykit.EdgeSettings

internal data class AppEntry(val packageName: String, val label: String, val icon: ImageBitmap?)

private enum class Panel { Shortcuts, Enable, Exclusions, Help, Preview }

@Composable
internal fun EdgeScreen(
    settings: EdgeSettings,
    apps: List<AppEntry>?,
    loadFailed: Boolean,
    retry: () -> Unit,
    save: (EdgeSettings) -> Unit,
) {
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    val dismiss = { panel = null }
    val self = LocalContext.current.packageName
    val launchable = remember(apps, self) { apps?.filterNot { it.packageName == self } }
    val selected = remember(launchable, settings.apps) {
        val byPackage = launchable.orEmpty().associateBy { it.packageName }
        settings.apps.mapNotNull(byPackage::get)
    }
    val sides = listOf("左右下角", "左下角", "右下角")
    CouiTheme {
        ProvideCouiMenuBackdrop { backdrop ->
            Box(backdrop.fillMaxSize().background(CouiPageDefaults.themeColors().background)) {
                IrisPages(
                    showHelp = { panel = Panel.Help },
                    features = {
                        Group {
                            FeatureSwitch(
                                title = "启用侧滑小窗",
                                summary = "从下角斜滑打开小窗",
                                icon = CouiIcons.Filled.Fan,
                                checked = settings.enabled,
                                first = true, last = true,
                                onChange = { enabled ->
                                    if (enabled && selected.isEmpty()) panel = Panel.Enable
                                    else save(settings.copy(enabled = enabled))
                                },
                            )
                        }
                        Group(title = "应用") {
                            if (loadFailed) {
                                FeatureLink("无法读取应用", "轻触重试", CouiIcons.Filled.Info, first = true, last = true, onClick = retry)
                            } else {
                                FeatureLink(
                                    title = "快捷应用",
                                    summary = when {
                                        apps == null -> "正在读取应用…"
                                        selected.isEmpty() -> "按选择顺序排列，最多 ${EdgeSettings.MAX_APPS} 个"
                                        else -> "已选 ${selected.size} / ${EdgeSettings.MAX_APPS}，从侧边排到底部"
                                    },
                                    icon = CouiIcons.Filled.Grid,
                                    first = true,
                                ) { panel = Panel.Shortcuts }
                                if (selected.isNotEmpty()) {
                                    Row(
                                        Modifier.fillMaxWidth().clickable { panel = Panel.Shortcuts }
                                            .padding(start = 56.dp, end = 16.dp, bottom = 14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        selected.forEach { app ->
                                            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                                AppIcon(app)
                                            }
                                        }
                                        if (selected.size < EdgeSettings.MAX_APPS) {
                                            Box(Modifier.weight((EdgeSettings.MAX_APPS - selected.size).toFloat()))
                                        }
                                    }
                                }
                                Divider()
                                FeatureLink(
                                    title = "停用名单",
                                    summary = if (settings.excluded.isEmpty()) "在指定应用中暂停手势" else "已停用 ${settings.excluded.size} 个应用",
                                    icon = CouiIcons.Filled.ListFilter,
                                    last = true,
                                ) { panel = Panel.Exclusions }
                            }
                        }
                    },
                    settings = {
                        Group(title = "手势") {
                            ChoiceRow(
                                title = "触发角",
                                summary = sides[settings.side],
                                current = settings.side.toString(),
                                options = sides.mapIndexed { i, name -> i.toString() to name },
                                icon = CouiIcons.Filled.PanelEnterRight,
                                first = true,
                                onSelect = { save(settings.copy(side = it.toInt())) },
                            )
                            Divider()
                            FeatureSwitch(
                                title = "横屏停用",
                                summary = "",
                                icon = CouiIcons.Filled.Foldable,
                                checked = settings.portraitOnly,
                                onChange = { save(settings.copy(portraitOnly = it)) },
                            )
                            Divider()
                            FeatureLink(
                                title = "查看触发范围", summary = "",
                                icon = CouiIcons.Filled.Scan, last = true,
                            ) { panel = Panel.Preview }
                        }
                        Group(title = "使用说明") {
                            SettingRow("选择应用", "滑到图标后松手，或松手后点选。点击空白处取消。", first = true)
                            Divider()
                            SettingRow("自动停用", "游戏模式或游戏应用运行时暂停手势。", last = true)
                        }
                    },
                )

                when (panel) {
                    Panel.Help -> CouiAlertDialog(
                        visible = true, title = "使用说明",
                        message = "在 LSPosed 中启用模块，勾选「系统界面」并重启系统界面。\n\n选择快捷应用并启用侧滑小窗。从下角向内斜滑，滑到图标后松手，或松手后点选。点击「更多」可以返回设置。\n\n仅适用于适配的 ColorOS 17 设备，小窗支持情况由系统决定。",
                        confirmText = "知道了", onConfirm = dismiss, onDismiss = dismiss,
                    )
                    Panel.Preview -> TriggerPreview(settings.side, dismiss)
                    Panel.Enable, Panel.Shortcuts, Panel.Exclusions -> {
                        val exclusions = panel == Panel.Exclusions
                        val enable = panel == Panel.Enable || settings.enabled
                        val choices = if (exclusions) apps else launchable
                        EdgeAppPicker(
                            apps = choices,
                            initial = if (exclusions) settings.excluded else settings.apps,
                            max = if (exclusions) null else EdgeSettings.MAX_APPS,
                            requireSelection = !exclusions && enable,
                            enableOnSave = panel == Panel.Enable,
                            loadFailed = loadFailed,
                            onDismiss = dismiss,
                            onSave = { ordered ->
                                save(if (exclusions) settings.copy(excluded = ordered)
                                     else settings.copy(apps = ordered, enabled = enable))
                                dismiss()
                            },
                        )
                    }
                    null -> Unit
                }
            }
        }
    }
}

@Composable
internal fun AppIcon(app: AppEntry) {
    if (app.icon != null) {
        Image(app.icon, app.label, Modifier.size(34.dp))
    } else {
        Image(CouiIcons.Filled.Grid, app.label, Modifier.size(34.dp),
            colorFilter = ColorFilter.tint(CouiTheme.colorScheme.onSurfaceVariant))
    }
}

@Composable
private fun TriggerPreview(side: Int, dismiss: () -> Unit) {
    BackHandler(onBack = dismiss)
    val accent = CouiTheme.colorScheme.accentOnSurface
    Box(
        Modifier.fillMaxSize().background(CouiTheme.colorScheme.surface)
            .clickable(onClickLabel = "关闭预览", onClick = dismiss),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = EdgeSettings.CORNER_DP.dp.toPx()
            for (corner in 1..2) {
                if (side != 0 && side != corner) continue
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
