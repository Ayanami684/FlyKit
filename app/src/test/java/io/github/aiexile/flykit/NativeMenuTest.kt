package io.github.aiexile.flykit

import android.app.Application
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager.LayoutParams
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.descendants
import androidx.recyclerview.widget.RecyclerView
import java.time.Duration
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE, qualifiers = "w360dp-h800dp-xxhdpi")
class NativeMenuTest {
    private lateinit var app: Application
    private lateinit var zoom: Zoom
    private lateinit var snapshot: Zoom.Config
    private lateinit var panel: MoreMenuContent
    private val actions = mutableListOf<String?>()
    private val anchor = MenuAnchor(548f, 2156f, 132f)

    @Before fun createMenu() {
        app = RuntimeEnvironment.getApplication()
        zoom = Zoom(app, javaClass.classLoader) {}
        val tools = SidebarTool.entries.map { Zoom.Item(it.id, it.title, null) }
        val apps = List(80) { Zoom.Item("demo.$it", "App $it", null) }
        val bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        val page = MenuCache.Page(tools, apps, (tools + apps).associate { it.id to bitmap })
        MenuCache::class.java.getDeclaredField("page").apply {
            isAccessible = true
            set(zoom.menuCache, page)
        }
        val shot = Zoom.Entry(tools.first().id, "截屏", bitmap)
        val more = Zoom.Entry(BuildConfig.APPLICATION_ID, "更多", bitmap)
        snapshot = Zoom.Config(2, listOf(shot, more), emptySet(), false, false, WheelStyle.FLUID, shot.pkg)
        zoom.config = snapshot
        panel = MoreMenuContent(app, zoom, snapshot) { actions.add(it) }
        layout()
    }

    @After fun cleanUp() {
        if (::panel.isInitialized) panel.dispose()
        if (::zoom.isInitialized) zoom.worker.looper.quitSafely()
    }

    private fun layout(height: Int = 578) {
        val w = app.dp(316)
        val h = app.dp(height)
        panel.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        panel.layout(0, 0, w, h)
    }

    private fun button(text: String) = panel.descendants.filterIsInstance<TextView>().first { it.text == text }
    private fun tile(label: String) = panel.descendants.filterIsInstance<MenuTile>().first { it.contentDescription == label }
    private fun grid() = panel.descendants.filterIsInstance<RecyclerView>().single()

    @Test fun gridAndSearch() {
        assertTrue(panel.descendants.none { it is EditText })
        assertEquals(tile("截屏").top, tile("区域录制").top)
        assertTrue(tile("小布识屏").top > tile("截屏").top)
        panel.draw(Canvas(Bitmap.createBitmap(panel.width, panel.height, Bitmap.Config.ARGB_8888)))
        tile("展开").performClick()
        layout()
        tile("收起").performClick()
        layout()
        (button("搜索工具或应用").parent as View).performClick()
        val field = panel.descendants.filterIsInstance<EditText>().single()
        field.setText("截屏")
        layout(210)
        assertEquals(3, grid().adapter!!.itemCount)
        field.setText("no such app")
        layout()
        assertNotNull(button("没有匹配的工具或应用"))
        panel.back()
        layout()
        assertTrue(actions.isEmpty())
        tile("展开")
        button("FlyKit 设置  ›").performClick()
        assertEquals(listOf(Zoom.OPEN_SETTINGS), actions)
    }

    @Test fun doneWithoutChangesKeepsSearchAndMenuOpen() {
        (button("搜索工具或应用").parent as View).performClick()
        panel.descendants.filterIsInstance<EditText>().single().setText("App 72")
        button("编辑").performClick()
        layout()
        assertEquals(View.GONE, button("FlyKit 设置  ›").visibility)
        button("完成").performClick()
        layout()
        assertEquals(View.VISIBLE, button("FlyKit 设置  ›").visibility)
        assertTrue(actions.isEmpty())
        tile("App 72").performClick()
        assertEquals(listOf("demo.72"), actions)
    }

    private fun registerSelectionProvider() {
        val provider = ConfigProvider()
        val authority = ConfigProvider.URI.authority!!
        provider.attachInfo(object : ContextWrapper(app) {
            override fun enforceCallingPermission(permission: String, message: String?) {
                assertEquals("android.permission.INTERNAL_SYSTEM_WINDOW", permission)
            }
        }, ProviderInfo().apply { this.authority = authority })
        shadowOf(provider).setCallingPackage(Zoom.HOST)
        ShadowContentResolver.registerProviderInternal(authority, provider)
    }

