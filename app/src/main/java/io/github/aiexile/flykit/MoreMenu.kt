package io.github.aiexile.flykit

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.doOnAttach
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.itos.coui.icons.R as IconR
import com.itos.coui.theme.CouiTheme
import java.util.function.Consumer

/** The gesture controller and the Compose window live on different loopers. */
internal class MoreMenu(
    private val context: Context,
    private val zoom: Zoom,
    private val snapshot: Zoom.Config,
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
                val root = MenuWindow(context) { finish(null) }
                window = root
                root.show(zoom, snapshot, ::finish)
            } catch (error: Throwable) {
                Log.w(Zoom.TAG, "Unable to open COUI menu", error)
                finish(null)
            }
        }
    }

    // Close the window before dispatching tools such as screenshots. A configuration
    // change or screen lock can invalidate a selection while it is being handed back.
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
        val root = window ?: return
        window = null
        root.dismiss()
    }
}

// AndroidX looks up its own resource IDs. Keep the SystemUI window token, package
// identity and services, but resolve Compose resources from the module APK.
private class MenuContext(base: Context) : ContextWrapper(base) {
    private val module = base.createPackageContext(BuildConfig.APPLICATION_ID, 0)
    override fun getResources() = module.resources
    override fun getAssets() = module.assets
    override fun getTheme() = module.theme
    override fun getClassLoader() = MoreMenu::class.java.classLoader!!

    // COUI creates a day/night context for each icon. ContextWrapper's default
    // implementation delegates to SystemUI, losing the module resource table.
    override fun createConfigurationContext(overrideConfiguration: Configuration): Context =
        module.createConfigurationContext(overrideConfiguration)

    init {
        // Lazy grid items compose after show() returns. Fail inside show() instead
        // if the installed APK no longer supplies the module's icon resources.
        val configured = createConfigurationContext(resources.configuration).resources
        for (id in intArrayOf(
            IconR.drawable.coui_next_filled, IconR.drawable.coui_add_filled,
            IconR.drawable.coui_search_outlined, IconR.drawable.coui_close_filled,
        )) {
            check(configured.getResourcePackageName(id) == BuildConfig.APPLICATION_ID)
            configured.getXml(id).close()
        }
    }
}

@SuppressLint("ViewConstructor")
private class MenuWindow(context: Context, private val cancelMenu: () -> Unit) :
    FrameLayout(context), SavedStateRegistryOwner, ViewModelStoreOwner, OnBackPressedDispatcherOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val state = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = state.savedStateRegistry
    override val viewModelStore = ViewModelStore()
    override val onBackPressedDispatcher = OnBackPressedDispatcher { cancelMenu() }
    private val back = OnBackInvokedCallback { onBackPressedDispatcher.onBackPressed() }
    private val wm = context.getSystemService(WindowManager::class.java)!!
    private val content = ComposeView(MenuContext(context))

    @SuppressLint("WrongConstant")
    fun show(zoom: Zoom, snapshot: Zoom.Config, finish: (String?) -> Unit) {
        state.performAttach()
        state.performRestore(null)
        setViewTreeLifecycleOwner(this)
        setViewTreeSavedStateRegistryOwner(this)
        setViewTreeViewModelStoreOwner(this)
        setViewTreeOnBackPressedDispatcherOwner(this)
        lifecycle.currentState = Lifecycle.State.CREATED
        content.doOnAttach {
            try {
                findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, back,
                )
                lifecycle.currentState = Lifecycle.State.RESUMED
                content.setContent {
                    CouiTheme { MoreMenuContent(zoom, snapshot, finish) }
                }
            } catch (error: Throwable) {
                content.visibility = GONE
                Log.w(Zoom.TAG, "Unable to attach COUI menu", error)
                cancelMenu()
            }
        }
        addView(content, MATCH_PARENT, MATCH_PARENT)
        val params = WindowManager.LayoutParams(
            MATCH_PARENT, MATCH_PARENT, StripView.PANEL,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            title = "FlyKit.More"
            setFitInsetsTypes(0)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        }
        wm.addView(this, params)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
        return true
    }

    override fun onWindowFocusChanged(focused: Boolean) {
        super.onWindowFocusChanged(focused)
        if (!focused) post { if (!hasWindowFocus()) cancelMenu() }
    }

    fun dismiss() {
        runCatching {
            findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(back)
            windowToken?.let { context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(it, 0) }
        }.onFailure { Log.w(Zoom.TAG, "Menu input cleanup", it) }
        runCatching {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                lifecycle.currentState = Lifecycle.State.DESTROYED
            }
            content.disposeComposition()
            viewModelStore.clear()
        }.onFailure { Log.w(Zoom.TAG, "Menu composition cleanup", it) }
        runCatching { if (parent != null) wm.removeViewImmediate(this) }
            .onFailure { Log.w(Zoom.TAG, "Menu close", it) }
    }
}
