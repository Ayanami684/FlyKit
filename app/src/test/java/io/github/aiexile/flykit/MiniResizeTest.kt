package io.github.aiexile.flykit

import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit.MILLISECONDS

/** Exercise the same reflective calls and completion protocol used on ColorOS. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE, qualifiers = "w400dp-h800dp-mdpi")
class MiniResizeTest {
    class Task {
        @JvmField var mUserId = 0
        @JvmField var mTaskId = 17
        @JvmField var effectiveUid = 10101
        var visible = true
        var display = 0
        val bounds = Rect(280, 540, 680, 1340)
        var scale = .25f
        fun getDisplayId() = display
        fun isVisible() = visible
        fun getWrapper() = this
        fun getExtImpl() = this
    }

    class Caption(context: Context) : View(context) {
        @JvmField var mTask = Task()
        @JvmField val mFlexibleTaskController = Controller()
        var mini = true
        fun isMiniZoomState() = mini
    }

    class Controller {
        val animator = Animator()
        var inOrientationChanging = false
        var committed: Rect? = null
        var manual = false
        fun getFlexibleInfoManager(task: Task) = this
        fun markVisibleBoundsManuallyChanged(value: Boolean) { manual = value }
        fun updateTaskExtraInfo(task: Task, kind: Int, a: Rect, b: Rect, scale: Float) {
            assertEquals(2, kind)
            assertEquals(a, b)
            assertEquals(task.scale, scale)
            committed = Rect(b)
        }
    }

    class Animator {
        @JvmField val mTaskIdToReboundSet = mutableMapOf<Int, Any>()
        var accepts = true
        lateinit var requested: Rect
        var ratio = 0f
        fun startBottomHandleReboundTaskSpringAnim(
            from: Rect, to: Rect, task: Task, scale: Float, flag: Int, extra: Int,
        ): Boolean {
            if (!accepts) return false
            requested = Rect(to)
            ratio = scale
            mTaskIdToReboundSet[task.mTaskId] = Any()
            return true
        }
    }

    private val app = RuntimeEnvironment.getApplication()
    private val wm = app.getSystemService(WindowManager::class.java)!!
    private val caption = Caption(app)
    private val task = caption.mTask
    private val controller = caption.mFlexibleTaskController
    private val animator = controller.animator
    private val api = MiniNative(Caption::class.java)
    private val screen = Rect(0, 0, 400, 800)
    private val loop = shadowOf(Looper.getMainLooper())
    private var failures = 0
    private val resize = MiniResize(api, Handler(Looper.getMainLooper())) { failures++ }
    private val target = api.target(caption)!!
    private fun frame() = requireNotNull(api.frame(target))
    private fun toggle() = resize.toggle(target, frame(), screen)

    @Before fun attach() {
        wm.addView(caption, WindowManager.LayoutParams(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY))
        loop.idle()
    }

    @After fun detach() {
        resize.forget(task)
        wm.removeViewImmediate(caption)
    }

    private fun land() {
        task.bounds.offsetTo(animator.requested.left, animator.requested.top)
        task.scale = animator.ratio
        animator.mTaskIdToReboundSet.clear()
        loop.idleFor(40, MILLISECONDS)
    }

    private val prefs = app.getSharedPreferences("mini", Context.MODE_PRIVATE)
    private val input = MiniController(api, prefs)
    private fun menu() = WindowInspector.getGlobalWindowViews().filterIsInstance<MiniMenu>().singleOrNull()

    private fun event(action: Int, down: Long, x: Float = 300f) {
        val props = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val coords = MotionEvent.PointerCoords().apply { this.x = x; y = 600f }
        val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, arrayOf(props),
            arrayOf(coords), 0, 0, 1f, 1f, 1, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        try { input.motion(caption, e) } finally { e.recycle() }
    }

    @Test fun shortPressDragAndDisabledMenuPassThrough() {
        val hold = ViewConfiguration.getLongPressTimeout().toLong() + 10
        event(MotionEvent.ACTION_DOWN, SystemClock.uptimeMillis())
        loop.idleFor(hold, MILLISECONDS)
        assertNull(menu())
        prefs.edit().putBoolean(OutsideDismiss.MINI_MENU, true).apply()
        loop.idle()
        for (action in listOf(MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_MOVE)) {
            val down = SystemClock.uptimeMillis()
            event(MotionEvent.ACTION_DOWN, down)
            event(action, down, 360f)
            loop.idleFor(hold, MILLISECONDS)
            assertNull(menu())
        }
    }

    @Test fun longPressShowsOnlyMenuAndSizeButtonStartsRealSpring() {
        prefs.edit().putBoolean(OutsideDismiss.MINI_MENU, true).apply()
        loop.idle()
        val before = WindowInspector.getGlobalWindowViews().toList()
        val down = SystemClock.uptimeMillis()
        event(MotionEvent.ACTION_DOWN, down)
        loop.idleFor(ViewConfiguration.getLongPressTimeout().toLong() + 250, MILLISECONDS)
        event(MotionEvent.ACTION_UP, down)
        val buttons = requireNotNull(menu())
        assertEquals(100, buttons.width)
        assertEquals(200, buttons.height)
        val tap = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(tap, tap, action, 50f, 130f, 0)
            try { buttons.dispatchTouchEvent(e) } finally { e.recycle() }
        }
        loop.idle()
        assertNull(menu())
        assertEquals(135, animator.requested.width())
        land()
        assertEquals(frame().rect(), controller.committed)
        assertEquals(before, WindowInspector.getGlobalWindowViews())
    }

    @Test fun nativeSpringRoundTripAfterDraggingAddsNoWindow() {
        val roots = WindowInspector.getGlobalWindowViews().toList()
        repeat(2) {
            assertTrue(toggle())
            assertFalse(toggle())
            assertEquals(135, animator.requested.width())
            loop.idleFor(64, MILLISECONDS)
            assertFalse(resize.enlarged(target, frame()))
            land()
            assertEquals(frame().rect(), controller.committed)
            assertTrue(controller.manual)
            assertTrue(resize.enlarged(target, frame()))
            task.bounds.offsetTo(10, 20)
            assertTrue(toggle())
            assertEquals(Rect(10, 20, 110, 220), animator.requested)
            land()
            assertFalse(resize.enlarged(target, frame()))
        }
        assertEquals(roots, WindowInspector.getGlobalWindowViews())
        assertEquals(0, failures)
    }

    @Test fun rejectionRotationAndInFlightSpringLeaveTaskAlone() {
        controller.inOrientationChanging = true
        assertFalse(toggle())
        controller.inOrientationChanging = false
        animator.accepts = false
        assertFalse(toggle())
        animator.accepts = true
        animator.mTaskIdToReboundSet[17] = Any()
        assertFalse(toggle())
        assertFalse(resize.busy())
        assertNull(controller.committed)
    }

    @Test fun replacedTimedOutAndOffTargetAnimationsCannotCommit() {
        assertTrue(toggle())
        animator.mTaskIdToReboundSet[17] = Any()
        loop.idleFor(35, MILLISECONDS)
        animator.mTaskIdToReboundSet.clear()
        assertTrue(toggle())
        loop.idleFor(3100, MILLISECONDS)
        animator.mTaskIdToReboundSet.clear()
        assertTrue(toggle())
        animator.mTaskIdToReboundSet.clear()
        loop.idleFor(35, MILLISECONDS)
        assertEquals(3, failures)
        assertFalse(resize.enlarged(target, frame()))
        assertNull(controller.committed)
    }

    @Test fun invalidTargetsAndCaptionReuseAreIgnored() {
        task.mUserId = 10
        assertNull(api.target(caption))
        task.mUserId = 0
        task.display = 1
        assertNull(api.target(caption))
        task.display = 0
        caption.mini = false
        assertNull(api.target(caption))
        caption.mini = true
        assertTrue(toggle())
        caption.mTask = Task()
        land()
        assertNull(controller.committed)
        assertFalse(resize.busy())
        assertNull(api.frame(target))
    }

    @Test fun shrinkFailureKeepsBaselineAndReleaseCancelsPolling() {
        assertTrue(toggle())
        land()
        assertTrue(toggle())
        animator.mTaskIdToReboundSet.clear()
        loop.idleFor(35, MILLISECONDS)
        assertTrue(resize.enlarged(target, frame()))
        assertTrue(toggle())
        assertEquals(100, animator.requested.width())
        resize.forget(task)
        assertFalse(resize.busy())
        land()
        assertEquals(135, controller.committed!!.width())
    }
}
