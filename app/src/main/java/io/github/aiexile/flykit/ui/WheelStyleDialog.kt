package io.github.aiexile.flykit.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.Dialog
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import io.github.aiexile.flykit.EdgeSettings
import io.github.aiexile.flykit.WheelDemo
import io.github.aiexile.flykit.WheelStyle

internal val WheelStyle.label get() = when (this) {
    WheelStyle.FLYME -> "Flyme 经典"
    WheelStyle.FLUID -> "FlyKit 灵动"
}

@Composable
internal fun WheelStyleDialog(
    settings: EdgeSettings, apps: List<AppEntry>?, dismiss: () -> Unit, apply: (WheelStyle) -> Unit,
) {
    var style by rememberSaveable { mutableStateOf(settings.wheelStyle) }
    var replay by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val images = remember(context, settings.apps, apps) {
        val icons = settings.apps.mapNotNull { id -> apps?.find { it.packageName == id }?.icon }
            .ifEmpty { apps.orEmpty().filter { it.isTool }.mapNotNull { it.icon }.take(4) }
        icons.map { it.asAndroidBitmap() } + context.assets.open("flyme_more.png").use { BitmapFactory.decodeStream(it) }
    }
    val colors = CouiTheme.colorScheme
    val accent = colors.accentOnSurface
    val left = settings.side == EdgeSettings.LEFT
    Dialog(
        visible = true, onDismissRequest = dismiss, title = "动效风格",
        confirmAction = CouiDialogAction(text = "应用", onClick = { apply(style) }, style = CouiDialogActionStyle.Primary),
        dismissAction = CouiDialogAction(text = "取消", onClick = dismiss),
        material = null, backdrop = null,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.fillMaxWidth().height(168.dp).clip(CouiShape(22.dp))
                    .background(Brush.verticalGradient(listOf(accent.copy(alpha = .06f), accent.copy(alpha = .22f))))
                    .clickable(role = Role.Button, onClickLabel = "重播动效") { replay++ },
            ) {
                MotionSample(style, left, images, replay, Modifier.matchParentSize())
                Column(Modifier.align(if (left) Alignment.TopEnd else Alignment.TopStart).padding(12.dp),
                    horizontalAlignment = if (left) Alignment.End else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(text = "重播", kind = CouiTextKind.ItemSummary, color = accent,
                        modifier = Modifier.background(colors.surface.copy(alpha = .9f), CouiShape(18.dp))
                            .padding(14.dp, 7.dp))
                    Text(text = "沿图标滑动试试", kind = CouiTextKind.ItemSummary, color = colors.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth().selectableGroup().background(accent.copy(alpha = .07f), CouiShape(24.dp))
                .padding(3.dp)) {
                for (choice in WheelStyle.entries) {
                    val active = style == choice
                    Box(
                        Modifier.weight(1f).clip(CouiShape(22.dp))
                            .then(if (active) Modifier.background(colors.surface) else Modifier)
                            .selectable(active, role = Role.RadioButton) { style = choice; replay++ }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = choice.label, kind = CouiTextKind.ItemTitle,
                            color = if (active) accent else colors.onSurfaceVariant)
                    }
                }
            }
            val description = when (style) {
                WheelStyle.FLYME -> "旋转展开，选中时亮起白环，淡出收起"
                WheelStyle.FLUID -> "顺势弹开，按住不松手可反复展开和收回"
            }
            Text(text = description, kind = CouiTextKind.ItemSummary, color = colors.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

// A drag can take over the scripted sweep. Releasing never dispatches a shortcut.
@Composable
private fun MotionSample(style: WheelStyle, left: Boolean, images: List<Bitmap>, replay: Int, modifier: Modifier) {
    val density = LocalDensity.current.density
    val demo = remember(left, style, images, density, replay) { WheelDemo(style, left, images, density) }
    var time by remember(demo) { mutableFloatStateOf(0f) }
    var gesture by remember(demo) { mutableIntStateOf(0) }
    LaunchedEffect(demo, gesture) {
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale == 0f) {
            if (demo.endTime.isFinite()) time = demo.endTime
            return@LaunchedEffect
        }
        var previous = withFrameNanos { it }
        while (time < demo.endTime) {
            val now = withFrameNanos { it }
            time = minOf(time + (now - previous) / (scale * 1_000_000f), demo.endTime)
            previous = now
        }
    }
    Canvas(modifier.pointerInput(demo) {
        fun move(at: Offset) = demo.drag(at.x, at.y, size.width, size.height, time)
        fun release() {
            demo.release(time)
            gesture++
        }
        detectDragGestures(
            onDragStart = {
                demo.grab(time)
                gesture++
                move(it)
            },
            onDragEnd = ::release,
            onDragCancel = ::release,
        ) { change, _ ->
            change.consume()
            move(change.position)
        }
    }) {
        demo.draw(drawContext.canvas.nativeCanvas, size.width, size.height, time)
    }
}
