package io.github.aiexile.flykit

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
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
    private val trace: GestureTrace,
    private val selectedAt: Long,
    private var releaseWheel: Runnable?,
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
                val root = MenuWindow(context, zoom, snapshot, ::finish)
                window = root
                root.open {
                    trace.mark("menu first frame committed elapsedMs=${SystemClock.uptimeMillis() - selectedAt}")
                    release()
                }
            } catch (error: Throwable) {
                Log.w(Zoom.TAG, "Unable to open native menu", error)
                finish(null)
            }
        }
    }

    private fun release() {
        releaseWheel?.let { controller.post(it) }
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
        release()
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
    private val finish: (String?) -> Unit,
) : Dialog(host, android.R.style.Theme_Translucent_NoTitleBar) {
    private val panel = MoreMenuContent(context, zoom, snapshot, finish)
    private val back = OnBackInvokedCallback { panel.back() }
    private val wm = host.getSystemService(WindowManager::class.java)!!
    private val blurListener = Consumer<Boolean> { enabled -> updateBackground(enabled) }

    private fun updateBackground(blur: Boolean) {
        val dark = context.resources.configuration.isNightModeActive
        val tint = if (dark) 0x0020242b else 0x00edf0f6
        val alpha = if (!blur) 255 else if (dark) 208 else 188
        val card = GradientDrawable().apply {
            cornerRadius = context.dp(38).toFloat()
            setColor(tint or (alpha shl 24))
        }
        window!!.apply {
            setBackgroundDrawable(card)
            setBackgroundBlurRadius(if (blur) context.dp(32) else 0)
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
        updateBackground(wm.isCrossWindowBlurEnabled)
        val decor = w.decorView
        decor.clipToOutline = true
        decor.elevation = context.dp(16).toFloat()
        decor.alpha = .86f
        decor.scaleX = .975f
        decor.scaleY = .975f
        decor.translationY = context.dp(6).toFloat()
        decor.doOnPreDraw {
            if (it.isHardwareAccelerated) it.viewTreeObserver.registerFrameCommitCallback(committed)
            else it.post(committed)
            it.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setInterpolator(PathInterpolator(.18f, .85f, .24f, 1f)).setDuration(110).start()
        }
        show()
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
        wm.addCrossWindowBlurEnabledListener(blurListener)
    }

    override fun cancel() = finish(null)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) panel.post { if (isShowing && !panel.hasWindowFocus()) finish(null) }
    }

    fun dispose() {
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
