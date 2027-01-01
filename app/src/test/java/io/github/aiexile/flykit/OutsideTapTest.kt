package io.github.aiexile.flykit

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.content.Intent
import android.graphics.Insets
import android.graphics.Rect
import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import android.view.MotionEvent.*
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowMetrics
import android.view.inspector.WindowInspector
import com.android.systemui.shared.system.InputMonitorCompat
import com.oplus.flexibletask.utils.FlexibleUtils
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE, qualifiers = "w400dp-h800dp-mdpi")
class OutsideTapTest {
    private val bounds = Rect(100, 200, 300, 600)
    private var closes = 0
    private lateinit var view: OutsideTapView
    private lateinit var wm: WindowManager
    private lateinit var monitor: OutsideDoubleTap

    private fun attach(double: Boolean = false) {
        val app = RuntimeEnvironment.getApplication()
        if (double) {
            monitor = OutsideDoubleTap(app, javaClass.classLoader, listOf(bounds)) { closes++ }
            assertNull(currentView())
            return
        }
        wm = app.getSystemService(WindowManager::class.java)!!
        view = OutsideTapView(app, listOf(bounds)) { closes++ }
        val params = OutsideTapView.params()
        assertTrue("ColorOS skips zero-alpha input windows", params.alpha > 0f)
        assertEquals(0, params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        wm.addView(view, params)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(view.isAttachedToWindow)
        assertEquals(400, view.width)
    }

    @After fun detach() {
        if (::monitor.isInitialized) monitor.close()
        if (::wm.isInitialized && view.parent != null) wm.removeViewImmediate(view)
        FlexibleUtils.requests.clear()
        FlexibleUtils.state = FlexibleUtils.FLEXIBLE_DEFAULT_STATE
    }

    private fun send(action: Int, down: Long, time: Long = down, x: Float = 40f, fingers: Int = 1) {
        val properties = Array(fingers) { PointerProperties().apply { id = it; toolType = TOOL_TYPE_FINGER } }
        val coords = Array(fingers) { PointerCoords().apply { this.x = x; y = 300f + it * 20f } }
        val event = MotionEvent.obtain(down, time, action, fingers, properties, coords,
            0, 0, 1f, 1f, 1, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        try {
            val input = InputMonitorCompat.active
            if (input != null) input.receiver.listener.onInputEvent(event)
            else assertTrue("Single-tap mode must consume outside touches", view.dispatchTouchEvent(event))
        } finally {
            event.recycle()
        }
    }

    private fun tap(time: Long, x: Float = 40f) {
        send(ACTION_DOWN, time, x = x)
        send(ACTION_UP, time, time + 40, x)
    }

    @Test fun excludesAllWindowsSystemBarsAndKeyboardInLocalCoordinates() {
        val region = OutsideTap.outsideRegion(400, 800, 10, 20, Insets.of(0, 30, 0, 200),
            listOf(bounds, Rect(350, 100, 400, 200)), 1f)
        assertTrue(region.contains(89, 180))
        assertFalse(region.contains(90, 180))
        assertFalse(region.contains(289, 579))
        assertFalse(region.contains(290, 579))
        assertTrue(region.contains(310, 579))
        assertFalse(region.contains(190, 170))
        assertTrue(region.contains(190, 160))
        assertFalse(region.contains(340, 80))
        assertFalse(region.contains(50, 29))
        assertTrue(region.contains(50, 30))
        assertFalse(region.contains(50, 600))
    }

    @Test fun singleClosesOnUpOnlyAndBoundsMoveWithTask() {
        attach()
        send(ACTION_DOWN, 100)
        assertEquals(0, closes)
        send(ACTION_UP, 100, 150)
        assertEquals(1, closes)
        tap(300, 160f)
        assertEquals(1, closes)
        view.update(listOf(Rect(10, 100, 100, 500)))
        tap(500)
        assertEquals(1, closes)
        tap(700, 160f)
        assertEquals(2, closes)
    }

    @Test fun doublePassesFirstTapClaimsSecondDownAndWaitsForRelease() {
        attach(double = true)
        val input = requireNotNull(InputMonitorCompat.active)
        assertEquals(0, input.displayId)
        tap(100)
        assertEquals(0, input.mInputMonitor.claims)
        send(ACTION_DOWN, 230, x = 44f)
        assertEquals(1, input.mInputMonitor.claims)
        assertEquals(0, closes)
        send(ACTION_UP, 230, 280, 44f)
        assertEquals(1, closes)
    }

    @Test fun landscapeTypingNeverClaimsAndBreaksThePendingDoubleTap() {
        val screen = Rect(0, 0, 800, 400)
        var ime = false
        monitor = OutsideDoubleTap(RuntimeEnvironment.getApplication(), javaClass.classLoader, listOf(bounds), {
            val insets = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, if (ime) 32 else 0))
                .setVisible(WindowInsets.Type.ime(), ime).build()
            WindowMetrics(screen, insets, 1f)
        }) { closes++ }
        val input = requireNotNull(InputMonitorCompat.active)
        tap(100)
        ime = true
        tap(160)
        tap(220)
        ime = false
        tap(280)
        assertEquals(0, input.mInputMonitor.claims)
        assertEquals(0, closes)
        tap(360)
        assertEquals(1, input.mInputMonitor.claims)
        assertEquals(1, closes)
    }

