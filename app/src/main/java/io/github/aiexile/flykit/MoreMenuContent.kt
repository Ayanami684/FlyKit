package io.github.aiexile.flykit

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.menu.CouiMenuDefaults
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.text.rememberCouiTextStyle
import com.itos.coui.theme.CouiTheme
import io.github.aiexile.flykit.ui.AppSearchField
import io.github.aiexile.flykit.ui.shortcutIcon
import java.util.Locale

private val TileSize = 46.dp

@Composable
internal fun MoreMenuContent(zoom: Zoom, snapshot: Zoom.Config, finish: (String?) -> Unit) {
    val catalog = remember { MenuCatalog(zoom.menuCache, snapshot) }
    val focus = LocalFocusManager.current
    val enter = remember { Animatable(0f) }
    LaunchedEffect(catalog) { catalog.load() }
    LaunchedEffect(enter) { enter.animateTo(1f, tween(125)) }

    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<List<Zoom.Item>?>(null) }
    fun search(active: Boolean) {
        searching = active
        if (!active) {
            query = ""
            focus.clearFocus()
        }
    }
    fun cancel() {
        if (draft != null) draft = null else finish(null)
    }
    fun edit() {
        val selection = draft
        if (selection == null) {
            draft = catalog.original
        } else if (selection.isNotEmpty()) {
            val ids = selection.map { it.id }
            if (ids.joinToString(",") != snapshot.stored) zoom.saveShortcuts(snapshot, ids.toTypedArray())
            finish(null)
        }
    }
    fun choose(item: Zoom.Item) {
        val selection = draft
        if (selection == null) {
            finish(item.id)
        } else if (selection.any { it.id == item.id }) {
            draft = selection.filterNot { it.id == item.id }
        } else if (selection.size < Swipe.MAX) {
            draft = selection + item
        } else {
            Toast.makeText(zoom.context, "最多选择 ${Swipe.MAX} 项，请先移除一项", Toast.LENGTH_SHORT).show()
        }
    }
    BackHandler { if (searching || query.isNotEmpty()) search(false) else cancel() }

    val style = CouiMenuDefaults.style()
    val background = style.colors.surface.copy(alpha = 1f)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Keep outside taps separate from the panel so gaps in the grid never close it.
        Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { finish(null) } })
        BoxWithConstraints(
            Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 6.dp)
                .sizeIn(maxWidth = 424.dp, maxHeight = 578.dp).fillMaxSize()
                .graphicsLayer {
                    alpha = enter.value
                    scaleX = .94f + .06f * enter.value
                    scaleY = scaleX
                }
                .clip(style.shape).background(background)
                .border(.5.dp, style.colors.outlineVariant, style.shape)
                .pointerInput(focus) { detectTapGestures { focus.clearFocus() } },
        ) {
            val compact = maxHeight < 275.dp && searching
            Column(Modifier.fillMaxSize().padding(vertical = if (compact) 4.dp else 10.dp)) {
                if (!compact) {
                    MenuHeader(draft?.size, ::cancel, ::edit) { finish(Zoom.OPEN_SETTINGS) }
                    draft?.let { SelectedShortcuts(it, catalog, ::choose) }
                }
                AppSearchField(query, searching, "搜索工具或应用", { query = it }, ::search, background)
                MenuGrid(catalog, query, draft, Modifier.weight(1f), ::choose)
            }
        }
    }
}

@Composable
private fun MenuHeader(count: Int?, cancel: () -> Unit, edit: () -> Unit, openSettings: () -> Unit) {
    val colors = CouiTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        MenuAction(if (count == null) "关闭" else "取消", colors.onSurface, onClick = cancel)
        if (count == null) {
            Row(
                Modifier.height(44.dp).clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "打开 FlyKit", onClick = openSettings)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(text = "FlyKit", kind = CouiTextKind.ItemTitle, color = colors.onSurface, maxLines = 1)
                Image(CouiIcons.Outlined.Next, null, Modifier.size(16.dp),
                    colorFilter = ColorFilter.tint(colors.onSurfaceVariant))
            }
        } else {
            Text(
                text = "轮盘 $count/${Swipe.MAX}",
                modifier = Modifier.semantics { heading() }, kind = CouiTextKind.ItemTitle,
                color = colors.onSurface, maxLines = 1,
            )
        }
        MenuAction(if (count == null) "编辑" else "完成", colors.accentOnSurface, count != 0, edit)
    }
}

@Composable
private fun MenuAction(label: String, tint: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(64.dp, 40.dp).clip(CircleShape)
            .background(CouiTheme.colorScheme.onSurface.copy(alpha = .06f))
            .clickable(remember { MutableInteractionSource() }, indication = null,
                enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, kind = CouiTextKind.ItemValue, maxLines = 1,
            color = if (enabled) tint else tint.copy(alpha = .38f))
    }
}

