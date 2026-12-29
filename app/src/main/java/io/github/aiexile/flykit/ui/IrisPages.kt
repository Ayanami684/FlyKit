package io.github.aiexile.flykit.ui

import android.animation.ValueAnimator
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.InsetDrawable
import android.widget.ImageView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.effect.couiNavigationFeedback
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Scaffold
import com.itos.coui.navigation.CouiNavigationItem
import com.itos.coui.navigation.NavigationBar
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import io.github.aiexile.flykit.BuildConfig
import io.github.aiexile.flykit.R
import kotlin.math.abs
import kotlinx.coroutines.launch

private enum class Page(val label: String) { Features("功能"), Settings("设置"), About("关于") }

@Composable
internal fun IrisPages(
    updates: UpdateSession,
    allowPrompt: Boolean,
    features: @Composable (open: (DetailPage) -> Unit) -> Unit,
    settings: @Composable () -> Unit,
    detail: @Composable (DetailPage, onBack: () -> Unit) -> Unit,
    showHelp: () -> Unit,
    restartScope: () -> Unit,
) {
    val pager = rememberPagerState { Page.entries.size }
    var prompt by rememberSaveable { mutableStateOf(true) }
    val available = updates.advertised
    val scope = rememberCoroutineScope()
    val floatingRenderer = remember { runCatching { CouiFloatingRenderer() }.getOrNull() }
    val featuresIcon = ImageVector.vectorResource(R.drawable.ic_nav_home)
    val featuresSelectedIcon = ImageVector.vectorResource(R.drawable.ic_nav_home_filled)
    val settingsIcon = CouiIcons.Outlined.Setting
    val settingsSelectedIcon = CouiIcons.Filled.Setting
    val aboutIcon = CouiIcons.Outlined.Info
    val aboutSelectedIcon = CouiIcons.Filled.Info
    val navItems = remember(featuresIcon, featuresSelectedIcon, settingsIcon, settingsSelectedIcon, aboutIcon, aboutSelectedIcon) {
        listOf(
            CouiNavigationItem(Page.Features.label, featuresIcon, featuresSelectedIcon),
            CouiNavigationItem(Page.Settings.label, settingsIcon, settingsSelectedIcon),
            CouiNavigationItem(Page.About.label, aboutIcon, aboutSelectedIcon),
        )
    }
    ModuleNavigationHost(detail = detail) { covered, open ->
        fun showUpdate() {
            prompt = false
            open(DetailPage.Updates)
        }
        LaunchedEffect(covered) { if (covered) prompt = false }
        if (prompt && !covered && allowPrompt && available != null && !updates.busy && !updates.fromCache) {
            val notes = updates.release?.notes.orEmpty().trim()
            val summary = notes.take(120).let { if (notes.length > it.length) "$it…" else it }
            CouiAlertDialog(
                visible = true, title = "发现新版本 $available",
                message = summary.ifBlank { updates.message ?: "当前版本为 ${BuildConfig.VERSION_NAME}，可前往更新页查看详情。" },
                confirmText = "查看更新", dismissText = "稍后",
                onConfirm = ::showUpdate, onDismiss = { prompt = false },
            )
        }
        // Keep a single floating bar fixed above the sliding pages and their independent scroll states.
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            windowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = CouiPageDefaults.themeColors().background,
            bottomBar = {
                ModuleNavigation(
                    items = navItems,
                    // A tab click can animate across another page without selecting it.
                    selectedIndex = pager.targetPage,
                    renderer = floatingRenderer,
                    onSelect = { index ->
                        scope.launch {
                            pager.animateScrollToPage(index, animationSpec = tween(320, easing = FastOutSlowInEasing))
                        }
                    },
                )
            },
        ) { navigationInsets ->
            HorizontalPager(
                state = pager,
                key = { Page.entries[it].name },
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = !covered,
            ) { index ->
                val page = Page.entries[index]
                Box(Modifier.fillMaxSize().graphicsLayer {
                    val distance = abs(pager.getOffsetDistanceInPages(index)).coerceAtMost(1f)
                    alpha = 1f - .2f * distance
                    scaleX = 1f - .025f * distance
                    scaleY = scaleX
                }) {
                    ModuleRoutePage(
                        title = page.label,
                        actions = {
                            if (page == Page.Features) {
                                BarActionButton(ImageVector.vectorResource(R.drawable.ic_help), "使用说明", showHelp)
                                BarActionButton(ImageVector.vectorResource(R.drawable.ic_scope_restart), "重启作用域", restartScope)
                            }
                        },
                        bottomBar = { Spacer(Modifier.padding(navigationInsets)) },
                    ) {
                        when (page) {
                            Page.Features -> {
                                if (available != null) {
                                    Group {
                                        FeatureLink("FlyKit $available 可更新", "",
                                            icon = CouiIcons.Outlined.CloudLink, first = true, last = true,
                                            destination = DetailPage.Updates, onClick = ::showUpdate)
                                    }
                                    Spacer(Modifier.height(24.dp))
                                }
                                features(open)
                            }
                            Page.Settings -> settings()
                            Page.About -> AboutContent(available, ::showUpdate)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModuleNavigation(
    items: List<CouiNavigationItem>,
    selectedIndex: Int,
    renderer: CouiFloatingRenderer?,
    onSelect: (Int) -> Unit,
) {
    if (renderer != null) {
        Box(Modifier.fillMaxWidth()) {
            NavigationBar(
                modifier = Modifier.align(Alignment.BottomCenter),
                renderer = renderer,
                items = items,
                selectedIndex = selectedIndex,
                onSelection = onSelect,
            )
        }
        return
    }
    val dark = CouiTheme.isDark
    Column(
        Modifier.fillMaxWidth().background(CouiTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom)),
    ) {
        Divider(startIndent = 0.dp, endIndent = 0.dp)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            items.forEachIndexed { index, item ->
                val active = index == selectedIndex
                val source = remember { MutableInteractionSource() }
                val tint = if (active) CouiTheme.colorScheme.accentOnSurface else CouiTheme.colorScheme.onSurfaceVariant
                Column(
                    Modifier.weight(1f).heightIn(min = 56.dp).clip(CouiCapsuleShape)
                        .couiNavigationFeedback(dark, source)
                        .selectable(active, source, null, true, Role.Tab, onClick = { onSelect(index) })
                        .padding(vertical = 6.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(if (active) item.selectedIcon else item.icon, null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(tint))
                    Text(text = item.title, kind = CouiTextKind.GroupTitle, color = tint)
                }
            }
        }
    }
}

@Composable
private fun AboutContent(available: String?, showUpdate: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AboutIcon()
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = stringResource(R.string.app_name), kind = CouiTextKind.ItemTitle)
            Text(text = "版本 ${BuildConfig.VERSION_NAME}", kind = CouiTextKind.ItemSummary, color = CouiTheme.colorScheme.onSurfaceVariant)
        }
    }
    Group(title = "模块") {
        SettingRow(
            stringResource(R.string.app_name),
            stringResource(R.string.description),
            first = true,
        )
        Divider()
        FeatureLink("检测更新", available?.let { "发现新版本 $it" } ?: "查看更新日志和下载 APK",
            last = true, destination = DetailPage.Updates, onClick = showUpdate)
    }
    Group(title = "开源致谢") {
        SettingRow("COUI-Kit", "ColorOS 17 风格 Compose 组件库 · MPL-2.0", first = true)
        Divider()
        SettingRow("Miuix Navigation", "页面展开转场与预测性返回 · Apache-2.0")
        Divider()
        SettingRow("libxposed", "现代 Xposed 框架入口 · Apache-2.0", last = true)
    }
}

@Composable
internal fun AboutIcon(size: Dp = 48.dp) {
    AndroidView(
        modifier = Modifier.size(size),
        factory = { context ->
            val launcher = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
            val mark = context.getDrawable(R.drawable.ic_about_animated) as AnimatedVectorDrawable
            ImageView(context).apply {
                contentDescription = context.getString(R.string.app_name)
                // Draw the animated layer directly so the adaptive icon cannot cache a still frame.
                background = AdaptiveIconDrawable(launcher.background, null)
                setImageDrawable(InsetDrawable(mark, -AdaptiveIconDrawable.getExtraInsetFraction()))
                setOnClickListener {
                    if (ValueAnimator.areAnimatorsEnabled()) {
                        mark.reset()
                        mark.start()
                    }
                }
            }
        },
    )
}
