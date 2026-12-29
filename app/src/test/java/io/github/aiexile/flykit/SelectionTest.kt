package io.github.aiexile.flykit

import io.github.aiexile.flykit.ui.togglePackage
import io.github.aiexile.flykit.ui.dragDestination
import io.github.aiexile.flykit.ui.move
import io.github.aiexile.flykit.ui.AppEntry
import io.github.aiexile.flykit.ui.matching
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelectionTest {
    @Test fun shortcutsAreSavedImmediatelyAndNeverEnableAnEmptyMenu() {
        val off = EdgeSettings(side = Swipe.LEFT, excluded = listOf("blocked"))
        val picked = off.withShortcuts(listOf("a"), enableWhenSelected = false)
        assertEquals(off.copy(apps = listOf("a")), picked)
        val enabled = picked.withShortcuts(listOf("b", "a"), enableWhenSelected = true)
        assertEquals(off.copy(enabled = true, apps = listOf("b", "a")), enabled)
        val empty = enabled.withShortcuts(emptyList(), enableWhenSelected = true)
        assertEquals(off, empty)
        assertEquals(true, empty.withShortcuts(listOf("c"), enableWhenSelected = true).enabled)
    }

    @Test fun dragChangesPreviewOnlyAfterPassingHalfACellAndClampsToTheRow() {
        assertEquals(2, dragDestination(2, 23f, 48f, 6))
        assertEquals(3, dragDestination(2, 25f, 48f, 6))
        assertEquals(1, dragDestination(2, -25f, 48f, 6))
        assertEquals(0, dragDestination(2, -999f, 48f, 6))
        assertEquals(5, dragDestination(2, 999f, 48f, 6))
        assertEquals(0, dragDestination(0, 80f, 48f, 1))
    }

    @Test fun reorderingAndFilteringPreserveSavedOrder() {
        val saved = listOf("a", "b", "c", "d")
        val preview = saved.move(0, 2)
        assertEquals(listOf("b", "c", "a", "d"), preview)
        assertEquals(saved, preview.move(2, 0))
        assertEquals(listOf("a", "b", "c", "d"), saved)
        val apps = listOf(AppEntry("app.a", "相机", null), AppEntry("app.b", "图库", null))
        assertEquals(listOf(apps[1]), apps.matching(" APP.B "))
        assertEquals(listOf(apps[0]), apps.matching("相"))
    }

    @Test fun previewProjectsAllRuntimeSlotsIncludingMoreIntoBothCorners() {
        for ((w, h) in listOf(347f to 754f, 754f to 347f, 480f to 940f)) {
            for (count in 1..Swipe.MAX) {
                for (left in listOf(false, true)) {
                    val trigger = Swipe.cornerRadius(if (left) 16f else 52f)
                    val live = Swipe.Arc(Swipe.begin(if (left) 1f else w - 1f, h - 1, w, h, Swipe.BOTH, trigger), count + 1)
                    val preview = ShortcutLayout(w, h, left, count, 315f, 200f, trigger)
                    val scale = preview.radius / live.iconRadius
                    assertEquals(trigger, preview.corner / scale, .001f)
                    for (i in 0..count) {
                        val inset = if (left) preview.x(i) else 315f - preview.x(i)
                        assertEquals(if (left) live.x(i) else w - live.x(i), inset / scale, .001f)
                        assertEquals(h - live.y(i), (200f - preview.y(i)) / scale, .001f)
                        org.junit.Assert.assertTrue(inset in preview.radius..(315f - preview.radius))
                        org.junit.Assert.assertTrue(preview.y(i) in preview.radius..(200f - preview.radius))
                    }
                }
            }
        }
    }

    @Test fun reselectMovesAppToEndWithoutEditingSavedOrder() {
        val saved = listOf("c", "a", "b")
        val draft = togglePackage(saved, "a", EdgeSettings.MAX_APPS)!!
        assertEquals(listOf("c", "b"), draft)
        assertEquals(listOf("c", "b", "a"), togglePackage(draft, "a", EdgeSettings.MAX_APPS))
        assertEquals(listOf("c", "a", "b"), saved)
    }

    @Test fun onlyShortcutsHaveASixAppLimit() {
        val six = listOf("a", "b", "c", "d", "e", "f")
        assertNull(togglePackage(six, "g", EdgeSettings.MAX_APPS))
        assertEquals(six + "g", togglePackage(six, "g", null))
        assertEquals(six - "a", togglePackage(six, "a", EdgeSettings.MAX_APPS))
    }
}
