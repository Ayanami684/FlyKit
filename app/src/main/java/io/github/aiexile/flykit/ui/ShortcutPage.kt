package io.github.aiexile.flykit.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Scaffold
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import io.github.aiexile.flykit.EdgeSettings

@Composable
internal fun ShortcutPage(
    apps: List<AppEntry>?,
    settings: EdgeSettings,
    requestedEnable: Boolean,
    loadFailed: Boolean,
    retry: () -> Unit,
    onDismiss: () -> Unit,
    save: (EdgeSettings) -> Unit,
) {
    val context = LocalContext.current
    // Temporarily removing the last icon must not lose the user's intent while editing.
    val enableWhenSelected = rememberSaveable { requestedEnable || settings.enabled }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var showTools by rememberSaveable { mutableStateOf(true) }
    val byPackage = remember(apps) { apps.orEmpty().associateBy { it.packageName } }
    val selected = remember(settings.apps, byPackage) { settings.apps.mapNotNull(byPackage::get) }
    var preview by remember(selected) { mutableStateOf(emptyList<AppEntry>()) }
    var dragged by remember(selected) { mutableStateOf<String?>(null) }
    val shown = preview.ifEmpty { selected }

    fun search(expanded: Boolean) {
        searching = expanded
        if (!expanded) query = ""
    }
    fun back() {
        if (searching) search(false) else onDismiss()
    }
    fun update(packages: List<String>) {
        save(settings.withShortcuts(packages, enableWhenSelected))
    }
    BackHandler(enabled = searching) { search(false) }
    val background = CouiPageDefaults.themeColors().background
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = background,
        topBar = {
            TopAppBar(
                title = { BarTitle("轮盘快捷项") },
                navigationIcon = { BarActionButton(CouiIcons.Outlined.Back, "返回", ::back) },
            )
        },
    ) { insets ->
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            val wide = maxWidth >= 580.dp && maxHeight < 480.dp
            val showEditor = !searching || maxHeight >= 370.dp
            val previewHeight = if (wide) minOf(210.dp, maxHeight * .52f) else minOf(196.dp, maxHeight * .3f)
            val editor: @Composable (Modifier) -> Unit = { modifier ->
                ShortcutEditor(
                    modifier, previewHeight, selected, shown, settings.side, dragged, enableWhenSelected,
                    onPreview = { order, pkg -> preview = order; dragged = pkg },
                    onChange = { order -> update(order.map { it.packageName }) },
                )
            }
            val picker: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier) {
                    AppSearchField(query, searching, "搜索工具、应用名或包名", { query = it }, ::search, background)
                    val filtered = remember(apps, query, showTools) {
                        if (query.isBlank()) apps.orEmpty().filter { it.isTool == showTools }
                        else apps.orEmpty().matching(query)
                    }
                    val listState = rememberLazyListState()
                    LaunchedEffect(query, showTools) { listState.scrollToItem(0) }
                    val colors = CouiTheme.colorScheme
                    if (query.isBlank()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 10.dp)
                            .clip(CouiShape(22.dp)).background(colors.surface).padding(3.dp)) {
                            for (tools in listOf(true, false)) {
                                val active = tools == showTools
                                androidx.compose.foundation.layout.Box(
                                    Modifier.weight(1f).clip(CouiShape(20.dp))
                                        .background(if (active) colors.accentOnSurface.copy(alpha = .12f) else colors.surface)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) { showTools = tools }.padding(vertical = 9.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(text = if (tools) "工具" else "应用", kind = CouiTextKind.ItemTitle,
                                        color = if (active) colors.accentOnSurface else colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    when {
                        loadFailed -> FeatureLink("无法读取应用", "轻触重试", onClick = retry)
                        apps == null -> SettingRow("正在读取应用…", "")
                        filtered.isEmpty() -> SettingRow("没有匹配的工具或应用", "")
                        else -> LazyColumn(
                            modifier = Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 10.dp)
                                .fillMaxWidth().clip(CouiShape(22.dp)).background(colors.surface),
                            state = listState,
                            overscrollEffect = rememberCouiOverscrollEffect(),
                        ) {
                            itemsIndexed(filtered, key = { _, app -> app.packageName }) { index, app ->
                                val position = shown.indexOfFirst { it.packageName == app.packageName }
                                val row = Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    if (dragged == null) {
                                        val limit = EdgeSettings.MAX_APPS
                                        val next = togglePackage(selected.map { it.packageName }, app.packageName, limit)
                                        if (next != null) update(next)
                                        else Toast.makeText(context, "最多选择 $limit 项，请先移除一项", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                AppPickerRow(app, modifier = row, icon = { AppIcon(app) }) {
                                    if (position >= 0) {
                                        Text(text = "${position + 1}", kind = CouiTextKind.ItemTitle, color = colors.accentOnSurface)
                                    } else {
                                        Image(CouiIcons.Outlined.Add, "添加", Modifier.size(20.dp),
                                            colorFilter = ColorFilter.tint(colors.accentOnSurface))
                                    }
                                }
                                if (index < filtered.lastIndex) Divider()
                            }
                        }
                    }
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    editor(Modifier.weight(1f))
                    picker(Modifier.weight(1f))
                }
            } else {
                Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                    if (showEditor) editor(Modifier.fillMaxWidth())
                    picker(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ShortcutEditor(
    modifier: Modifier,
    previewHeight: Dp,
    selected: List<AppEntry>,
    shown: List<AppEntry>,
    side: Int,
    dragged: String?,
    enableWhenSelected: Boolean,
    onPreview: (List<AppEntry>, String?) -> Unit,
    onChange: (List<AppEntry>) -> Unit,
) {
    val colors = CouiTheme.colorScheme
    Column(modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ShortcutPreview(shown, side, dragged, Modifier.fillMaxWidth().height(previewHeight))
        if (selected.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ShortcutOrder(selected, onPreview, onChange)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                .padding(top = if (selected.isEmpty()) 18.dp else 6.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tip = when {
                selected.isEmpty() && enableWhenSelected -> "选择工具或应用后自动启用"
                selected.isEmpty() -> "在下方选择工具或应用，预览图标位置"
                selected.size == 1 -> "轻点图标移除，继续选择可排序"
                else -> "长按拖动排序，轻点移除"
            }
            Text(text = tip, modifier = Modifier.weight(1f), kind = CouiTextKind.ItemSummary,
                color = colors.onSurfaceVariant)
            Text(text = "${selected.size} / ${EdgeSettings.MAX_APPS}", kind = CouiTextKind.ItemSummary,
                color = colors.accentOnSurface)
        }
    }
}
