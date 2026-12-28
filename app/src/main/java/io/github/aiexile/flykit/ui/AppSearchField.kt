package io.github.aiexile.flykit.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Item
import com.itos.coui.search.CouiSearchBarDefaults
import com.itos.coui.search.SearchBar
import com.itos.coui.search.rememberCouiSearchBarState
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.text.rememberCouiTextStyle
import com.itos.coui.theme.CouiTheme

// Alpha24 builds its own renderer. Probe once before composing a floating search bar.
private val supportsFloatingSearch by lazy {
    runCatching { CouiFloatingRenderer.pair() }.isSuccess
}

@Composable
internal fun AppSearchField(
    query: String,
    expanded: Boolean,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
) {
    if (!supportsFloatingSearch) {
        SolidAppSearchField(query, expanded, placeholder, onQueryChange, onExpandedChange)
        return
    }

    val backdrop = rememberCouiBackdrop(diagnosticName = "app-dialog-search")
    val state = rememberCouiSearchBarState(expanded)
    val surface = CouiTheme.colorScheme.surface
    Box(Modifier.fillMaxWidth()) {
        // Record only the background in the dialog window. The SearchBar is a sibling consumer.
        Box(Modifier.matchParentSize().couiBackdrop(backdrop).background(surface))
        SearchBar(
            state = state,
            query = query,
            onQueryChange = onQueryChange,
            onExpandedChange = onExpandedChange,
            placeholder = placeholder,
            cancelText = "取消搜索",
            clearDescription = "清除搜索内容",
            backdrop = backdrop,
        )
    }
}

@Composable
private fun SolidAppSearchField(
    query: String,
    expanded: Boolean,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
) {
    val colors = CouiSearchBarDefaults.colors(CouiTheme.isDark)
    val shape = CouiSearchBarDefaults.shape
    if (!expanded) {
        Box(Modifier.padding(horizontal = CouiSearchBarDefaults.horizontalMargin)) {
            Item(
                modifier = Modifier.clip(shape).background(colors.fallbackBackground),
                icon = { Image(CouiIcons.Outlined.Search, null, colorFilter = ColorFilter.tint(colors.secondary)) },
                onClick = { onExpandedChange(true) },
                title = { Text(text = placeholder, kind = CouiTextKind.Search, color = colors.secondary) },
            )
        }
        return
    }

    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val clearSource = remember { MutableInteractionSource() }
    LaunchedEffect(Unit) {
        if (requester.requestFocus()) keyboard?.show()
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = CouiSearchBarDefaults.horizontalMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f).focusRequester(requester),
            textStyle = rememberCouiTextStyle(CouiTextKind.Search).copy(color = colors.foreground),
            cursorBrush = SolidColor(colors.foreground),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            decorationBox = { input ->
                Row(
                    Modifier.clip(shape).background(colors.fallbackBackground)
                        .defaultMinSize(minHeight = 48.dp).padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text(text = placeholder, kind = CouiTextKind.Search, color = colors.secondary, maxLines = 1)
                        }
                        input()
                    }
                    if (query.isNotEmpty()) {
                        Box(
                            Modifier.size(48.dp).clip(shape)
                                .couiButtonFeedback(CouiTheme.isDark, clearSource)
                                .clickable(clearSource, indication = null, role = Role.Button) { onQueryChange("") },
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(CouiIcons.Outlined.Close, "清除搜索内容", Modifier.size(18.dp),
                                colorFilter = ColorFilter.tint(colors.secondary))
                        }
                    }
                }
            },
        )
        val cancelSource = remember { MutableInteractionSource() }
        Box(
            Modifier.clip(shape).defaultMinSize(minHeight = 48.dp)
                .couiButtonFeedback(CouiTheme.isDark, cancelSource)
                .clickable(cancelSource, indication = null, role = Role.Button) {
                    keyboard?.hide()
                    onExpandedChange(false)
                }
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "取消搜索", kind = CouiTextKind.Search, color = colors.foreground)
        }
    }
}
