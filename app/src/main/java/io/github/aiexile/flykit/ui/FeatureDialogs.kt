package io.github.aiexile.flykit.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.checkbox.Checkbox
import com.itos.coui.icons.CouiIcons
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.dialog.Dialog
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Item
import com.itos.coui.menu.rememberCouiWindowBackdrop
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
internal fun EdgeAppPicker(
    apps: List<AppEntry>?,
    initial: List<String>,
    max: Int?,
    requireSelection: Boolean,
    enableOnSave: Boolean,
    loadFailed: Boolean,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    // Keep selection order and unsaved edits across rotation, including during an app refresh.
    var draft by rememberSaveable { mutableStateOf(initial) }
    val selected = remember(draft, apps) {
        val available = apps.orEmpty().mapTo(hashSetOf()) { it.packageName }
        draft.filter { it in available }
    }
    val ordered = remember(apps, initial) {
        val order = initial.withIndex().associate { it.value to it.index }
        apps?.sortedBy { order[it.packageName] ?: Int.MAX_VALUE }
    }
    AppPickerDialog(
        title = if (max == null) "停用名单（${selected.size}）" else "快捷应用（${selected.size} / $max）",
        apps = if (loadFailed) emptyList() else ordered,
        emptyText = if (loadFailed) "无法读取应用，请返回重试。" else "未找到桌面应用。",
        onDismiss = onDismiss,
        confirmAction = CouiDialogAction(
            text = if (enableOnSave) "保存并启用" else "保存",
            enabled = !loadFailed && !apps.isNullOrEmpty() && (!requireSelection || selected.isNotEmpty()),
            onClick = { onSave(selected) },
            style = CouiDialogActionStyle.Primary,
        ),
        dismissAction = CouiDialogAction(text = "取消", onClick = onDismiss),
    ) { app ->
        val index = selected.indexOf(app.packageName)
        val tint = CouiTheme.colorScheme.accentOnSurface
        AppPickerRow(
            app = app,
            icon = { AppIcon(app) },
            onClick = {
                val next = togglePackage(selected, app.packageName, max)
                if (next != null) draft = next
                else Toast.makeText(context, "最多选择 $max 个应用，请先移除一个", Toast.LENGTH_SHORT).show()
            },
        ) {
            when {
                max == null -> Checkbox(checked = index >= 0)
                index >= 0 -> Text(text = "${index + 1}", kind = CouiTextKind.ItemTitle, color = tint)
                else -> Image(CouiIcons.Outlined.Add, "添加", Modifier.size(20.dp), colorFilter = ColorFilter.tint(tint))
            }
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
    dismissAction: CouiDialogAction? = null,
    row: @Composable (AppEntry) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val filtered = remember(apps, query) {
        val all = apps.orEmpty()
        val term = query.trim()
        if (term.isEmpty()) all else all.filter { app ->
            app.label.contains(term, ignoreCase = true) || app.packageName.contains(term, ignoreCase = true)
        }
    }

    val backdrop = rememberCouiWindowBackdrop()
    val material = if (CouiDialogDefaults.isMaterialSupported() && backdrop != null) {
        CouiDialogDefaults.material(CouiTheme.isDark)
    } else null

    fun setSearchExpanded(expanded: Boolean) {
        searchExpanded = expanded
        if (!expanded) query = ""
    }

    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = title,
        confirmAction = confirmAction,
        dismissAction = dismissAction,
        material = material,
        backdrop = backdrop,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !searchExpanded),
    ) {
        BackHandler(enabled = searchExpanded) { setSearchExpanded(false) }
        AppSearchField(
            query = query,
            expanded = searchExpanded,
            placeholder = "搜索应用名或包名",
            onQueryChange = { query = it },
            onExpandedChange = ::setSearchExpanded,
        )
        val status = when {
            apps == null -> "正在读取应用…"
            apps.isEmpty() -> emptyText
            filtered.isEmpty() -> "没有匹配的应用。"
            else -> null
        }
        if (status != null) {
            Text(
                modifier = Modifier.padding(horizontal = CouiSearchBarDefaults.horizontalMargin, vertical = 16.dp),
                text = status,
                kind = CouiTextKind.ItemSummary,
                color = CouiTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            LazyColumn(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    .heightIn(max = if (keyboardOpen) 160.dp else 360.dp),
                overscrollEffect = rememberCouiOverscrollEffect(),
            ) {
                itemsIndexed(filtered, key = { _, app -> app.packageName }) { index, app ->
                    row(app)
                    if (index < filtered.lastIndex) Divider()
                }
            }
        }
    }
}

@Composable
private fun AppPickerRow(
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
            Text(text = app.packageName, kind = CouiTextKind.ItemSummary, color = CouiTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        },
        trailing = trailing,
    )
}