    private fun installScreenshotTool() {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = "com.oplus.screenshot"
            applicationInfo = ApplicationInfo().apply { packageName = "com.oplus.screenshot"; enabled = true }
        })
    }

    @Test fun coldStartRecoversAfterProviderAndShortcutsBecomeAvailableWithoutTouch() {
        val worker = shadowOf(zoom.worker.looper)
        zoom.config = null
        zoom.refresh()
        worker.idle()
        assertNull(zoom.config)
        registerSelectionProvider()
        val store = app.getSharedPreferences(ConfigProvider.STORE, 0)
        EdgeSettings(enabled = true, apps = listOf(SidebarTool.SHOT.id)).writeTo(store)
        worker.idleFor(Duration.ofSeconds(1))
        assertNull(zoom.config)
        installScreenshotTool()
        worker.idleFor(Duration.ofSeconds(3))
        assertEquals(SidebarTool.SHOT.id, zoom.config?.stored)
        val loaded = zoom.config
        worker.idleFor(Duration.ofSeconds(30))
        assertSame(loaded, zoom.config)
    }

    @Test fun disablingWheelCancelsPendingStartupRetry() {
        registerSelectionProvider()
        val store = app.getSharedPreferences(ConfigProvider.STORE, 0)
        val enabled = EdgeSettings(enabled = true, apps = listOf(SidebarTool.SHOT.id))
        val worker = shadowOf(zoom.worker.looper)
        enabled.writeTo(store)
        zoom.refresh()
        worker.idle()
        assertNull(zoom.config)
        enabled.copy(enabled = false).writeTo(store)
        zoom.refresh()
        worker.idle()
        installScreenshotTool()
        enabled.writeTo(store)
        worker.idleFor(Duration.ofSeconds(30))
        assertNull(zoom.config)
        zoom.refresh()
        worker.idle()
        assertEquals(SidebarTool.SHOT.id, zoom.config?.stored)
    }

    @Test fun saveReloadsWheelWithoutDismissingMenuAndSupportsSecondEdit() {
        registerSelectionProvider()
        installScreenshotTool()
        val store = app.getSharedPreferences(ConfigProvider.STORE, 0)
        val defaults = EdgeSettings.read(store, app.packageName)
        assertFalse(defaults.closeOnRelease)
        assertEquals(WheelStyle.FLUID, defaults.wheelStyle)
        defaults.copy(enabled = true, apps = listOf(snapshot.stored), closeOnRelease = true,
            wheelStyle = WheelStyle.FLYME).writeTo(store)
        assertEquals(WheelStyle.FLYME, EdgeSettings.read(store, app.packageName).wheelStyle)
        assertTrue(EdgeSettings.read(store, app.packageName).closeOnRelease)
        var invalidated = false
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { invalidated = true }
        }
        app.contentResolver.registerContentObserver(ConfigProvider.URI, false, observer)
        fun save() {
            button("完成").performClick()
            shadowOf(zoom.worker.looper).idle()
            shadowOf(Looper.getMainLooper()).idle()
            layout()
            assertFalse(invalidated)
            assertTrue(actions.isEmpty())
            assertTrue(button("编辑").isEnabled)
        }
        try {
            button("编辑").performClick()
            layout()
            tile("添加区域截屏").performClick()
            save()
            assertEquals("${SidebarTool.SHOT.id},${SidebarTool.AREA_SHOT.id}", store.getString("apps", null))
            button("编辑").performClick()
            layout()
            button("轮盘 2/6")
            tile("移除截屏").performClick()
            save()
            assertEquals(SidebarTool.AREA_SHOT.id, zoom.config.stored)
            assertTrue(zoom.config.closeOnRelease)
            assertEquals(WheelStyle.FLYME, zoom.config.wheelStyle)
            assertEquals(zoom.config.stored, store.getString("apps", null))
            button("FlyKit 设置  ›").performClick()
            assertEquals(listOf(Zoom.OPEN_SETTINGS), actions)
        } finally {
            app.contentResolver.unregisterContentObserver(observer)
        }
    }

    @Test fun editDoesNotCommitEmptyOrCancelledDraft() {
        button("编辑").performClick()
        layout()
        button("轮盘 1/6")
        tile("移除截屏").performClick()
        layout()
        assertFalse(button("完成").isEnabled)
        tile("添加区域截屏").performClick()
        layout()
        assertTrue(button("完成").isEnabled)
        button("取消").performClick()
        layout()
        button("编辑").performClick()
        layout()
        tile("移除截屏")
        panel.back()
        layout()
        assertTrue(actions.isEmpty())
        tile("截屏").performClick()
        assertEquals(listOf(SidebarTool.SHOT.id), actions)
    }

    @Test @Config(qualifiers = "w360dp-h800dp-night-xxhdpi")
    fun recycledRowsSelectTheVisibleApp() {
        val grid = grid()
        grid.scrollToPosition(grid.adapter!!.itemCount - 1)
        layout()
        tile("App 79").performClick()
        assertEquals(listOf("demo.79"), actions)
    }

    @Test fun nativeWindowCanOpenAndDismiss() {
        val window = MenuWindow(app, zoom, snapshot, anchor) { actions.add(it) }
        try {
            window.open {}
            assertTrue(window.isShowing)
            assertEquals(StripView.PANEL, window.window!!.attributes.type)
            window.cancel()
            assertEquals(listOf<String?>(null), actions)
        } finally {
            window.dispose()
        }
        assertFalse(window.isShowing)
    }

    @Test fun attachedDialogSearchSelectsApp() {
        val dialog = MenuWindow(app, zoom, snapshot, anchor) { actions.add(it) }
        try {
            dialog.open {}
            val window = dialog.window!!
            val main = shadowOf(Looper.getMainLooper())
            main.idle()
            assertEquals(0, window.attributes.windowAnimations)
            assertTrue(window.attributes.fitInsetsTypes and WindowInsets.Type.ime() != 0)
            val root = (window.decorView as ViewGroup).descendants.filterIsInstance<MoreMenuContent>().single()
            assertTrue(root.width > 0 && root.height > 0)
            assertEquals(app.dp(578), root.height)
            val search = root.descendants.filterIsInstance<TextView>().first { it.text == "搜索工具或应用" }
            (search.parent as View).performClick()
            val editor = root.descendants.filterIsInstance<EditText>().single()
            editor.setText("app 72")
            main.idle()
            root.descendants.filterIsInstance<MenuTile>().single().performClick()
            main.idleFor(Duration.ofMillis(350))
            assertEquals(listOf("demo.72"), actions)
        } finally {
            dialog.dispose()
        }
    }

    private fun advanceFrames(count: Int) {
        val main = shadowOf(Looper.getMainLooper())
        repeat(count) { main.idleFor(Duration.ofMillis(16)) }
    }

    @Test fun classicReleaseCompletesTheSpinWithoutTheFluidPullback() {
        ShadowChoreographer.setPaused(true)
        val config = Zoom.Config(2, snapshot.apps, emptySet(), false, false, WheelStyle.FLYME, snapshot.stored)
        val swipe = Swipe.begin(350f, 790f, 360f, 800f, Swipe.BOTH, 48f)
        val wheel = StripView(app, config, swipe, 280f, 720f, 3f, GestureTrace(0))
        try {
            wheel.show()
            advanceFrames(4)
            wheel.dismiss()
            advanceFrames(12)
            assertTrue(wheel.isAttachedToWindow)
            assertEquals(1f, wheel.alpha, .001f)
            advanceFrames(24)
            assertFalse(wheel.isAttachedToWindow)
        } finally {
            wheel.close()
        }
    }

    @Test fun fluidSelectionKeepsItsVelocityAcrossRetargetingAndSettlesAtTheOriginalSlot() {
        val arc = Swipe.Arc(360f, 800f, true, 2)
        val renderer = WheelRenderer(arc, WheelStyle.FLUID, snapshot.apps.map { it.icon }, 1f, 50f, 750f)
        fun pose(time: Float): MenuAnchor {
            renderer.frame(time, Float.POSITIVE_INFINITY)
            return renderer.anchor(0, 0, 0)
        }
        val idle = pose(400f)
        renderer.point(arc.x(0), arc.y(0), 0, 400f)
        val lifted = pose(430f)
        assertTrue(lifted.diameter > idle.diameter)
        renderer.point(arc.x(1), arc.y(1), 1, 430f)
        assertEquals(lifted, pose(430f))
        assertTrue(pose(435f).diameter > lifted.diameter)
        renderer.rest(465f)
        assertFalse(renderer.frame(700f, Float.POSITIVE_INFINITY))
        assertEquals(idle, pose(700f))
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun fluidSelectionDrawsOnlyCircularRingsWhileCrossingBetweenIcons() {
        val arc = Swipe.Arc(360f, 300f, false, 5)
        val density = 3f
        val icon = snapshot.apps.first().icon.apply { eraseColor(Color.BLACK) }
        val renderer = WheelRenderer(arc, WheelStyle.FLUID, List(arc.count) { icon }, density, 315f, 245f)
        val frame = Bitmap.createBitmap(1080, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(frame).apply { scale(density, density) }
        fun render(t: Float) {
            renderer.frame(t, Float.POSITIVE_INFINITY)
            frame.eraseColor(Color.BLACK)
            renderer.draw(canvas, 1f)
        }
        fun brightness(x: Float, y: Float) = Color.red(frame.getPixel(x.toInt(), y.toInt()))
        fun checkRing(index: Int, focus: Float) {
            val slot = renderer.anchor(index, 0, 0)
            val radius = slot.diameter / 2
            val stroke = radius * arc.ring / arc.iconRadius
            for (degrees in 0 until 360 step 15) {
                val angle = Math.toRadians(degrees.toDouble())
                fun redAt(r: Float) = brightness(slot.x + r * kotlin.math.cos(angle).toFloat(),
                    slot.y + r * kotlin.math.sin(angle).toFloat())
                assertTrue(redAt(radius + stroke * focus / 2) in 110..122)
                // The soft shadow can contribute a few levels on black.
                assertTrue(redAt(radius + stroke + 2) <= 4)
            }
        }
        renderer.point(arc.x(2), arc.y(2), 2, 0f)
        render(500f)
        checkRing(2, 1f)
        renderer.point(arc.x(3), arc.y(3), 3, 500f)
        render(535f)
        checkRing(2, .5f)
        checkRing(3, .5f)
        val a = renderer.anchor(2, 0, 0)
        val b = renderer.anchor(3, 0, 0)
        assertTrue(brightness((a.x + b.x) / 2, (a.y + b.y) / 2) <= 4)
        render(750f)
        checkRing(3, 1f)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun holdingCanFoldAndReopenRepeatedlyIncludingBatchedInputAndRelease() {
        ShadowChoreographer.setPaused(true)
        snapshot.apps.first().icon.eraseColor(Color.WHITE)
        for (left in listOf(true, false)) {
            val x0 = if (left) 10f else 350f
            val swipe = Swipe.begin(x0, 790f, 360f, 800f, Swipe.BOTH, 48f)
            val arc = Swipe.Arc(swipe, snapshot.apps.size)
            val wheel = StripView(app, snapshot, swipe, arc.x(0), arc.y(0), 1f, GestureTrace(0))
            val down = SystemClock.uptimeMillis()
            val frame = Bitmap.createBitmap(360, 800, Bitmap.Config.ARGB_8888)
            fun visible(): Boolean {
                frame.eraseColor(Color.TRANSPARENT)
                wheel.draw(Canvas(frame))
                return Color.alpha(frame.getPixel(180, 200)) > 0
            }
            fun move(x: Float, y: Float, batch: Boolean = false, allow: Boolean = true,
                     action: Int = MotionEvent.ACTION_MOVE): Boolean {
                val now = SystemClock.uptimeMillis()
                val event = if (batch) MotionEvent.obtain(down, now - 2, action, x0, 790f, 0).apply {
                    addBatch(now, x, y, 1f, 1f, 0)
                } else MotionEvent.obtain(down, now, action, x, y, 0)
                try {
                    val changed = wheel.trackCorner(event) { allow }
                    wheel.update(x, y, now)
                    return changed
                } finally {
                    event.recycle()
                }
            }
            try {
                wheel.show()
                advanceFrames(25)
                assertTrue(visible())
                repeat(3) { i ->
                    assertTrue(move(x0, 790f))
                    assertEquals(-1, wheel.selected)
                    assertFalse(wheel.waitForTap { fail() })
                    advanceFrames(if (i == 1) 2 else 11)
                    assertEquals(i == 1, visible())
                    assertFalse(move(if (left) 41f else 319f, 759f))
                    assertTrue(move(arc.x(i % 2), arc.y(i % 2)))
                    assertEquals(i % 2, wheel.selected)
                    advanceFrames(25)
                    assertTrue(visible())
                    assertTrue(wheel.isAttachedToWindow)
                }
                assertTrue(move(arc.x(1), arc.y(1), batch = true))
                assertEquals(1, wheel.selected)
                assertTrue(move(x0, 790f))
                assertFalse(move(arc.x(0), arc.y(0), allow = false))
                assertFalse(move(arc.x(0), arc.y(0), action = MotionEvent.ACTION_UP))
                assertEquals(-1, wheel.selected)
                assertFalse(wheel.waitForTap { fail() })
                wheel.dismiss()
                advanceFrames(15)
                assertFalse(wheel.isAttachedToWindow)
            } finally {
                wheel.close()
            }
        }
    }

    @Test fun releaseAfterReopeningUsesTheFinalSlotOrTheEmptyReleaseSetting() {
        ShadowChoreographer.setPaused(true)
        val d = 3.5f
        val swipe = Swipe.begin(1160 / d, 2620 / d, 1216 / d, 2640 / d, Swipe.BOTH, 49f)
        val arc = Swipe.Arc(swipe, snapshot.apps.size)
        for (close in listOf(true, false)) for (target in listOf(-1, 1)) {
            val cfg = Zoom.Config(Swipe.BOTH, snapshot.apps, emptySet(), false, close, WheelStyle.FLUID, snapshot.stored)
            val down = SystemClock.uptimeMillis()
            val wheel = StripView(app, cfg, swipe, 946 / d, 2360 / d, d, GestureTrace(down))
            fun drag(x: Float, y: Float, action: Int = MotionEvent.ACTION_MOVE) {
                advanceFrames(1)
                val now = SystemClock.uptimeMillis()
                val event = MotionEvent.obtain(down, now, action, x * d, y * d, 0)
                try {
                    wheel.trackCorner(event) { true }
                    wheel.update(x, y, now)
                } finally {
                    event.recycle()
                }
            }
            try {
                wheel.show()
                drag(arc.x(0), arc.y(0))
                assertEquals(0, wheel.selected)
                drag(1160 / d, 2620 / d)
                advanceFrames(12)
                assertEquals(-1, wheel.selected)
                drag(946 / d, 2360 / d)
                val x = if (target < 0) 946 / d else arc.x(target)
                val y = if (target < 0) 2360 / d else arc.y(target)
                drag(x, y)
                drag(x, y, MotionEvent.ACTION_UP)
                assertEquals(target, wheel.selected)
                assertEquals(target < 0 && !close, wheel.waitForTap { fail() })
            } finally {
                wheel.close()
            }
        }
    }

    @Test fun fluidMenuClosesBeforeTheButtonReturns() {
        ShadowChoreographer.setPaused(true)
        val dialog = MenuWindow(app, zoom, snapshot, anchor) { actions.add(it) }
        try {
            dialog.open {}
            advanceFrames(26)
            val card = dialog.window!!.decorView as ViewGroup
            val content = card.descendants.filterIsInstance<MoreMenuContent>().single()
            val button = content.getChildAt(0) as ImageView
            assertEquals(0f, button.alpha, .001f)
            dialog.cancel()
            var alpha = card.alpha
            repeat(11) {
                advanceFrames(1)
                assertTrue(card.alpha <= alpha)
                assertEquals(0f, button.alpha, .001f)
                assertTrue(minOf(card.width, card.height) * card.scaleX > anchor.diameter)
                alpha = card.alpha
            }
            assertEquals(0f, alpha, .001f)
            assertEquals(listOf<String?>(null), actions)
        } finally {
            dialog.dispose()
        }
    }

    @Test fun editTransitionCanReverseWithoutMovingTheSearchRowAbruptly() {
        ShadowChoreographer.setPaused(true)
        val dialog = MenuWindow(app, zoom, snapshot, anchor) { actions.add(it) }
        try {
            dialog.open {}
            advanceFrames(25)
            val card = dialog.window!!.decorView as ViewGroup
            fun label(text: String) = card.descendants.filterIsInstance<TextView>().first { it.text == text }
            val search = label("搜索工具或应用").parent as View
            val initial = search.y
            label("编辑").performClick()
            advanceFrames(4)
            val moving = search.y
            assertTrue(moving > initial && moving < search.top)
            label("取消").performClick()
            assertEquals(moving, search.y, .01f)
            advanceFrames(18)
            assertEquals(initial, search.y, .01f)
            assertEquals(1f, label("FlyKit 设置  ›").alpha, .01f)
            assertTrue(actions.isEmpty())
        } finally {
            dialog.dispose()
        }
    }

    @Test fun onlyEmptyReleasesWithTheSwitchOffEnableTapSelection() {
        val swipe = Swipe.begin(10f, 790f, 360f, 800f, Swipe.BOTH, 48f)
        val arc = Swipe.Arc(swipe, snapshot.apps.size)
        for (close in listOf(false, true)) {
            val config = Zoom.Config(2, snapshot.apps, emptySet(), false, close, snapshot.wheelStyle, snapshot.stored)
            val wheel = StripView(app, config, swipe, 80f, 720f, 3f, GestureTrace(0))
            try {
                wheel.show()
                for (index in config.apps.indices) {
                    wheel.update(arc.x(index), arc.y(index))
                    assertFalse(wheel.waitForTap { fail() })
                    assertEquals(index, wheel.selected)
                }
                wheel.update(80f, 720f)
                assertEquals(-1, wheel.selected)
                assertEquals(!close, wheel.waitForTap { fail() })
                val flags = (wheel.layoutParams as LayoutParams).flags
                assertEquals(close, flags and LayoutParams.FLAG_NOT_TOUCHABLE != 0)
                assertEquals(close, flags and LayoutParams.FLAG_NOT_FOCUSABLE != 0)
            } finally {
                wheel.close()
            }
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun wheelRetractsWhileVisibleAndFinishesOnceAfterRemoval() {
        ShadowChoreographer.setPaused(true)
        snapshot.apps.first().icon.eraseColor(Color.WHITE)
        for (left in listOf(true, false)) {
            val swipe = Swipe.begin(if (left) 10f else 350f, 790f, 360f, 800f, Swipe.BOTH, 48f)
            val arc = Swipe.Arc(swipe, snapshot.apps.size)
            val wheel = StripView(app, snapshot, swipe, arc.x(0), arc.y(0), 1f, GestureTrace(0))
            val frame = Bitmap.createBitmap(360, 800, Bitmap.Config.ARGB_8888)
            val cornerX = if (left) 0f else arc.width
            fun iconAt(radius: Float): Boolean {
                val x = cornerX + (arc.x(0) - cornerX) * radius / arc.radius
                val y = arc.height + (arc.y(0) - arc.height) * radius / arc.radius
                return Color.red(frame.getPixel(x.toInt(), y.toInt())) > 128
            }
            var closed = 0
            try {
                wheel.show()
                advanceFrames(25)
                wheel.draw(Canvas(frame))
                assertTrue(iconAt(arc.radius + 14))
                assertFalse(iconAt(arc.radius - 28))
                wheel.dismiss {
                    assertFalse(wheel.isAttachedToWindow)
                    closed++
                }
                advanceFrames(5)
                assertEquals(0, closed)
                assertTrue(wheel.alpha > 0f && wheel.alpha < 1f)
                frame.eraseColor(Color.TRANSPARENT)
                wheel.draw(Canvas(frame))
                assertFalse(iconAt(arc.radius + 14))
                assertTrue(iconAt(arc.radius - 28))
                advanceFrames(7)
                assertEquals(1, closed)
                advanceFrames(6)
                assertEquals(1, closed)
            } finally {
                wheel.close()
            }
        }
    }

    @Test fun reversingDuringEntranceClosesWithoutWaitingForFullExpansion() {
        ShadowChoreographer.setPaused(true)
        val swipe = Swipe.begin(350f, 790f, 360f, 800f, Swipe.BOTH, 48f)
        val wheel = StripView(app, snapshot, swipe, 280f, 720f, 3f, GestureTrace(0))
        try {
            wheel.show()
            advanceFrames(4)
            wheel.dismiss()
            advanceFrames(4)
            assertTrue(wheel.alpha > 0f && wheel.alpha < 1f)
            advanceFrames(8)
            assertFalse(wheel.isAttachedToWindow)
        } finally {
            wheel.close()
        }
    }

    @Test fun tappedWheelStopsInputWithoutDroppingFocusAndFadesUnderMenu() {
        ShadowChoreographer.setPaused(true)
        val swipe = Swipe.begin(350f, 790f, 360f, 800f, Swipe.BOTH, 48f)
        val wheel = StripView(app, snapshot, swipe, 310f, 640f, 3f, GestureTrace(0))
        try {
            wheel.show()
            advanceFrames(25)
            wheel.waitForTap { fail("Wheel selection already handled") }
            advanceFrames(2)
            wheel.releaseForMenu(snapshot.apps.lastIndex)
            val flags = (wheel.layoutParams as LayoutParams).flags
            assertTrue(flags and LayoutParams.FLAG_NOT_TOUCHABLE != 0)
            assertEquals(0, flags and LayoutParams.FLAG_NOT_FOCUSABLE)
            wheel.closeForMenu(true)
            advanceFrames(4)
            assertTrue(wheel.alpha > 0f && wheel.alpha < 1f)
            advanceFrames(7)
            assertFalse(wheel.isAttachedToWindow)
        } finally {
            wheel.close()
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun quickSelectionCapturesTheVisibleIconAndKeepsItStillUntilHandoff() {
        ShadowChoreographer.setPaused(true)
        snapshot.apps.last().icon.eraseColor(Color.WHITE)
        val swipe = Swipe.begin(350f, 790f, 360f, 800f, Swipe.BOTH, 48f)
        val arc = Swipe.Arc(swipe, snapshot.apps.size)
        val index = snapshot.apps.lastIndex
        val frame = Bitmap.createBitmap(360, 800, Bitmap.Config.ARGB_8888)
        for (style in WheelStyle.entries) {
            val config = Zoom.Config(2, snapshot.apps, emptySet(), false, false, style, snapshot.stored)
            val wheel = StripView(app, config, swipe, arc.x(index), arc.y(index), 1f, GestureTrace(0))
            try {
                wheel.show()
                wheel.translationX = 14f
                wheel.translationY = 9f
                advanceFrames(4)
                frame.eraseColor(Color.TRANSPARENT)
                wheel.draw(Canvas(frame))
                val button = wheel.releaseForMenu(index)
                val x = (button.x - wheel.translationX).toInt()
                val y = (button.y - wheel.translationY).toInt()
                assertTrue("$style still opening at $button", x > arc.x(index) + arc.iconRadius)
                fun checkIcon() {
                    fun hit(i: Int, j: Int) = Color.red(frame.getPixel(i, j)) > 128
                    assertTrue(hit(x, y))
                    val row = (0 until frame.width).filter { hit(it, y) }
                    val col = (0 until frame.height).filter { hit(x, it) }
                    assertEquals(button.x, wheel.translationX + (row.first() + row.last() + 1) / 2f, 1f)
                    assertEquals(button.y, wheel.translationY + (col.first() + col.last() + 1) / 2f, 1f)
                }
                checkIcon()
                advanceFrames(8)
                frame.eraseColor(Color.TRANSPARENT)
                wheel.draw(Canvas(frame))
                checkIcon()
            } finally {
                wheel.close()
            }
        }
    }

    private fun assertCardPosition(card: View, button: MenuAnchor, style: WheelStyle = WheelStyle.FLUID) {
        val location = IntArray(2)
        val local = IntArray(2)
        card.getLocationOnScreen(location)
        card.getLocationInWindow(local)
        val centerX = location[0] - local[0] + card.width / 2f
        val centerY = location[1] - local[1] + card.height / 2f
        val extent = if (style == WheelStyle.FLUID) minOf(card.width, card.height) else maxOf(card.width, card.height)
        val collapsed = button.diameter / extent
        val remaining = (1f - card.scaleX) / (1f - collapsed)
        assertEquals(card.scaleX, card.scaleY, .001f)
        assertEquals(centerX + (button.x - centerX) * remaining, location[0] + card.width * card.scaleX / 2, 1f)
        assertEquals(centerY + (button.y - centerY) * remaining, location[1] + card.height * card.scaleY / 2, 1f)
    }

    @Test @Config(qualifiers = "w800dp-h360dp-land-xxhdpi")
    fun resizedLandscapeMenuRetractsTowardButtonOutsideTheCard() {
        ShadowChoreographer.setPaused(true)
        val arc = Swipe.Arc(800f, 360f, false, 2)
        val button = MenuAnchor(arc.x(1) * 3, arc.y(1) * 3, arc.iconRadius * 6)
        val dialog = MenuWindow(app, zoom, snapshot, button) { actions.add(it) }
        try {
            dialog.open {}
            advanceFrames(25)
            val window = dialog.window!!
            val card = window.decorView
            assertEquals(1f, card.scaleX, .001f)
            assertEquals(0f, card.translationY, .001f)
            // Simulate the reduced dialog bounds while searching with the IME open.
            val height = app.dp(160)
            window.setLayout(card.width, height)
            advanceFrames(3)
            assertEquals(height, card.height)
            val origin = IntArray(2)
            card.getLocationOnScreen(origin)
            dialog.cancel()
            val insets = RomAccess.field(LayoutParams::class.java, Rect::class.java, "surfaceInsets")
                .get(window.attributes) as Rect
            assertTrue(origin[0] + card.width + insets.right >= button.x + button.diameter / 2)
            assertTrue(origin[1] + card.height + insets.bottom >= button.y + button.diameter / 2)
            advanceFrames(7)
            assertCardPosition(card, button)
            advanceFrames(9)
            assertCardPosition(card, button)
            assertEquals(0f, card.alpha, .001f)
            assertEquals(listOf<String?>(null), actions)
        } finally {
            dialog.dispose()
        }
    }

    @Test fun menuUsesActualWheelSlotOnBothSidesAndReversesWithoutJumping() {
        ShadowChoreographer.setPaused(true)
        for (left in listOf(true, false)) for (count in listOf(2, 7)) {
            val swipe = Swipe.begin(if (left) 10f else 350f, 790f, 360f, 800f, Swipe.BOTH, 48f)
            val arc = Swipe.Arc(swipe, count)
            val index = count - 1
            val apps = List(index) { snapshot.apps.first() } + snapshot.apps.last()
            val style = if (count == 2) WheelStyle.FLYME else WheelStyle.FLUID
            val config = Zoom.Config(2, apps, emptySet(), false, false, style, snapshot.stored)
            val wheel = StripView(app, config, swipe, 180f, 400f, 3f, GestureTrace(0))
            val button = try {
                wheel.show()
                wheel.waitForTap { fail() }
                advanceFrames(25)
                wheel.releaseForMenu(index)
            } finally {
                wheel.close()
            }
            assertEquals(arc.x(index) * 3, button.x, .01f)
            assertEquals(arc.y(index) * 3, button.y, .01f)
            assertEquals(arc.iconRadius * 6, button.diameter, .01f)
            val dialog = MenuWindow(app, zoom, config, button) { actions.add(it) }
            try {
                dialog.open {}
                val card = dialog.window!!.decorView
                assertEquals(0f, card.alpha, .001f)
                val background = card.background
                advanceFrames(1)
                val extent = if (style == WheelStyle.FLUID) minOf(card.width, card.height) else maxOf(card.width, card.height)
                assertEquals(button.diameter, extent * card.scaleX, .01f)
                if (style == WheelStyle.FLUID) assertEquals(1f, card.alpha, .001f)
                assertCardPosition(card, button, style)
                advanceFrames(4)
                assertSame(background, card.background)
                assertCardPosition(card, button, style)
                val scale = card.scaleX
                assertTrue(scale > 0f && scale < 1f)
                val x = card.translationX
                val y = card.translationY
                dialog.cancel()
                dialog.cancel()
                assertEquals(x, card.translationX, .01f)
                assertEquals(y, card.translationY, .01f)
                advanceFrames(6)
                assertTrue(card.scaleX < scale)
                assertCardPosition(card, button, style)
                assertTrue(actions.isEmpty())
                advanceFrames(14)
                assertCardPosition(card, button, style)
                if (style == WheelStyle.FLUID) assertTrue(extent * card.scaleX > button.diameter)
                else assertEquals(button.diameter, extent * card.scaleX, .01f)
                assertEquals(0f, card.alpha, .001f)
                assertEquals(listOf<String?>(null), actions)
                actions.clear()
            } finally {
                dialog.dispose()
            }
        }
    }

    @Test fun screenshotWaitsForRemovalAndForcedCloseDropsPendingSelection() {
        ShadowChoreographer.setPaused(true)
        for (interrupt in listOf(true, false)) {
            var released = 0
            val menu = MoreMenu(app, zoom, snapshot, anchor, GestureTrace(0), 0, { released++ }) {
                assertFalse(ShadowDialog.getLatestDialog().isShowing)
                actions.add(it)
            }
            try {
                menu.show()
                advanceFrames(25)
                val dialog = ShadowDialog.getLatestDialog() as MenuWindow
                val card = dialog.window!!.decorView as ViewGroup
                assertEquals(1f, card.scaleX, .01f)
                card.descendants.filterIsInstance<MenuTile>().first { it.contentDescription == "截屏" }.performClick()
                dialog.cancel()
                advanceFrames(5)
                assertTrue(dialog.isShowing)
                assertTrue(actions.isEmpty())
                if (interrupt) menu.close()
                advanceFrames(15)
                assertFalse(dialog.isShowing)
                assertEquals(if (interrupt) emptyList() else listOf(SidebarTool.SHOT.id), actions)
                assertEquals(1, released)
            } finally {
                menu.close()
                advanceFrames(2)
            }
        }
    }

    @Test fun folderMovesAppsInBothDirectionsAndSearchInterruptsMotion() {
        ShadowChoreographer.setPaused(true)
        val dialog = MenuWindow(app, zoom, snapshot, anchor) { actions.add(it) }
        try {
            dialog.open {}
            advanceFrames(25)
            val root = dialog.window!!.decorView as ViewGroup
            fun heading() = root.descendants.filterIsInstance<TextView>().first { it.text == "应用" }
            fun cell(label: String) = root.descendants.filterIsInstance<MenuTile>()
                .first { it.contentDescription == label }
            val list = root.descendants.filterIsInstance<RecyclerView>().single()
            list.scrollBy(0, app.dp(24))
            advanceFrames(2)
            val folded = heading().y
            val expandX = cell("展开").x
            val expandY = cell("展开").y
            fun checkButton() {
                val toggle = root.descendants.filterIsInstance<MenuTile>().single {
                    it.contentDescription == "展开" || it.contentDescription == "收起"
                }
                if (toggle.contentDescription == "展开") {
                    assertEquals(expandX, toggle.x, .01f)
                    assertEquals(expandY, toggle.y, .01f)
                } else {
                    assertEquals(list.getChildAdapterPosition(heading()) - 1, list.getChildAdapterPosition(toggle))
                    assertTrue(toggle.y > expandY)
                    assertEquals(heading().top, toggle.bottom)
                    assertEquals(0f, toggle.translationY, .01f)
                }
            }
            cell("展开").performClick()
            advanceFrames(1)
            checkButton()
            assertEquals(0f, cell("收起").alpha, .01f)
            advanceFrames(5)
            val opening = heading().y
            assertTrue(cell("AI 语音摘记").alpha > cell("收起").alpha)
            repeat(22) { advanceFrames(1); checkButton() }
            val expanded = heading().y
            assertTrue(opening > folded && opening < expanded)
            assertEquals(1f, cell("收起").alpha, .01f)
            assertEquals(expandY, cell("便签速记").y, .01f)
            cell("收起").performClick()
            var previous = expanded
            repeat(25) {
                advanceFrames(1)
                checkButton()
                assertTrue(heading().y <= previous + .01f)
                previous = heading().y
            }
            assertEquals(folded, heading().y, .01f)
            cell("展开").performClick()
            advanceFrames(6)
            val prompt = root.descendants.filterIsInstance<TextView>().first { it.text == "搜索工具或应用" }
            (prompt.parent as View).performClick()
            root.descendants.filterIsInstance<EditText>().single().setText("App 72")
            advanceFrames(25)
            assertEquals(0f, heading().translationY, .01f)
            val result = root.descendants.filterIsInstance<MenuTile>().single()
            assertEquals("App 72", result.contentDescription)
            assertEquals(1f, result.alpha, .01f)
            assertNull(result.clipBounds)
        } finally {
            dialog.dispose()
        }
    }
}
