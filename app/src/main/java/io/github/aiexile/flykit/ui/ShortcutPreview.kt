package io.github.aiexile.flykit.ui

import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import io.github.aiexile.flykit.EdgeSettings
import io.github.aiexile.flykit.ShortcutLayout

@Composable
internal fun ShortcutPreview(
    apps: List<AppEntry>, side: Int, dragged: String?, modifier: Modifier = Modifier,
) {
    var left by rememberSaveable(side) { mutableStateOf(side == EdgeSettings.LEFT) }
    val context = LocalContext.current
    val display = remember(context, LocalConfiguration.current) {
        context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
    }
    val density = LocalDensity.current.density
    val triggerRadius = rememberCornerRadii().forSide(left)
    val colors = CouiTheme.colorScheme
    val accent = colors.accentOnSurface
    val more = remember(context) {
        context.assets.open("flyme_more.png").use { BitmapFactory.decodeStream(it).asImageBitmap() }
    }
    BoxWithConstraints(
        modifier.clip(CouiShape(22.dp)).background(colors.surface)
            .background(Brush.verticalGradient(listOf(accent.copy(alpha = .04f), accent.copy(alpha = .13f)))),
    ) {
        val layout = remember(display, density, left, apps.size, maxWidth, maxHeight, triggerRadius) {
            ShortcutLayout(display.width() / density, display.height() / density, left,
                apps.size.takeIf { it > 0 } ?: 4, maxWidth.value, maxHeight.value, triggerRadius)
        }
        Canvas(Modifier.matchParentSize()) {
            val r = layout.corner.dp.toPx()
            withTransform({
                translate(if (left) 0f else size.width, size.height)
                if (!left) scale(-1f, 1f, Offset.Zero)
            }) {
                drawCircle(accent.copy(alpha = .14f), r, Offset.Zero)
                val tip = Offset(r * .52f, -r * .52f)
                val stroke = 2.dp.toPx()
                for (start in listOf(Offset(r * .25f, -r * .25f), tip - Offset(r * .22f, 0f),
                    tip + Offset(0f, r * .22f))) {
                    drawLine(accent, start, tip, stroke, StrokeCap.Round)
                }
            }
            if (apps.isEmpty()) {
                repeat(5) { i ->
                    drawCircle(accent.copy(alpha = .2f), layout.radius.dp.toPx(),
                        Offset(layout.x(i).dp.toPx(), layout.y(i).dp.toPx()), style = Stroke(1.5.dp.toPx()))
                }
            }
            val index = apps.indexOfFirst { it.packageName == dragged }
            if (index >= 0) {
                drawCircle(accent, layout.radius.dp.toPx() + 2.dp.toPx(),
                    Offset(layout.x(index).dp.toPx(), layout.y(index).dp.toPx()), style = Stroke(2.dp.toPx()))
            }
        }

        if (apps.isNotEmpty()) {
            for (i in 0..apps.size) {
                val app = apps.getOrNull(i)
                key(app?.packageName) {
                    val position = Modifier
                        .absoluteOffset((layout.x(i) - layout.radius).dp, (layout.y(i) - layout.radius).dp)
                        .size((layout.radius * 2).dp).clip(CircleShape)
                    when {
                        app == null -> Image(more, "更多", position)
                        app.icon != null -> Image(app.icon, app.label, position)
                        else -> AppIcon(app, position)
                    }
                }
            }
        }
        val both = side == EdgeSettings.BOTH
        Row(
            Modifier.align(if (left) Alignment.TopEnd else Alignment.TopStart).padding(8.dp)
                .clip(CircleShape).background(colors.surface.copy(alpha = .85f))
                .clickable(enabled = both, role = Role.Button, onClickLabel = "切换预览方向") { left = !left }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(text = if (left) "左下角" else "右下角", kind = CouiTextKind.ItemSummary, color = colors.onSurface)
            if (both) Image(CouiIcons.Filled.Transfer, null, Modifier.size(16.dp).rotate(90f),
                colorFilter = ColorFilter.tint(accent))
        }
    }
}
