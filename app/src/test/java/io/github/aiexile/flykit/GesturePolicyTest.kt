package io.github.aiexile.flykit

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import com.oplus.splitscreen.OplusSplitScreenManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class GesturePolicyTest {
    private lateinit var app: Application
    private lateinit var activity: ActivityManager
    private lateinit var policy: GesturePolicy
    private val config = Zoom.Config(Swipe.BOTH, emptyList(), emptySet(), false, false, WheelStyle.DEFAULT, "")
    private val swipe = Swipe.begin(1f, 799f, 360f, 800f, Swipe.BOTH, 48f)!!

    @Before fun setUp() {
        app = RuntimeEnvironment.getApplication()
        activity = app.getSystemService(ActivityManager::class.java)!!
        OplusSplitScreenManager.active = false
        policy = GesturePolicy(app, javaClass.classLoader)
        foreground()
    }

    private fun foreground(pkg: String = app.packageName, name: String = "Main", type: Int = 0): ActivityManager.RunningTaskInfo {
        val task = ActivityManager.RunningTaskInfo().apply {
            topActivity = ComponentName(pkg, name)
            baseIntent = Intent(Intent.ACTION_MAIN)
            if (type != 0) javaClass.getField("topActivityType").setInt(this, type)
        }
        shadowOf(activity).setTasks(listOf(task))
        return task
    }

    private fun blocked(flags: Long = 0) = policy.blocked(config, swipe, flags)

    @Test fun homeAndRecentsBlockEvenWhenColorOsReportsTheSameActivity() {
        foreground("com.android.launcher", "com.android.launcher.Launcher")
        assertTrue(blocked())
        foreground("com.android.launcher", "com.android.quickstep.RecentsActivity")
        assertTrue(blocked())
        foreground(type = 2)
        assertTrue(blocked())
        foreground(type = 3)
        assertTrue(blocked())
        foreground(type = 1)
        assertFalse(blocked())
    }

    @Test fun homeIntentDoesNotBlockAnotherAppOnTopOfTheSameTask() {
        val task = foreground("example.launcher")
        task.baseIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        task.baseActivity = task.topActivity
        assertTrue(blocked())
        task.topActivity = ComponentName(app.packageName, "Main")
        assertFalse(blocked())
    }

    @Test fun notificationAndControlPanelsOnlyBlockWhileVisible() {
        // Flags observed on PLZ110, including unrelated bits above bit 31.
        val collapsed = 268566528L
        assertFalse(blocked(collapsed))
        assertTrue(blocked(1342308356L))
        assertTrue(blocked(1099780196352L))
        for (bit in listOf(0x4L, 0x800L, 0x40000000L)) assertTrue(blocked(collapsed or bit))
        assertFalse(blocked(collapsed or 0x80L or 0x1000L))
        assertFalse(blocked(collapsed))
    }

    @Test fun callScreenDoesNotDisableOrdinaryDialing() {
        foreground("com.android.incallui", "com.android.incallui.OplusInCallActivity")
        assertTrue(blocked())
        foreground("com.android.contacts", "DialtactsActivity")
        assertFalse(blocked())
    }

    @Test fun splitStateIsReadAgainForTheSameApp() {
        assertFalse(blocked())
        OplusSplitScreenManager.active = true
        assertTrue(blocked())
        OplusSplitScreenManager.active = false
        assertFalse(blocked())
    }

    @Test fun floatingWindowAloneDoesNotCountAsSplitScreen() {
        val task = foreground()
        val configuration = task.javaClass.getField("configuration").get(task)
        val window = configuration.javaClass.getField("windowConfiguration").get(configuration)
        window.javaClass.getMethod("setWindowingMode", Int::class.javaPrimitiveType).invoke(window, 100)
        assertFalse(blocked())
    }

    @Test fun normalAppsRespectLandscapeAndExclusions() {
        val landscape = Swipe.begin(1f, 359f, 800f, 360f, Swipe.BOTH, 48f)!!
        assertFalse(policy.blocked(config, landscape, 0L))
        val portraitOnly = Zoom.Config(Swipe.BOTH, emptyList(), emptySet(), true, false, WheelStyle.DEFAULT, "")
        assertTrue(policy.blocked(portraitOnly, landscape, 0L))
        assertFalse(policy.blocked(portraitOnly, swipe, 0L))
        val excluded = Zoom.Config(Swipe.BOTH, emptyList(), setOf(app.packageName), false, false, WheelStyle.DEFAULT, "")
        assertTrue(policy.blocked(excluded, swipe, 0L))
    }

    @Test fun gameCategoryStillBlocksWithoutTheVendorGameObserver() {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = "example.game"
            applicationInfo = ApplicationInfo().apply {
                packageName = "example.game"
                category = ApplicationInfo.CATEGORY_GAME
            }
        })
        foreground("example.game")
        assertTrue(blocked())
    }
}
