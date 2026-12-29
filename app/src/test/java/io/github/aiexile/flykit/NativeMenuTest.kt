package io.github.aiexile.flykit

import android.app.Application
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.descendants
import androidx.recyclerview.widget.RecyclerView
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE, qualifiers = "w360dp-h800dp-xxhdpi")
class NativeMenuTest {
    private lateinit var app: Application
    private lateinit var zoom: Zoom
    private lateinit var snapshot: Zoom.Config
    private lateinit var panel: MoreMenuContent
    private val actions = mutableListOf<String?>()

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
        snapshot = Zoom.Config(2, listOf(shot, more), emptySet(), false, shot.pkg)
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

    @Test fun saveReloadsWheelWithoutDismissingMenuAndSupportsSecondEdit() {
        val provider = ConfigProvider()
        val authority = ConfigProvider.URI.authority!!
        provider.attachInfo(object : ContextWrapper(app) {
            override fun enforceCallingPermission(permission: String, message: String?) {
                assertEquals("android.permission.INTERNAL_SYSTEM_WINDOW", permission)
            }
        }, ProviderInfo().apply { this.authority = authority })
        shadowOf(provider).setCallingPackage(Zoom.HOST)
        ShadowContentResolver.registerProviderInternal(authority, provider)
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = "com.oplus.screenshot"
            applicationInfo = ApplicationInfo().apply { packageName = "com.oplus.screenshot"; enabled = true }
        })
        val store = app.getSharedPreferences(ConfigProvider.STORE, 0)
        store.edit().putBoolean("enabled", true).putString("apps", snapshot.stored).apply()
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
        val window = MenuWindow(app, zoom, snapshot) { actions.add(it) }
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
        val dialog = MenuWindow(app, zoom, snapshot) { actions.add(it) }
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
            assertEquals(listOf("demo.72"), actions)
        } finally {
            dialog.dispose()
        }
    }
}
