package io.github.aiexile.flykit

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.animation.PathInterpolator
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.view.doOnPreDraw
import java.util.function.Consumer

/** The wheel belongs to the gesture looper, the focusable menu to SystemUI's main looper. */
internal class MoreMenu(
    private val context: Context,
    private val zoom: Zoom,
    private val snapshot: Zoom.Config,
    private val fromLeft: Boolean,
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
                val root = MenuWindow(context, zoom, snapshot, fromLeft, ::finish)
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
    private val fromLeft: Boolean,
    private val finish: (String?) -> Unit,
) : Dialog(host, android.R.style.Theme_Translucent_NoTitleBar) {
    private var exiting = false
    private val panel = MoreMenuContent(context, zoom, snapshot, ::exit)
    private val back = OnBackInvokedCallback { if (!exiting) panel.back() }
    private val wm = host.getSystemService(WindowManager::class.java)!!
    private val dark = context.resources.configuration.isNightModeActive
    private val card = GradientDrawable().apply {
        cornerRadius = context.dp(38).toFloat()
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
        if (animate) {
            decor.alpha = 0f
            decor.scaleX = .48f
            decor.scaleY = .48f
        }
        // Anchor the whole card, including its background, to the gesture side.
        // Recompute the pivot when the keyboard resizes the window.
        decor.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            view.pivotX = if (fromLeft) 0f else view.width.toFloat()
            view.pivotY = view.height.toFloat()
        }
        decor.doOnPreDraw {
            if (it.isHardwareAccelerated) it.viewTreeObserver.registerFrameCommitCallback(committed)
            else it.post(committed)
            if (animate && !exiting) {
                it.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setInterpolator(PathInterpolator(.18f, .75f, .22f, 1f)).setDuration(300)
                    .withEndAction { if (!exiting) wm.addCrossWindowBlurEnabledListener(blurListener) }.start()
            }
        }
        show()
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
        if (!animate) wm.addCrossWindowBlurEnabledListener(blurListener)
    }

    private fun exit(id: String?) {
        if (exiting) return
        exiting = true
        tintMotion.cancel()
        val decor = window!!.decorView
        decor.animate().cancel()
        if (!decor.isAttachedToWindow || !decor.isLaidOut || !ValueAnimator.areAnimatorsEnabled()) {
            return finish(id)
        }
        decor.animate().alpha(0f).scaleX(.48f).scaleY(.48f)
            .setInterpolator(PathInterpolator(.36f, 0f, .74f, .48f)).setDuration(170)
            .withEndAction { finish(id) }.start()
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
            window?.decorView?.animate()?.cancel()
            panel.dispose()
        } finally {
            dismiss()
        }
    }
}