@Composable
private fun SelectedShortcuts(selection: List<Zoom.Item>, catalog: MenuCatalog, remove: (Zoom.Item) -> Unit) {
    val colors = CouiTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 6.dp)) {
        repeat(Swipe.MAX) { index ->
            val entry = selection.getOrNull(index)
            val action = if (entry == null) Modifier else Modifier
                .semantics { contentDescription = "移除${entry.title}" }
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                    remove(entry)
                }
            Box(Modifier.weight(1f).height(48.dp).then(action), contentAlignment = Alignment.Center) {
                if (entry == null) {
                    Box(Modifier.shortcutIcon(34.dp).background(colors.onSurface.copy(alpha = .06f)),
                        contentAlignment = Alignment.Center) {
                        Image(CouiIcons.Outlined.Add, null, Modifier.size(16.dp),
                            colorFilter = ColorFilter.tint(colors.onSurfaceVariant))
                    }
                } else {
                    key(entry.id) { MenuIcon(entry, catalog, 34.dp) }
                    Badge("−", Color(0xffd83440), Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
}

@Composable
private fun MenuGrid(
    catalog: MenuCatalog,
    query: String,
    selection: List<Zoom.Item>?,
    modifier: Modifier,
    choose: (Zoom.Item) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val term = query.trim().lowercase(Locale.ROOT)
    val tools = remember(catalog.tools, term) { catalog.tools.filter { it.matches(term) } }
    val apps = remember(catalog.apps, term) { catalog.apps.orEmpty().filter { it.matches(term) } }
    val foldable = term.isEmpty() && tools.size > 8
    val state = rememberLazyGridState()
    LaunchedEffect(term, expanded) { state.scrollToItem(0) }
    LazyVerticalGrid(
        columns = GridCells.Fixed(4), state = state, modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        overscrollEffect = rememberCouiOverscrollEffect(),
    ) {
        fun section(title: String, list: List<Zoom.Item>) {
            if (list.isEmpty()) return
            menuHeading(title)
            items(list, key = { it.id }) { item ->
                val position = selection?.indexOfFirst { it.id == item.id }
                val action = when {
                    position == null -> item.title
                    position < 0 -> "添加${item.title}"
                    else -> "移除${item.title}"
                }
                MenuTile(item.title, action, { choose(item) }) {
                    MenuIcon(item, catalog, TileSize)
                    if (position != null && position >= 0) {
                        Badge("${position + 1}", CouiTheme.colorScheme.accent, Modifier.align(Alignment.TopEnd))
                    }
                }
            }
        }
        section("工具", if (foldable && !expanded) tools.take(7) else tools)
        if (foldable) {
            item(key = "menu:expand") {
                val label = if (expanded) "收起" else "展开"
                MenuTile(label, label, { expanded = !expanded }) {
                    val colors = CouiTheme.colorScheme
                    Box(Modifier.shortcutIcon(TileSize).background(colors.onSurface.copy(alpha = .07f)),
                        contentAlignment = Alignment.Center) {
                        Image(CouiIcons.Outlined.Next, null,
                            Modifier.size(26.dp).rotate(if (expanded) -90f else 90f),
                            colorFilter = ColorFilter.tint(colors.onSurface))
                    }
                }
            }
        }
        section("应用", apps)
        when {
            catalog.failed -> menuHeading("无法读取应用")
            catalog.apps == null -> menuHeading("正在读取应用…")
            tools.isEmpty() && apps.isEmpty() -> menuHeading("没有匹配的工具或应用")
        }
    }
}

private fun LazyGridScope.menuHeading(label: String) {
    item(span = { GridItemSpan(maxLineSpan) }) {
        Text(text = label, kind = CouiTextKind.GroupTitle, color = CouiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).semantics { heading() })
    }
}

@Composable
private fun MenuTile(
    label: String,
    action: String,
    onClick: () -> Unit,
    icon: @Composable BoxScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .94f else 1f, tween(if (pressed) 65 else 110))
    Column(
        Modifier.fillMaxWidth().clickable(source, indication = null, role = Role.Button,
            onClickLabel = action, onClick = onClick).padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(56.dp, TileSize).graphicsLayer { scaleX = scale; scaleY = scale },
            contentAlignment = Alignment.Center, content = icon)
        BasicText(label, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = rememberCouiTextStyle(CouiTextKind.ItemSummary).copy(
                color = CouiTheme.colorScheme.onSurface, fontSize = 12.sp, lineHeight = 16.sp,
            ))
    }
}

@Composable
private fun MenuIcon(item: Zoom.Item, catalog: MenuCatalog, size: Dp) {
    val cached = remember(catalog, item) { catalog.cached(item) }
    val image = cached ?: produceState<ImageBitmap?>(null, catalog, item) {
        value = catalog.icon(item)
    }.value
    if (image != null) {
        Image(image, null, Modifier.shortcutIcon(size))
    } else {
        val colors = CouiTheme.colorScheme
        Box(Modifier.shortcutIcon(size).background(colors.onSurface.copy(alpha = .06f)),
            contentAlignment = Alignment.Center) {
            Text(text = item.title.take(1), kind = CouiTextKind.ItemSummary, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun Badge(label: String, background: Color, modifier: Modifier) {
    Box(modifier.size(18.dp).background(background, CircleShape), contentAlignment = Alignment.Center) {
        BasicText(label, style = rememberCouiTextStyle(CouiTextKind.ItemSummary).copy(
            color = Color.White, fontSize = 11.sp, lineHeight = 13.sp,
        ), maxLines = 1)
    }
}
