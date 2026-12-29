package io.github.aiexile.flykit.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.CouiPageDefaults
import top.yukonga.miuix.kmp.nav.core.LocalNavTransitionScope
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.gesture.NavBackEvent
import top.yukonga.miuix.kmp.nav.gesture.PredictiveBackHandler
import top.yukonga.miuix.kmp.nav.transition.NavSwipeEdge
import top.yukonga.miuix.kmp.nav.transition.NavTransitionScope
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import top.yukonga.miuix.kmp.nav.transition.navTransitionSource
import java.io.Serializable

private data object ModuleHome : NavKey, Serializable

// Both shortcut entry points show the same editor, but must return to their own row.
internal enum class DetailPage : NavKey { Shortcuts, Enable, Preview, Updates }

@Composable
internal fun Modifier.detailSource(page: DetailPage, first: Boolean, last: Boolean): Modifier {
    val colors = CouiPageDefaults.themeColors()
    val radius = CouiPageDefaults.shape.radius
    val top = if (first) radius else 0.dp
    val bottom = if (last) radius else 0.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    return navTransitionSource(page, cornerRadius = maxOf(top, bottom), containerColor = colors.background, shape = shape)
        .background(colors.card, shape)
}

@Composable
internal fun ModuleNavigationHost(
    detail: @Composable (page: DetailPage, onBack: () -> Unit) -> Unit,
    home: @Composable (covered: Boolean, open: (DetailPage) -> Unit) -> Unit,
) {
    val stack = rememberSaveable { navBackStackOf(ModuleHome) }
    val preview = remember { BackPreview() }
    val radius = rememberNavSystemCornerRadius()
    val background = CouiPageDefaults.themeColors().background
    NavDisplay(
        backStack = stack,
        transition = NavTransitions.Expansion,
        effects = NavDisplayEffects(cornerClipRadius = radius),
        modifier = Modifier.fillMaxSize()
            .background(lerp(background, Color.Black, .3f))
            .graphicsLayer { preview.transform(this, radius) },
    ) {
        entry<ModuleHome> {
            home(stack.last() != ModuleHome) { page ->
                if (stack.last() == ModuleHome) {
                    preview.reset()
                    stack.add(page)
                }
            }
        }
        entry<DetailPage> { page ->
            val back: () -> Unit = {
                if (stack.last() == page) stack.removeAt(stack.lastIndex)
            }
            preview.Handler(enabled = stack.last() == page, onBack = back)
            detail(page, back)
        }
    }
}

private class BackPreview {
    private class Drag(val scope: NavTransitionScope, val event: NavBackEvent, val startY: Float)
    private var drag by mutableStateOf<Drag?>(null)
    private val easing = CubicBezierEasing(.1f, .1f, 0f, 1f)

    fun reset() { drag = null }

    @Composable
    fun Handler(enabled: Boolean, onBack: () -> Unit) {
        val scope = LocalNavTransitionScope.current
        DisposableEffect(scope) {
            onDispose { if (drag?.scope === scope) reset() }
        }
        PredictiveBackHandler(enabled, onProgress = { events ->
            var startY: Float? = null
            events.collect { event ->
                if (startY == null) startY = event.touchY
                drag = Drag(scope, event, startY)
            }
        }, onCommit = onBack, onCancel = ::reset)
    }

    fun transform(layer: GraphicsLayerScope, radius: Dp) = with(layer) {
        val current = drag ?: return@with
        val event = current.event
        // Fade out the gesture transform as Expansion brings the page back to its source.
        val remaining = (1f + current.scope.relativeDepth).coerceIn(0f, 1f)
        val fraction = easing.transform(event.progress) * remaining
        if (fraction <= 0f) return@with
        scaleX = 1f - .1f * fraction
        scaleY = scaleX
        val direction = when (event.swipeEdge) {
            NavSwipeEdge.Left -> 1f
            NavSwipeEdge.Right -> -1f
            NavSwipeEdge.None -> 0f
        }
        translationX = direction * (size.width * .05f - 8.dp.toPx()).coerceAtLeast(0f) * fraction
        val limit = (size.height * .05f - 8.dp.toPx()).coerceAtLeast(0f)
        translationY = ((event.touchY - current.startY) * .1f).coerceIn(-limit, limit) * fraction
        shape = RoundedCornerShape(maxOf(radius, 28.dp))
        clip = true
    }
}
