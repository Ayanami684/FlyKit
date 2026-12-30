package io.github.aiexile.flykit

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.animation.PathInterpolator
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.animation.doOnEnd
import androidx.core.view.doOnPreDraw
import java.util.function.Consumer
import kotlin.math.ceil

/** Screen pixels captured on the gesture looper, before the wheel retracts. */
internal data class MenuAnchor(val x: Float, val y: Float, val diameter: Float)

/** The wheel belongs to the gesture looper, the focusable menu to SystemUI's main looper. */
internal class MoreMenu(
    private val context: Context,
    private val zoom: Zoom,
    private val snapshot: Zoom.Config,
    private val anchor: MenuAnchor,
    private val trace: GestureTrace,
    private val selectedAt: Long,
    private var releaseWheel: Consumer<Boolean>?,
    private val select: Consumer<String?>,
) {
    private val controller = Handler(checkNotNull(Looper.myLooper()))
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var closed = false
    private var finishing = false
    private var window: MenuWindow? = null

    fun show() {
        main.post {
            if (closed) return@post
            try {
                if (snapshot !== zoom.config || !zoom.unlocked()) return@post finish(null)
                trace.mark("menu create cached=${zoom.menuCache.page != null}")
                val root = MenuWindow(context, zoom, snapshot, anchor, ::finish)
                window = root
                root.open {
                    trace.mark("menu first frame committed elapsedMs=${SystemClock.uptimeMillis() - selectedAt}")
                    release(animate = true)
                }
            } catch (error: Throwable) {
                Log.w(Zoom.TAG, "Unable to open native menu", error)
                finish(null)
            }
        }
    }

    private fun release(animate: Boolean) {
        releaseWheel?.let { callback -> controller.post { callback.accept(animate && !closed) } }
        releaseWheel = null
    }

    // Detach before launching tools such as screenshots. Never dispatch a stale choice.
    private fun finish(id: String?) {
        if (closed || finishing) return
        finishing = true
        main.post {
            detach()
            controller.post { if (!closed) select.accept(id) }
        }
    }

    fun close() {
        closed = true
        main.post { detach() }
    }

    private fun detach() {
        release(animate = false)
        val root = window ?: return
        window = null
        runCatching { root.dispose() }.onFailure { Log.w(Zoom.TAG, "Menu cleanup", it) }
    }
}