    @Test fun floatingImeWithZeroInsetsIsProtectedButDockedPortraitKeepsOutsideTaps() {
        var bottom = 0
        monitor = OutsideDoubleTap(RuntimeEnvironment.getApplication(), javaClass.classLoader, listOf(bounds), {
            val insets = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, bottom))
                .setVisible(WindowInsets.Type.ime(), true).build()
            WindowMetrics(Rect(0, 0, 400, 800), insets, 1f)
        }) { closes++ }
        val input = requireNotNull(InputMonitorCompat.active)
        tap(100)
        tap(180)
        assertEquals(0, input.mInputMonitor.claims)
        assertEquals(0, closes)
        bottom = 260
        tap(260)
        tap(340)
        assertEquals(1, input.mInputMonitor.claims)
        assertEquals(1, closes)
    }

    @Test fun unrelatedTapsNeverCombine() {
        attach(double = true)
        tap(100)
        tap(150L + ViewConfiguration.getDoubleTapTimeout())
        tap(550, 360f)
        send(ACTION_OUTSIDE, 620)
        tap(700, 360f)
        monitor.update(listOf(Rect(105, 200, 305, 600)))
        tap(800, 360f)
        assertEquals(0, closes)
        assertEquals(0, InputMonitorCompat.active!!.mInputMonitor.claims)
    }

    @Test fun doublePassesDragsLongPressesAndTouchesInTheWindow() {
        attach(double = true)
        send(ACTION_DOWN, 100)
        send(ACTION_MOVE, 100, 150, 76f)
        send(ACTION_UP, 100, 200)
        send(ACTION_DOWN, 300)
        send(ACTION_UP, 300, 300L + ViewConfiguration.getLongPressTimeout())
        tap(1000)
        tap(1100, 160f)
        tap(1200, 160f)
        tap(1300)
        assertEquals(0, InputMonitorCompat.active!!.mInputMonitor.claims)
        assertEquals(0, closes)
        send(ACTION_DOWN, 1400)
        send(ACTION_MOVE, 1400, 1420, 76f)
        send(ACTION_UP, 1400, 1440)
        assertEquals(1, InputMonitorCompat.active!!.mInputMonitor.claims)
        assertEquals(0, closes)
    }

    @Test fun longPressSwipeCancelAndMultiTouchAreConsumedWithoutClosing() {
        attach()
        send(ACTION_DOWN, 100)
        send(ACTION_UP, 100, 100L + ViewConfiguration.getLongPressTimeout())
        send(ACTION_DOWN, 1100)
        send(ACTION_MOVE, 1100, 1120, 95f)
        send(ACTION_UP, 1100, 1140)
        send(ACTION_DOWN, 1300)
        send(ACTION_CANCEL, 1300, 1340)
        send(ACTION_DOWN, 1500)
        send(ACTION_POINTER_DOWN or (1 shl ACTION_POINTER_INDEX_SHIFT), 1500, 1520, fingers = 2)
        send(ACTION_UP, 1500, 1550)
        assertEquals(0, closes)
    }

    private class Owner(@JvmField val mContext: Context)

    private fun task(id: Int) = RunningTaskInfo().apply {
        taskId = id
        javaClass.getField("isVisible").setBoolean(this, true)
        javaClass.getField("isFocused").setBoolean(this, true)
        javaClass.getField("userId").setInt(this, 0)
        javaClass.getField("displayId").setInt(this, 0)
    }

    private fun currentView(): OutsideTapView? {
        shadowOf(Looper.getMainLooper()).idle()
        return WindowInspector.getGlobalWindowViews().filterIsInstance<OutsideTapView>().singleOrNull()
    }

    @Test fun modeAndFocusChangesDiscardPendingTapsAndOnlyCloseCurrentTask() {
        val app = RuntimeEnvironment.getApplication()
        val owner = Owner(app)
        val prefs = app.getSharedPreferences("window", Context.MODE_PRIVATE)
        val control = OutsideDismiss(Owner::class.java, javaClass.classLoader, prefs)
        val a = task(12)
        val b = task(24)
        control.update(owner, a, false)
        assertNull(currentView())
        prefs.edit().putInt(OutsideDismiss.KEY, 2).apply()
        assertNull(currentView())
        val old = requireNotNull(InputMonitorCompat.active)
        tap(100)
        control.update(owner, a, true)
        assertTrue(old.receiver.disposed)
        control.update(owner, b, false)
        assertNull(currentView())
        tap(200)
        assertTrue(FlexibleUtils.requests.isEmpty())
        tap(300)
        assertNull(currentView())
        assertEquals(listOf(24 to 2003), FlexibleUtils.requests)
        assertNull(InputMonitorCompat.active)
    }

    @Test fun doubleKeepsVisibleTaskAfterFirstDownTransfersFocus() {
        val app = RuntimeEnvironment.getApplication()
        val owner = Owner(app)
        val prefs = app.getSharedPreferences("window", Context.MODE_PRIVATE)
        prefs.edit().putInt(OutsideDismiss.KEY, 2).apply()
        val control = OutsideDismiss(Owner::class.java, javaClass.classLoader, prefs)
        val task = task(17)
        control.update(owner, task, false)
        assertNull(currentView())
        val input = requireNotNull(InputMonitorCompat.active)
        send(ACTION_DOWN, 100)
        task.javaClass.getField("isFocused").setBoolean(task, false)
        control.update(owner, task, false)
        assertSame(input, InputMonitorCompat.active)
        send(ACTION_UP, 100, 150)
        tap(220)
        assertNull(currentView())
        assertEquals(listOf(17 to 2003), FlexibleUtils.requests)
        assertNull(InputMonitorCompat.active)
    }

    @Test fun doubleStopsOnMinimizeModeChangeAndScreenOff() {
        val app = RuntimeEnvironment.getApplication()
        val owner = Owner(app)
        val prefs = app.getSharedPreferences("window", Context.MODE_PRIVATE)
        prefs.edit().putInt(OutsideDismiss.KEY, 2).apply()
        val control = OutsideDismiss(Owner::class.java, javaClass.classLoader, prefs)
        val task = task(11)
        control.update(owner, task, false)
        tap(100)
        FlexibleUtils.state = 2
        control.update(owner, task, false)
        assertNull(InputMonitorCompat.active)
        FlexibleUtils.state = 1
        control.update(owner, task, false)
        prefs.edit().putInt(OutsideDismiss.KEY, 1).apply()
        assertNotNull(currentView())
        assertNull(InputMonitorCompat.active)
        prefs.edit().putInt(OutsideDismiss.KEY, 2).apply()
        assertNull(currentView())
        assertNotNull(InputMonitorCompat.active)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        assertNull(currentView())
        assertNull(InputMonitorCompat.active)
        assertTrue(FlexibleUtils.requests.isEmpty())
    }

    @Test fun miniWindowSettingOffAndScreenOffLeaveNoInputWindow() {
        val app = RuntimeEnvironment.getApplication()
        val owner = Owner(app)
        val prefs = app.getSharedPreferences("window", Context.MODE_PRIVATE)
        prefs.edit().putInt(OutsideDismiss.KEY, 1).apply()
        val control = OutsideDismiss(Owner::class.java, javaClass.classLoader, prefs)
        val task = task(7)
        FlexibleUtils.state = 2
        control.update(owner, task, false)
        assertNull(currentView())
        FlexibleUtils.state = 1
        control.update(owner, task, false)
        assertNotNull(currentView())
        prefs.edit().putInt(OutsideDismiss.KEY, 0).apply()
        assertNull(currentView())
        prefs.edit().putInt(OutsideDismiss.KEY, 1).apply()
        assertNotNull(currentView())
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        assertNull(currentView())
    }
}
