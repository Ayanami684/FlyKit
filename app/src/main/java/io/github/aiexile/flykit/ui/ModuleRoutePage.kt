package io.github.aiexile.flykit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Scaffold
import com.itos.coui.scroll.couiVerticalScroll
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.LargeTopAppBar

@Composable
internal fun ModuleRoutePage(
    title: String,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val scroll = rememberScrollState()
    val behavior = CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(canScroll = { scroll.maxValue > 0 })
    val header = behavior.state
    val density = LocalDensity.current
    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(behavior.nestedScrollConnection),
        containerColor = CouiPageDefaults.themeColors().background,
        topBar = {
            LargeTopAppBar(
                title = { BarTitle(title) },
                scrollBehavior = behavior,
                navigationIcon = navigationIcon,
                actions = { actions() },
            )
        },
        bottomBar = bottomBar,
    ) { insets ->
        val contentPadding = remember(header, insets, density) { header.contentPadding(insets, density) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 640.dp)
                    .fillMaxSize()
                    .consumeWindowInsets(insets)
                    .couiVerticalScroll(scroll)
                    .padding(contentPadding)
                    .padding(bottom = 16.dp),
            ) { content() }
        }
    }
}
