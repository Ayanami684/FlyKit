package io.github.aiexile.flykit

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.withTranslation
import kotlin.math.cos
import kotlin.math.sin

/** A local gesture surface. All positions, hit tests and transitions use the SystemUI renderer. */
internal class WheelDemo(
    private val style: WheelStyle, left: Boolean, private val images: List<Bitmap>, private val density: Float,
) {
    private val arc = Swipe.Arc(360f, 244f, left, images.size)
    private val classic = style == WheelStyle.FLYME
    private val corner = if (left) 0f else arc.width
    private val swipe = checkNotNull(Swipe.begin(corner, arc.height, arc.width, arc.height, Swipe.BOTH, Swipe.DEFAULT_CORNER))
    private val side = if (left) 1 else -1
    private fun renderer() = WheelRenderer(arc, style, images, density, corner + side * 48, arc.height - 55)
    private var wheel = renderer()
    private var opened = 0f
    private var scripted = true
    private var selection = -1
    private var closing = false
    private var exit = FluidMotion.Exit.RETREAT
    private var exitAt = 1440f
    private var reopenAt = 1770f
    val endTime get() = reopenAt + 430f

    private fun point(x: Float, y: Float, time: Float) {
        if (!classic && !scripted) {
            if (wheel.folded()) {
                if (!swipe.canReopen(x, y)) return
                wheel.reopen(x, y, time - opened)
            } else if (swipe.retreated(x, y)) {
                selection = -1
                wheel.fold(time - opened)
                return
            }
        }
        selection = arc.index(x, y, 0f)
        wheel.point(x, y, selection, time - opened)
    }

    // A slow sweep, a quick reversal and a pull back to the corner.
    private fun sample(time: Float) {
        fun ease(t: Float): Float {
            val f = t.coerceIn(0f, 1f)
            return f * f * (3 - 2 * f)
        }
        val start = arc.degrees((arc.count - 1) / 3)
        val end = arc.degrees(arc.count - 1)
        val angle = Math.toRadians(start + (end - start) *
            (ease((time - 350) / 640) - .62f * ease((time - 990) / 255)))
        val r = 68 + (arc.radius - 68) * ease(time / 335) - (arc.radius - 49) * ease((time - 1250) / 190)
        point(corner + side * r * sin(angle).toFloat(), arc.height - r * cos(angle).toFloat(), time)
    }

    fun grab(time: Float) {
        if (closing) reopen(time)
        scripted = false
        exitAt = Float.POSITIVE_INFINITY
        reopenAt = Float.POSITIVE_INFINITY
    }

    fun drag(x: Float, y: Float, width: Int, height: Int, time: Float) {
        val scale = minOf(width, height) / arc.height
        if (scale <= 0f) return
        val localX = if (arc.left) x / scale else arc.width + (x - width) / scale
        point(localX, arc.height + (y - height) / scale, time)
    }

    fun release(time: Float) {
        exit = if (selection >= 0) FluidMotion.Exit.COMMIT else FluidMotion.Exit.CANCEL
        exitAt = if (classic) maxOf(time, opened + WheelRenderer.CLASSIC_IN) else time
        reopenAt = exitAt + 305
    }

    private fun reopen(time: Float) {
        wheel = renderer()
        opened = time
        closing = false
        selection = -1
    }

    fun draw(canvas: Canvas, width: Float, height: Float, time: Float) {
        if (time >= reopenAt && opened < reopenAt) reopen(reopenAt)
        if (scripted && time < exitAt) sample(time)
        if (time >= exitAt && time < reopenAt && !closing) {
            closing = true
            if (classic) wheel.rest(exitAt - opened) else if (!wheel.folded()) wheel.beginExit(exit, selection)
        }
        val opacity = if (!classic && closing && !wheel.folded()) {
            val progress = ((time - exitAt) / exit.duration).coerceIn(0f, 1f)
            wheel.retract(progress)
            1f - WheelRenderer.FADE.getInterpolation(progress)
        } else {
            wheel.frame(time - opened, if (closing) exitAt - opened else Float.POSITIVE_INFINITY)
            1f
        }
        if (opacity <= 0f) return
        val scale = minOf(width, height) / arc.height
        canvas.withTranslation(if (arc.left) 0f else width - arc.width * scale, height - arc.height * scale) {
            scale(scale, scale)
            wheel.draw(this, opacity)
        }
    }
}
