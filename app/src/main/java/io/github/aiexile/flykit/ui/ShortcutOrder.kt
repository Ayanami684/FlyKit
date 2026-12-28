package io.github.aiexile.flykit.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

internal fun <T> List<T>.move(from: Int, to: Int): List<T> =
    if (from == to) this else toMutableList().apply { add(to, removeAt(from)) }

internal fun dragDestination(from: Int, delta: Float, cell: Float, count: Int): Int =
    (from + (delta / cell).roundToInt()).coerceIn(0, count - 1)

@Composable
internal fun ShortcutOrder(
    apps: List<AppEntry>,
    onPreview: (List<AppEntry>, String?) -> Unit,
    onChange: (List<AppEntry>) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var from by remember(apps) { mutableIntStateOf(-1) }
    var to by remember(apps) { mutableIntStateOf(-1) }
    var dragX by remember(apps) { mutableFloatStateOf(0f) }
    fun finish(commit: Boolean) {
        if (commit && from >= 0 && from != to) onChange(apps.move(from, to))
        onPreview(emptyList(), null)
        from = -1
        to = -1
        dragX = 0f
    }

    // Keep the pointer receiver stationary. Move only the drawn icons until drop.
    Row(
        Modifier.widthIn(max = (72 * apps.size).dp).fillMaxWidth().height(60.dp)
            .pointerInput(apps) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { point ->
                        from = (point.x * apps.size / size.width).toInt().coerceIn(apps.indices)
                        to = from
                        dragX = 0f
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onPreview(apps, apps[from].packageName)
                    },
                    onDragCancel = { finish(false) },
                    onDragEnd = { finish(true) },
                    onDrag = { change, delta ->
                        change.consume()
                        val cell = size.width.toFloat() / apps.size
                        dragX += delta.x
                        val next = dragDestination(from, dragX, cell, apps.size)
                        if (next != to) {
                            to = next
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onPreview(apps.move(from, to), apps[from].packageName)
                        }
                    },
                )
            },
    ) {
        apps.forEachIndexed { index, app ->
            key(app.packageName) {
                val moving = from == index
                val shift = when {
                    index > from && index <= to -> -1f
                    index < from && index >= to -> 1f
                    else -> 0f
                }
                val displacement by animateFloatAsState(shift, label = "让位")
                Box(
                    Modifier.weight(1f).height(60.dp).zIndex(if (moving) 1f else 0f)
                        .graphicsLayer {
                            translationX = if (moving) {
                                dragX.coerceIn(-index * size.width, (apps.lastIndex - index) * size.width)
                            } else if (from >= 0) displacement * size.width else 0f
                            translationY = if (moving) -5.dp.toPx() else 0f
                            scaleX = if (moving) 1.14f else 1f
                            scaleY = scaleX
                        }
                        .semantics {
                            customActions = buildList {
                                if (index > 0) add(CustomAccessibilityAction("向前移动") {
                                    onChange(apps.move(index, index - 1))
                                    true
                                })
                                if (index < apps.lastIndex) add(CustomAccessibilityAction("向后移动") {
                                    onChange(apps.move(index, index + 1))
                                    true
                                })
                            }
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() }, indication = null,
                            role = Role.Button, onClickLabel = "移除${app.label}",
                        ) {
                            if (from < 0) onChange(apps - app)
                        },
                    contentAlignment = Alignment.Center,
                ) { AppIcon(app, size = 40.dp) }
            }
        }
    }
}
