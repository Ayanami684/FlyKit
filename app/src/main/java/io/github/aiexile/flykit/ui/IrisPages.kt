package io.github.aiexile.flykit.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.effect.couiNavigationFeedback
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.navigation.CouiNavigationItem
import com.itos.coui.navigation.NavigationBar
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import io.github.aiexile.flykit.R

private enum class Page(val label: String) { Features("功能"), Settings("设置"), About("关于") }
private const val ModuleRoot = "module-root"

@Composable
internal fun IrisPages(
    features: @Composable () -> Unit,
    settings: @Composable () -> Unit,
    showHelp: () -> Unit,
) {
    var page by rememberSaveable { mutableStateOf(Page.Features) }
    val pageState = rememberSaveableStateHolder()
    val floatingRenderer = remember { runCatching { CouiFloatingRenderer() }.getOrNull() }
    val featuresIcon = CouiIcons.Filled.WandSpark
    val settingsIcon = CouiIcons.Outlined.Setting
    val settingsSelectedIcon = CouiIcons.Filled.Setting
    val aboutIcon = CouiIcons.Outlined.Info
    val aboutSelectedIcon = CouiIcons.Filled.Info
    val navItems = remember(featuresIcon, settingsIcon, settingsSelectedIcon, aboutIcon, aboutSelectedIcon) {
        listOf(
            CouiNavigationItem(Page.Features.label, featuresIcon, featuresIcon),
            CouiNavigationItem(Page.Settings.label, settingsIcon, settingsSelectedIcon),
            CouiNavigationItem(Page.About.label, aboutIcon, aboutSelectedIcon),
        )
    }
    ModuleNavigationHost(listOf(ModuleRoot), onBack = {}, Modifier.fillMaxSize()) {
        pageState.SaveableStateProvider(page.name) {
            ModuleRoutePage(
                title = page.label,
                actions = {
                    if (page == Page.Features) BarActionButton(CouiIcons.Outlined.Info, "使用说明", showHelp)
                },
                bottomBar = {
                    ModuleNavigation(
                        items = navItems,
                        selectedIndex = page.ordinal,
                        renderer = floatingRenderer,
                        onSelect = { page = Page.entries[it] },
                    )
                },
            ) {
                when (page) {
                    Page.Features -> features()
                    Page.Settings -> settings()
                    Page.About -> AboutContent()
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
private fun AboutContent() {
    val context = LocalContext.current
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    Row(
        Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Image(painterResource(R.drawable.ic_app), null, Modifier.size(48.dp).clip(CouiShape(12.dp)))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = stringResource(R.string.app_name), kind = CouiTextKind.ItemTitle)
            Text(text = "版本 $version", kind = CouiTextKind.ItemSummary, color = CouiTheme.colorScheme.onSurfaceVariant)
        }
    }
    Group(title = "模块") {
        SettingRow(
            stringResource(R.string.app_name),
            stringResource(R.string.description),
            first = true,
            last = true,
        )
    }
    Group(title = "开源致谢") {
        SettingRow("COUI-Kit", "ColorOS 17 风格 Compose 组件库 · MPL-2.0", first = true)
        Divider()
        SettingRow("libxposed", "现代 Xposed 框架入口 · Apache-2.0", last = true)
    }
}
