package io.github.aiexile.flykit

import org.junit.Assert.*
import org.junit.Test

class GestureReportTest {
    private fun parse(message: String) =
        GestureReport.systemEvent("    1798513959.391  1850  3084 I $message")

    @Test fun redactsInputAndRecentsDetails() {
        val entry = parse("input_interaction: Interaction with: [31c7 private.app/Screen,PointerEventDispatcher0,[Gesture Monitor] FlyKit,[Gesture Monitor] swipe-up], on displayId 0")
        assertEquals(1798513959391L, entry?.time)
        assertEquals("system targets window=true swipe-up FlyKit", entry?.text)
        assertEquals("system cancel window stolen=true", parse("input_cancel: [a128 private.app,reason=input channel stole pointer stream]")?.text)
        assertEquals("system recents finish toHome=false", parse("ShellRecents: [123] RecentsController.finishInner: toHome=false reason=private")?.text)
        assertNull(parse("input_focus: ViewRootImpl focus=true for private.app"))
        assertNull(parse("other: private.app"))
        assertNull(GestureReport.systemEvent("malformed"))
    }

    @Test fun joinsOnlyNearbySystemMarkersEvenForBatchedDown() {
        val trace = "hooks=4\n1798513959550 #800 +180 begin right\n1798513959551 #800 +181 pilfer begin"
        val cancel = parse("input_cancel: [[Gesture Monitor] swipe-up,reason=input channel stole pointer stream]")!!
        val report = GestureReport.timeline(trace, listOf(cancel, cancel.copy(time = cancel.time + 4000)), 0)
        assertTrue(report.contains("gestures=1 systemMarkers=1"))
        assertTrue(report.indexOf("cancel swipe-up") in 1 until report.indexOf("begin right"))
    }

    @Test fun missingModuleKeepsOnlyLastMinuteOfSystemMarkers() {
        val report = GestureReport.timeline("no trace", listOf(
            GestureReport.Entry(1, "old"), GestureReport.Entry(62_000, "current")
        ), 63_000)
        assertTrue(report.contains("current"))
        assertFalse(report.contains("old"))
    }

    @Test fun shellMayStartBeforeTheModuleSeesDown() {
        val trace = "hooks=4\n1000 shell recents unrelated\n4999 shell recents start\n5015 #800 +15 begin left"
        val report = GestureReport.timeline(trace, emptyList(), 8000)
        assertTrue(report.contains("shell recents start"))
        assertFalse(report.contains("unrelated"))
    }
}
