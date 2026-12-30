package io.github.aiexile.flykit

import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class RomAccessTest {
    open class Base {
        private val mAdjustedScale = .25f
        fun getScale() = 42 // Same name, different return type
        fun dispatch(x: Int) = x == 0
        fun dispatch(x: String) = x.isEmpty()
        companion object { @JvmStatic fun staticOnly() = 1 }
    }
    class Variant : Base() {
        @JvmField val mTaskId = 1
        @JvmField val mUserId = 0
        @JvmField var mFlexibleZoomState = 2
        fun getDisplayId() = 0
        fun getBounds() = Rect(0, 0, 400, 800)
        fun isVisible() = true
        fun getWrapper() = this
        fun getExtImpl() = this
    }
    class Caption(context: Context) : View(context) {
        @JvmField val mTask = Variant()
    }

    @Test fun onlyExactSignaturesAndIntendedOwnersMatch() {
        val child = Variant::class.java
        val method = RomAccess.method(child, Boolean::class.java, "dispatch", Int::class.java)
        assertSame(method, RomAccess.method(child, Boolean::class.java, "dispatch", Int::class.java))
        assertTrue(method.invoke(Variant(), 0) as Boolean)
        assertThrows(NoSuchMethodException::class.java) {
            RomAccess.hook(child, Boolean::class.java, "dispatch", Int::class.java)
        }
        assertThrows(NoSuchMethodException::class.java) {
            RomAccess.method(child, Int::class.java, "dispatch", Int::class.java)
        }
        assertThrows(NoSuchMethodException::class.java) {
            RomAccess.method(child, Int::class.java, "staticOnly")
        }
        assertEquals(1, RomAccess.staticMethod(child, Int::class.java, "staticOnly").invoke(null))
    }

    @Test fun fallbackStateAndScaleDoNotRequireAudioOrAnimator() {
        val caption = Caption(RuntimeEnvironment.getApplication())
        val api = MiniNative(Caption::class.java)
        assertNotNull(api.target(caption))
        assertFalse(api.canResize())
        assertFalse(api.hasUid())
        val reader = RomAccess.reader(Variant::class.java, Float::class.java, "getScale", "mAdjustedScale")
        assertEquals(.25f, reader.read(caption.mTask))
        caption.mTask.mFlexibleZoomState = 1
        assertNull(api.target(caption))
    }

    @Test fun reportsAreIndependentAndOldOrAbsentRepliesAreUnknown() {
        val request = ScopeDiagnostics.Request()
        val server = HookReport()
        server.status(HookReport.MENU, true)
        server.status(HookReport.AUDIO, true)
        server.status(HookReport.RESIZE, false)
        request.accept(true, server.snapshot())
        request.accept(true, Bundle())
        assertFalse(request.complete.isCompleted)
        assertNull(request.results()[Capability.Outside])
        assertEquals(false, request.results()[Capability.Resize])
        assertFalse(request.results().noMenuActions)
        request.accept(false, Bundle().apply {
            putString("module", BuildConfig.VERSION_NAME)
            putBoolean(HookReport.OUTSIDE, false)
        })
        assertTrue(request.complete.isCompleted)
        assertNull(request.results()[Capability.Outside])
        server.status(HookReport.AUDIO, false)
        assertTrue(ScopeDiagnostics.Results(system = server.snapshot()).noMenuActions)
        assertFalse(request.results().noMenuActions)
    }
}
