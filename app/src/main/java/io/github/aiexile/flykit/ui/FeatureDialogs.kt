package io.github.aiexile.flykit.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.checkbox.Checkbox
import com.itos.coui.dialog.Dialog
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Item
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.search.CouiSearchBarDefaults
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

internal fun togglePackage(selected: List<String>, pkg: String, limit: Int?): List<String>? = when {
    pkg in selected -> selected - pkg
    limit == null || selected.size < limit -> selected + pkg
    else -> null
}

@Composable
internal fun ExclusionPicker(
    apps: List<AppEntry>?,
    initial: List<String>,
    loadFailed: Boolean,
    onDismiss: () -> Unit,
    onChange: (List<String>) -> Unit,
) {
    // Keep rows stable while changing the live selection.
    val originalOrder = rememberSaveable { initial }
    val selected = remember(initial, apps) {
        val available = apps.orEmpty().mapTo(hashSetOf()) { it.packageName }
        initial.filter { it in available }
    }
    val ordered = remember(apps, originalOrder) {
        val order = originalOrder.withIndex().associate { it.value to it.index }
        apps?.sortedBy { order[it.packageName] ?: Int.MAX_VALUE }
    }
    AppPickerDialog(
        title = "停用名单（${selected.size}）",
        apps = if (loadFailed) emptyList() else ordered,
        emptyText = if (loadFailed) "无法读取应用，请返回重试。" else "未找到桌面应用。",
        onDismiss = onDismiss,
        confirmAction = CouiDialogAction(
            text = "完成",
            onClick = onDismiss,
            style = CouiDialogActionStyle.Primary,
        ),
    ) { app ->
        AppPickerRow(
            app = app,
            icon = { AppIcon(app) },
            onClick = { onChange(togglePackage(selected, app.packageName, null)!!) },
        ) {
            Checkbox(checked = app.packageName in selected)
        }
    }
}

@Composable
private fun AppPickerDialog(
    title: String,
    apps: List<AppEntry>?,
    emptyText: String,
    onDismiss: () -> Unit,
    confirmAction: CouiDialogAction,
    row: @Composable (AppEntry) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val filtered = remember(apps, query) { apps.orEmpty().matching(query) }

    // The dialog owns IME adjustment. Avoid a second floating surface and keep its
    // window properties and list viewport stable during keyboard animation.
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = title,
        confirmAction = confirmAction,
        material = null,
        backdrop = null,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        SolidAppSearchField(
            query = query,
            expanded = searchExpanded,
            placeholder = "搜索应用名或包名",
            onQueryChange = { query = it },
            onExpandedChange = {
                searchExpanded = it
                if (!it) query = ""
            },
        )
        val status = when {
            apps == null -> "正在读取应用…"
            apps.isEmpty() -> emptyText
            filtered.isEmpty() -> "没有匹配的应用。"
            else -> null
        }
        val listState = rememberLazyListState()
        LaunchedEffect(query) { listState.scrollToItem(0) }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(360.dp),
            state = listState,
            overscrollEffect = rememberCouiOverscrollEffect(),
        ) {
            if (status != null) {
                item {
                    Text(
                        modifier = Modifier.padding(horizontal = CouiSearchBarDefaults.horizontalMargin, vertical = 16.dp),
                        text = status,
                        kind = CouiTextKind.ItemSummary,
                        color = CouiTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                itemsIndexed(filtered, key = { _, app -> app.packageName }) { index, app ->
                    row(app)
                    if (index < filtered.lastIndex) Divider()
                }
            }
        }
    }
}

@Composable
internal fun AppPickerRow(
    app: AppEntry,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    Item(
        modifier = modifier,
        icon = icon,
        enabled = enabled,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = CouiSearchBarDefaults.horizontalMargin, vertical = CouiPageDefaults.contentPadding),
        title = { Text(text = app.label, kind = CouiTextKind.ItemTitle, maxLines = 1) },
        summary = {
            Text(text = if (app.isTool) "系统工具" else app.packageName, kind = CouiTextKind.ItemSummary,
                color = CouiTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        },
        trailing = trailing,
    )
}

internal fun List<AppEntry>.matching(query: String): List<AppEntry> {
    val term = query.trim()
    return if (term.isEmpty()) this else filter {
        it.label.contains(term, ignoreCase = true) || (!it.isTool && it.packageName.contains(term, ignoreCase = true))
    }
}