/** A panel-sized window lets Android blur only the rounded card, leaving the host app sharp. */
internal class MenuWindow(
    host: Context,
    zoom: Zoom,
    snapshot: Zoom.Config,
    private val anchor: MenuAnchor,
    private val finish: (String?) -> Unit,
) : Dialog(host, android.R.style.Theme_Translucent_NoTitleBar) {
    private var exiting = false
    private val fluid = snapshot.wheelStyle == WheelStyle.FLUID
    private var motion: ValueAnimator? = null
    private var progress = 0f
    private val screen = IntArray(2)
    private val local = IntArray(2)
    private val panel = MoreMenuContent(context, zoom, snapshot, ::exit)
    private val back = OnBackInvokedCallback { if (!exiting) panel.back() }
    private val wm = host.getSystemService(WindowManager::class.java)!!
    private val dark = context.resources.configuration.isNightModeActive
    private val corner = context.dp(38).toFloat()
    private val card = GradientDrawable().apply {
        cornerRadius = corner
        setColor(if (dark) 0xff20242b.toInt() else 0xffedf0f6.toInt())
    }
    private var blurred = false
    private val tintMotion = ValueAnimator.ofInt(255, if (dark) 208 else 188).apply {
        duration = 120
        addUpdateListener { card.alpha = it.animatedValue as Int }
    }
    private val blurListener = Consumer<Boolean> { enabled ->
        if (exiting || enabled == blurred) return@Consumer
        blurred = enabled
        // Install blur behind an opaque, stationary card. Only reveal it once
        // the window has its final bounds, without replacing the background.
        if (enabled) {
            window!!.setBackgroundBlurRadius(context.dp(32))
            tintMotion.start()
        } else {
            tintMotion.cancel()
            card.alpha = 255
            window!!.setBackgroundBlurRadius(0)
        }
    }

    @SuppressLint("WrongConstant")
    fun open(committed: () -> Unit) {
        val w = checkNotNull(window)
        w.setType(StripView.PANEL)
        w.addFlags(LayoutParams.FLAG_HARDWARE_ACCELERATED)
        w.clearFlags(LayoutParams.FLAG_DIM_BEHIND)
        w.setSoftInputMode(LayoutParams.SOFT_INPUT_ADJUST_RESIZE or LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        setCanceledOnTouchOutside(true)
        setContentView(panel)
        // Apply after decor installation so the theme cannot restore its entrance animation.
        w.setWindowAnimations(0)
        val metrics = wm.currentWindowMetrics
        val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        val available = metrics.bounds
        w.attributes = w.attributes.apply {
            title = "FlyKit.More"
            gravity = Gravity.CENTER
            setFitInsetsTypes(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            width = minOf(context.dp(424), available.width() - bars.left - bars.right - context.dp(32)).coerceAtLeast(1)
            height = minOf(context.dp(578), available.height() - bars.top - bars.bottom - context.dp(12)).coerceAtLeast(1)
        }
        w.setBackgroundDrawable(card)
        val decor = w.decorView
        decor.clipToOutline = true
        decor.elevation = context.dp(16).toFloat()
        val animate = ValueAnimator.areAnimatorsEnabled()
        if (fluid && animate) decor.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                // Grow the button into the longer dimension of the card. Only
                // the outline changes, keeping layout, blur and touch bounds stable.
                val f = (progress * progress / .72f).coerceIn(0f, 1f)
                val round = 1f - f * f * (3 - 2 * f)
                val small = minOf(view.width, view.height)
                val dx = ((view.width - small) * .5f * round).toInt()
                val dy = ((view.height - small) * .5f * round).toInt()
                val radius = corner + (small * .5f - corner) * round
                outline.setRoundRect(dx, dy, view.width - dx, view.height - dy, radius)
            }
        }
        progress = if (animate) 0f else 1f
        decor.alpha = progress
        decor.doOnPreDraw {
            if (it.isHardwareAccelerated) it.viewTreeObserver.registerFrameCommitCallback(committed)
            else it.post(committed)
            if (animate && !exiting) {
                val curve = if (fluid) PathInterpolator(.21f, .81f, .27f, 1.067f)
                    else PathInterpolator(.18f, .75f, .22f, 1f)
                animateTo(1f, if (fluid) 340 else 300, curve) {
                    wm.addCrossWindowBlurEnabledListener(blurListener)
                }
            }
        }
        show()
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
        if (!animate) wm.addCrossWindowBlurEnabledListener(blurListener)
    }

    private fun transform(fraction: Float, closing: Float = 0f, reserveSpace: Boolean = false) {
        progress = fraction
        val view = window!!.decorView
        // Both locations include the current animation. Their difference is
        // the window origin, even on reversal or after an IME resize.
        view.getLocationOnScreen(screen)
        view.getLocationInWindow(local)
        val x = anchor.x - (screen[0] - local[0])
        val y = anchor.y - (screen[1] - local[1])
        if (reserveSpace) reserveMotionSpace(x, y)
        // The fluid outline and FIT_CENTER image occupy the short side of
        // the card. Its first visible circle must exactly cover the wheel icon.
        val expansion = fraction * fraction
        val remaining = 1f - expansion
        view.translationX = (x - view.width / 2f) * remaining
        view.translationY = (y - view.height / 2f) * remaining
        val extent = if (fluid) minOf(view.width, view.height) else maxOf(view.width, view.height)
        val startScale = (anchor.diameter / extent).coerceAtMost(1f)
        val scale = expansion + startScale * remaining
        view.scaleX = scale
        view.scaleY = scale
        if (fluid) {
            // Close the visible card as a single layer. Replaying reveal in
            // reverse would bring back the blue button before dismissal.
            view.alpha = 1f - closing * closing * (3f - 2f * closing)
            view.invalidateOutline()
            if (!exiting) panel.reveal(expansion)
        } else {
            view.alpha = (fraction * 4f).coerceAtMost(1f)
        }
    }

    // The button can lie outside the dialog, especially in landscape. Extend
    // only the drawing surface, keeping the input and blur bounds on the card.
    private fun reserveMotionSpace(x: Float, y: Float) {
        val w = window!!
        val view = w.decorView
        val attrs = w.attributes
        val shadow = ceil(view.elevation * 2).toInt()
        val radius = anchor.diameter / 2
        fun padding(distance: Float) = shadow + ceil(distance.coerceAtLeast(0f)).toInt()
        runCatching {
            val type = LayoutParams::class.java
            val insets = RomAccess.field(type, Rect::class.java, "surfaceInsets").get(attrs) as Rect
            val room = Rect(maxOf(insets.left, padding(radius - x)), maxOf(insets.top, padding(radius - y)),
                maxOf(insets.right, padding(x + radius - view.width)), maxOf(insets.bottom, padding(y + radius - view.height)))
            if (room == insets) return
            RomAccess.field(type, Boolean::class.javaPrimitiveType, "hasManualSurfaceInsets").setBoolean(attrs, true)
            RomAccess.field(type, Boolean::class.javaPrimitiveType, "preservePreviousSurfaceInsets").setBoolean(attrs, false)
            insets.set(room)
            w.attributes = attrs
        }.onFailure { Log.w(Zoom.TAG, "Menu surface padding unavailable", it) }
    }

    private fun animateTo(target: Float, millis: Long, curve: PathInterpolator, done: () -> Unit) {
        transform(progress, reserveSpace = true)
        val animator = ValueAnimator.ofFloat(progress, target)
        motion = animator
        animator.duration = millis
        animator.interpolator = curve
        animator.addUpdateListener { transform(it.animatedValue as Float, if (exiting) it.animatedFraction else 0f) }
        animator.doOnEnd {
            if (motion === it) {
                motion = null
                done()
            }
        }
        animator.start()
    }

    private fun stopMotion() {
        val current = motion
        motion = null
        current?.cancel()
    }

    private fun exit(id: String?) {
        if (exiting) return
        // Cross-window blur has its own surface and outlives a view alpha fade.
        if (fluid && blurred) blurListener.accept(false)
        exiting = true
        tintMotion.cancel()
        val decor = window!!.decorView
        stopMotion()
        if (!decor.isAttachedToWindow || !decor.isLaidOut || !ValueAnimator.areAnimatorsEnabled() || progress <= 0f) {
            return finish(id)
        }
        if (fluid) {
            // End before the button phase, including a reversal during opening.
            animateTo(progress * .46f, 132, PathInterpolator(.32f, .04f, .52f, 1f)) { finish(id) }
        } else {
            animateTo(0f, 170, PathInterpolator(.36f, 0f, .74f, .48f)) { finish(id) }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent) = exiting || super.dispatchTouchEvent(event)

    override fun cancel() = exit(null)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) panel.post { if (isShowing && !panel.hasWindowFocus()) cancel() }
    }

    fun dispose() {
        exiting = true
        tintMotion.cancel()
        runCatching { wm.removeCrossWindowBlurEnabledListener(blurListener) }
        runCatching { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back) }
        try {
            stopMotion()
            panel.dispose()
        } finally {
            dismiss()
        }
    }
}
