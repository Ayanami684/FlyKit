package io.github.aiexile.flykit.ui

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay

private const val PageScaleMillis = 220
private const val PageFadeMillis = 150
private const val PageTransitionScale = 0.9f
private val PageTransitionEasing = Easing { fraction -> 1f - (1f - fraction) * (1f - fraction) }

@Composable
internal fun <Route : Any> ModuleNavigationHost(
    routes: List<Route>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Route) -> Unit,
) {
    val currentContent by rememberUpdatedState(content)
    val entries = rememberDecoratedNavEntries(
        backStack = routes,
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator<Route>()),
    ) { route ->
        NavEntry(route) { currentContent(route) }
    }
    val scale = tween<Float>(PageScaleMillis, easing = PageTransitionEasing)
    val fade = tween<Float>(PageFadeMillis, easing = PageTransitionEasing)
    NavDisplay(
        modifier = modifier,
        entries = entries,
        onBack = onBack,
        transitionSpec = {
            (scaleIn(scale, initialScale = PageTransitionScale) + fadeIn(fade)) togetherWith fadeOut(fade)
        },
        popTransitionSpec = {
            fadeIn(fade) togetherWith (scaleOut(scale, targetScale = PageTransitionScale) + fadeOut(fade))
        },
        predictivePopTransitionSpec = {
            fadeIn(fade) togetherWith (scaleOut(scale, targetScale = PageTransitionScale) + fadeOut(fade))
        },
    )
}

internal fun <Route : Any> routePath(leaf: Route, parent: (Route) -> Route?): List<Route> =
    generateSequence(leaf, parent).toList().asReversed()
