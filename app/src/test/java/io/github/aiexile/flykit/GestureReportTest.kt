package io.github.aiexile.flykit

import org.junit.Assert.*
import org.junit.Test

class GestureReportTest {
    private fun parse(message: String) =
        GestureReport.systemEvent("    1798513959.391  1850  3084 I $message")

    @Test fun redactsInputAndRecentsDetails() {
        val entry = parse("input_interaction: Interaction with: [31c7 private.app/Screen,PointerEventDispatcher0,[Gesture Monitor] FlyKit,[Gesture Monitor] swipe-up], on displayId 0")
        assertEquals(1798513959391L, entry?.time)
        assertEquals("system targets window=other channels=swipe-up flykitMonitor=true", entry?.text)
        assertEquals("system cancel window stolen=true", parse("input_cancel: [a128 private.app,reason=input channel stole pointer stream]")?.text)
        assertEquals("system recents finish toHome=false", parse("ShellRecents: [123] RecentsController.finishInner: toHome=false reason=private")?.text)
        assertNull(parse("input_focus: ViewRootImpl focus=true for private.app"))
        assertNull(parse("other: private.app"))
        assertNull(GestureReport.systemEvent("malformed"))
    }

    @Test fun joinsOnlyNearbySystemMarkersEvenForBatchedDown() {
        val trace = "hooks=4\n1798513959550 #800 +180 begin right\n1798513959551 #800 +181 pilfer begin"
        val cancel = parse("input_cancel: [[Gesture Monitor] swipe-up,reason=input channel stole pointer stream]")!!
        val report = GestureReport.timeline(trace, listOf(cancel, cancel.copy(time = cancel.time + 4000)), cancel.time + 300_000)
        assertTrue(report.contains("gestures=1 systemMarkers=1"))
        assertTrue(report.indexOf("cancel swipe-up") in 1 until report.indexOf("begin right"))
    }

    @Test fun missingModuleKeepsOnlyRecentSystemMarkers() {
        val report = GestureReport.timeline("no trace", listOf(
            GestureReport.Entry(1, "old"), GestureReport.Entry(2, "current"), GestureReport.Entry(180_003, "future")
        ), 180_002)
        assertTrue(report.contains("current"))
        assertFalse(report.contains("old"))
        assertFalse(report.contains("future"))
    }

    @Test fun shellMayStartBeforeTheModuleSeesDown() {
        val trace = "hooks=4\n1000 shell recents unrelated\n4999 shell recents start\n5015 #800 +15 begin left"
        val report = GestureReport.timeline(trace, emptyList(), 300_000)
        assertTrue(report.contains("shell recents start"))
        assertFalse(report.contains("unrelated"))
    }

    @Test fun oldCornerTapDoesNotHideLaterOrdinarySwipe() {
        val trace = "hooks=4\n1000 #900 +0 begin right\n1005 #900 +5 end claimed=false\n" +
            "20000 shell recents unrelated\n460010 shell recents start\n460090 shell recents finish toHome=false"
        val report = GestureReport.timeline(trace, listOf(
            GestureReport.Entry(460012, "system wallpaper surface visible=true"),
            GestureReport.Entry(460079, "system wallpaper surface visible=false")
        ), 481000)
        assertTrue(report.contains("gestures=1 systemMarkers=4"))
        assertTrue(report.indexOf("shell recents start") in 1 until report.indexOf("visible=true"))
        assertTrue(report.indexOf("visible=false") in 1 until report.indexOf("finish toHome=false"))
        assertFalse(report.contains("unrelated"))
    }

    @Test fun monitorDoesNotMeanWheelOrCaptureOrdinaryTaps() {
        assertNull(parse("input_interaction: Interaction with: [abcd private.app,[Gesture Monitor] FlyKit]"))
        assertEquals("system targets window=wheel channels=none flykitMonitor=true",
            parse("input_interaction: Interaction with: [abcd FlyKit,[Gesture Monitor] FlyKit]")?.text)
        assertEquals("system focus entering launcher", parse("input_focus: [Focus entering abcd com.android.launcher/Example,reason=private]")?.text)
        assertEquals("system focus entering recents", parse("input_focus: [Focus entering recents_animation_input_consumer,reason=private]")?.text)
        assertEquals("system focus leaving other", parse("input_focus: [Focus leaving abcd private.app,reason=FlyKit]")?.text)
        assertEquals("system wallpaper surface visible=true", parse("wm_wallpaper_surface: [0,1,Window{private}]")?.text)
        assertEquals("system wallpaper surface visible=false", parse("wm_wallpaper_surface: [0,0,null,private]")?.text)
        assertNull(parse("wm_wallpaper_surface: [1,1,Window{private}]"))
        assertEquals("system swipe bottom", parse("SystemGestures: detectSwipe: 2")?.text)
        assertEquals("system back triggered=false", parse("ShellBackPreview: onGestureFinished() mTriggerBack == false")?.text)
    }

    @Test fun quickstepOnlyEmitsKnownLabelsAcrossMidnight() {
        val now = java.time.Instant.parse("2026-12-29T16:00:02Z").toEpochMilli()
        fun event(msg: String) = GestureReport.launcherEvent("  23:59:59.123+0800  $msg", now)
        assertEquals(now - 2877, event("startQuickstep")?.time)
        assertEquals("quickstep recents canceled", event("RecentsAnimationCallbacks.onAnimationCanceled")?.text)
        assertEquals("quickstep target RECENTS", event("setEndTarget RECENTS & 1 similar events")?.text)
        assertEquals("quickstep settled HOME", event("onSettledOnEndTarget swipeUpHandler.hash=123 HOME")?.text)
        assertEquals("quickstep handler ended started=false completed=false thumbnailShown=false",
            event("onInteractionGestureFinished: private STATE_HANDLER_INVALIDATED")?.text)
        assertNull(event("updateThumbnail: task(123#private)"))
        assertNull(event("setEndTarget private"))
        assertNull(GestureReport.launcherEvent("23:55:00.000+0800  startQuickstep", now))
        assertNull(GestureReport.launcherEvent("00:00:02.001+0800  startQuickstep", now))
        assertNull(GestureReport.launcherEvent("25:00:00.000+0800  startQuickstep", now))
    }
}
