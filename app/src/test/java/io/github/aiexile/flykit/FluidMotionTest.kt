package io.github.aiexile.flykit

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class FluidMotionTest {
    private val arc = Swipe.Arc(360f, 800f, true, 5)
    private fun motion() = FluidMotion(arc, 50f, 750f)
    private fun radius(s: FluidMotion.Slot) = hypot(s.x, arc.height - s.y)
    private fun pose(m: FluidMotion, hidden: Int = -1) = m.slots.flatMapIndexed { index, s ->
        listOf(s.x, s.y, s.scale, if (index == hidden) 0f else s.alpha, s.selected)
    }

    @Test fun directionStartsTheFanAndFastSwipesCatchUpWithoutMovingTargets() {
        val slow = motion()
        val fast = motion()
        for (m in listOf(slow, fast)) {
            m.point(50f, 750f, -1, 0f)
            m.frame(34f)
            assertTrue(m.slots[2].alpha > m.slots[0].alpha)
            assertTrue(radius(m.slots[2]) > radius(m.slots[0]))
        }
        fast.point(arc.x(2), arc.y(2), 2, 35f)
        fast.frame(94f)
        slow.frame(94f)
        assertTrue(radius(fast.slots[2]) > radius(slow.slots[2]) + 18)
        fast.rest(105f)
        assertFalse(fast.frame(500f))
        fast.slots.forEachIndexed { i, s ->
            assertEquals(arc.x(i), s.x, .001f)
            assertEquals(arc.y(i), s.y, .001f)
            assertEquals(i, arc.index(s.x, s.y, 0f))
        }
    }

    @Test fun proximityPrecedesSelectionAndNeighborsMakeRoom() {
        val m = motion()
        m.point(105f, 695f, -1, 0f)
        m.frame(500f)
        val center = m.slots[2]
        assertTrue(center.scale > 1.08f)
        assertEquals(0f, center.selected, 0f)
        m.point(arc.x(2), arc.y(2), 2, 500f)
        m.frame(740f)
        assertTrue(center.scale > 1.27f)
        assertTrue(radius(center) > arc.radius + 10)
        assertTrue(m.slots[1].x < arc.x(1) - 3)
        assertTrue(m.slots[3].y > arc.y(3) + 3)
        m.point(arc.x(3), arc.y(3), 3, 740f)
        m.frame(775f)
        assertTrue(center.selected in 0.3f..0.7f)
        assertEquals(1f, center.selected + m.slots[3].selected, .0001f)
    }

    @Test fun pullingBackIsReversibleAndDoesNotFireJustFromStartingNearTheCorner() {
        val m = motion()
        m.point(49f, 751f, -1, 0f)
        m.frame(420f)
        assertTrue(radius(m.slots[2]) > 190)
        m.point(arc.x(2), arc.y(2), 2, 420f)
        m.frame(640f)
        m.point(49f, 751f, -1, 640f)
        m.frame(764f)
        assertTrue(radius(m.slots[2]) < 140)
        assertTrue(m.dim < .8f)
        val partial = pose(m)
        m.point(arc.x(2), arc.y(2), 2, 764f)
        m.frame(764f)
        partial.zip(pose(m)).forEach { (a,b) -> assertEquals(a,b,.0001f) }
        assertFalse(m.frame(1020f))
        assertEquals(1f, m.dim, 0f)
        assertTrue(radius(m.slots[2]) > 210)
    }

    @Test fun reversingAHeldFoldPreservesThePoseAndRestartsOnlyOnceInvisible() {
        for (count in 1..7) for (left in listOf(true, false)) {
            val a = Swipe.Arc(360f, 800f, left, count)
            var m = FluidMotion(a, a.x(0), a.y(0))
            m.point(a.x(0), a.y(0), 0, 0f)
            var at = 450f
            for ((index, delay) in listOf(8f, 32f, 74f, 112f, 180f).withIndex()) {
                val next = (index + 1) % count
                m.frame(at)
                m.fold(at)
                at += delay
                val moving = m.frame(at)
                val before = pose(m) + m.dim
                val reopened = m.reopen(a.x(next), a.y(next), at)
                reopened.point(a.x(next), a.y(next), next, at)
                reopened.frame(at)
                if (delay < 120) {
                    assertTrue(moving)
                    assertSame(m, reopened)
                    before.zip(pose(reopened) + reopened.dim).forEach { (u, v) -> assertEquals(u, v, .0001f) }
                } else {
                    assertFalse(moving)
                    for (wheel in listOf(m, reopened)) {
                        assertEquals(0f, wheel.dim, 0f)
                        assertTrue(wheel.slots.all { it.alpha == 0f })
                    }
                }
                m = reopened
                assertFalse(m.folded())
                at += 450f
                assertFalse(m.frame(at))
                assertEquals(1f, m.dim, 0f)
                m.slots.forEachIndexed { i, s ->
                    assertEquals(1f, s.alpha, 0f)
                    assertEquals(if (i == next) 1f else 0f, s.selected, 0f)
                    assertEquals(i, a.index(s.x, s.y, 0f))
                }
            }
        }
    }

    @Test fun rapidRetargetsPreserveTheSamePathAcrossRefreshRates() {
        fun sweep(step: Int): List<Float> {
            val m = motion()
            for (t in 0..520) {
                if (t % 17 == 0) {
                    val i = (t / 17 % 8).let { if (it <= 4) it else 8 - it }
                    m.point(arc.x(i), arc.y(i), i, t.toFloat())
                }
                if (t % step == 0) m.frame(t.toFloat())
            }
            m.frame(520f)
            return pose(m)
        }
        assertEquals(sweep(16), sweep(8))
        assertEquals(sweep(8), sweep(7))
    }

    @Test fun fullAndSparseArcsRemainMirroredAndClearAtEverySelection() {
        for (count in 1..7) for (width in listOf(320f, 520f)) {
            val l = Swipe.Arc(width, 800f, true, count)
            val r = Swipe.Arc(width, 800f, false, count)
            for (angle in 4..86 step 4) {
                val dx = l.radius * sin(Math.toRadians(angle.toDouble())).toFloat()
                val y = l.height - l.radius * cos(Math.toRadians(angle.toDouble())).toFloat()
                val left = FluidMotion(l, dx, y)
                val right = FluidMotion(r, width - dx, y)
                val index = l.index(dx, y, 0f)
                left.point(dx, y, index, 0f)
                right.point(width - dx, y, index, 0f)
                for (t in 0..440 step 8) {
                    left.frame(t.toFloat())
                    right.frame(t.toFloat())
                    left.slots.forEachIndexed { i, s ->
                        val opposite = right.slots[i]
                        assertEquals(width, s.x + opposite.x, .001f)
                        assertEquals(s.y, opposite.y, .001f)
                        assertEquals(s.scale, opposite.scale, .001f)
                        assertTrue(s.scale > 0)
                        assertTrue(s.x >= l.iconRadius * s.scale && l.height - s.y >= l.iconRadius * s.scale)
                        if (i > 0) {
                            val prev = left.slots[i - 1]
                            if (minOf(s.alpha, prev.alpha) > .6f) {
                                val gap = hypot(s.x - prev.x, s.y - prev.y) - (s.scale + prev.scale) * l.iconRadius
                                assertTrue("gap $gap for $count slots at $angle degrees, $t ms", gap >= 2.99f)
                            }
                        }
                    }
                }
            }
        }
    }

    @Test fun interruptionsLeaveTheDisplayedPoseIntactAndHaveDistinctOutcomes() {
        fun close(reason: FluidMotion.Exit, time: Float): FluidMotion {
            val m = motion()
            m.point(arc.x(2), arc.y(2), 2, 0f)
            m.frame(time - 8)
            m.frame(time)
            // Only the committed menu owns the selected image after handoff.
            val before = pose(m, hidden = if (reason == FluidMotion.Exit.MENU) 2 else -1)
            m.beginExit(reason, 2)
            m.retract(0f)
            before.zip(pose(m)).forEach { (a,b) -> assertEquals(a,b,.0001f) }
            return m
        }
        for (reason in FluidMotion.Exit.values()) {
            val m = close(reason, 72f)
            for (step in 1..20) {
                m.retract(step / 20f)
                assertTrue(m.slots.all { it.scale > 0f && it.alpha in 0f..1f })
            }
            assertTrue(m.slots.all { it.alpha < .0001f })
        }
        val cancel = close(FluidMotion.Exit.CANCEL, 450f)
        val retreat = close(FluidMotion.Exit.RETREAT, 450f)
        val launch = close(FluidMotion.Exit.COMMIT, 450f)
        val menu = close(FluidMotion.Exit.MENU, 450f)
        val button = radius(menu.slots[2])
        listOf(cancel, retreat, launch, menu).forEach { it.retract(.5f) }
        assertTrue(radius(retreat.slots[2]) < radius(cancel.slots[2]) - 25)
        assertEquals(button, radius(launch.slots[2]), .001f)
        assertTrue(launch.slots[2].alpha > .5f)
        assertEquals(0f, menu.slots[2].alpha, 0f)
        assertEquals(button, radius(menu.slots[2]), .001f)
    }
}
