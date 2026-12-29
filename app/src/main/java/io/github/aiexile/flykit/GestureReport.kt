package io.github.aiexile.flykit

import java.time.Instant
import java.time.OffsetTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** Emit only fixed labels. Window titles, package names and raw log lines stay out of the file. */
internal object GestureReport {
    private const val RECENT_MS = 180_000L
    private val stamp = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault())
    private val header = Regex("""\s*(\d{10})\.(\d{3})\s+\d+\s+\d+\s+\w\s+(\w+)\s*:\s*(.*)""")
    private val window = Regex("""^\[([a-f0-9]+) """)
    private val interval = Regex("""^#(\d+) \+(\d+) begin """)
    private val launcherRow = Regex("""\s*(\d\d:\d\d:\d\d\.\d{3}[+-]\d{4})\s+(.+)""")
    private val launcherTime = DateTimeFormatter.ofPattern("HH:mm:ss.SSSxx")
    private val endTarget = Regex("""\b(HOME|RECENTS|LAST_TASK|NEW_TASK)\b""")
    private val wheel = Regex("""^[a-f0-9]+ FlyKit(?:,|]|$)""")

    private fun windowType(name: String) = when {
        wheel.containsMatchIn(name) -> "wheel"
        name.substringBefore(',') == "recents_animation_input_consumer" -> "recents"
        " com.android.launcher/" in name -> "launcher"
        " io.github.aiexile.flykit/" in name -> "settings"
        " InputMethod" in name -> "ime"
        " NotificationShade" in name -> "shade"
        else -> "other"
    }

    private fun marker(tag: String, msg: String): String? = when (tag) {
        "input_interaction" -> {
            val targets = msg.substringAfter("Interaction with: [", "")
            val channels = listOf("swipe-up", "edge-swipe", "recents_animation_input_consumer")
                .filter { "[Gesture Monitor] $it" in targets || targets.startsWith(it) }
            // A passive FlyKit monitor appears on ordinary taps, too.
            val target = windowType(targets.substringBefore(',').removeSuffix("]"))
            if (channels.isEmpty() && target != "wheel") null else
                "targets window=$target channels=${channels.joinToString(",").ifEmpty { "none" }}" +
                    " flykitMonitor=${"[Gesture Monitor] FlyKit" in targets}"
        }
        "input_cancel" -> {
            val target = when {
                msg.startsWith("[[Gesture Monitor] swipe-up,") -> "swipe-up"
                msg.startsWith("[[Gesture Monitor] edge-swipe,") -> "edge-swipe"
                msg.startsWith("[[Gesture Monitor] FlyKit,") -> "FlyKit"
                msg.startsWith("[recents_animation_input_consumer,") -> "recents"
                window.containsMatchIn(msg) -> "window"
                else -> null
            }
            target?.let { "cancel $it stolen=${"stole pointer stream" in msg}" }
        }
        "input_focus" -> when {
            msg.endsWith("focus=true for FlyKit") -> "wheel focus gained"
            msg.endsWith("focus=false for FlyKit") -> "wheel focus lost"
            msg.startsWith("[Focus leaving ") -> "focus leaving " + windowType(msg.removePrefix("[Focus leaving "))
            msg.startsWith("[Focus entering ") -> "focus entering " + windowType(msg.removePrefix("[Focus entering "))
            else -> null
        }
        "wm_wallpaper_surface" -> when {
            msg.startsWith("[0,1,") -> "wallpaper surface visible=true"
            msg.startsWith("[0,0,") -> "wallpaper surface visible=false"
            else -> null
        }
        "wm_on_resume_called", "wm_on_paused_called", "wm_on_stop_called" ->
            if (",com.android.launcher." in msg) "launcher ${tag.removePrefix("wm_on_").removeSuffix("_called")}" else null
        "SystemGestures" -> when (msg) {
            "detectSwipe: 2" -> "swipe bottom"
            "detectSwipe: 3", "detectSwipe: 4" -> "swipe side"
            else -> null
        }
        "ShellBackPreview" -> when (msg) {
            "onGestureFinished() mTriggerBack == true" -> "back triggered=true"
            "onGestureFinished() mTriggerBack == false" -> "back triggered=false"
            else -> null
        }
        "ShellRecents" -> when {
            msg.startsWith("startRecentsTransition") -> "recents requested"
            "RecentsController.start: calling onAnimationStart" in msg -> "recents animation started"
            "RecentsController.finishInner: toHome=false" in msg -> "recents finish toHome=false"
            "RecentsController.finishInner: toHome=true" in msg -> "recents finish toHome=true"
            "RecentsController.cancel" in msg -> "recents canceled"
            else -> null
        }
        else -> null
    }

    data class Entry(val time: Long, val text: String)

    // Quickstep retains its own short history with a time and offset but no date.
    // Keep only the recent window, including gestures just before midnight.
    fun launcherEvent(line: String, now: Long): Entry? {
        val (clock, msg) = launcherRow.matchEntire(line)?.destructured ?: return null
        val text = when {
            msg.startsWith("setInputConsumer:") && "inSwipeUpTouchRegion=true" in msg -> "in swipe-up region"
            msg == "startRecentsAnimation" -> "recents requested"
            msg.startsWith("RecentsAnimationCallbacks.onAnimationStart") -> "recents started"
            msg.startsWith("RecentsAnimationCallbacks.onAnimationCanceled") -> "recents canceled"
            msg.startsWith("RecentsAnimationCallbacks.onAnimationFinished") -> "recents finished"
            msg == "startQuickstep" -> "swipe started"
            msg.startsWith("setEndTarget ") -> "target " + (endTarget.find(msg)?.value ?: return null)
            msg.startsWith("onSettledOnEndTarget ") -> "settled " + (endTarget.find(msg)?.value ?: return null)
            msg.startsWith("onInteractionGestureFinished:") && "STATE_HANDLER_INVALIDATED" in msg ->
                "handler ended started=${"STATE_GESTURE_STARTED" in msg} completed=${"STATE_GESTURE_COMPLETED" in msg}" +
                    " thumbnailShown=${"STATE_SCREENSHOT_VIEW_SHOWN" in msg}"
            else -> return null
        }
        val time = try { OffsetTime.parse(clock, launcherTime) } catch (_: DateTimeParseException) { return null }
        val today = Instant.ofEpochMilli(now).atOffset(time.offset).toLocalDate()
        val instant = time.atDate(today).toInstant().toEpochMilli()
        val epoch = if (instant > now) instant - 86_400_000 else instant
        return if (epoch >= now - RECENT_MS) Entry(epoch, "quickstep $text") else null
    }

    fun systemEvent(line: String): Entry? {
        val match = header.matchEntire(line) ?: return null
        val (seconds, ms, tag, msg) = match.destructured
        val text = marker(tag, msg) ?: return null
        return Entry(seconds.toLong() * 1000 + ms.toLong(), "system $text")
    }

    fun timeline(trace: String, system: List<Entry>, now: Long): String {
        val local = trace.lineSequence().mapNotNull { line ->
            val time = line.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
            Entry(time, line.substringAfter(' '))
        }.toList()
        val starts = local.mapNotNull { row ->
            val elapsed = interval.find(row.text)?.groupValues?.get(2)?.toLong() ?: return@mapNotNull null
            row.time - elapsed
        }
        val (gestures, markers) = local.partition { it.text.startsWith("#") }
        val related = (markers + system).filter { row ->
            row.time in (now - RECENT_MS)..now ||
                starts.any { row.time in (it - 100)..(it + 2500) }
        }
        return buildString {
            appendLine(trace.substringBefore('\n'))
            appendLine("gestures=${starts.size} systemMarkers=${related.size} recentMs=$RECENT_MS " +
                "quickstepMarkers=${related.count { it.text.startsWith("quickstep ") }}")
            appendLine("Local time | #downUptimeMs +callbackMs | event | samples=msSinceDown@xPx,yPx")
            for (row in (gestures + related).sortedBy { it.time }) {
                appendLine("${stamp.format(Instant.ofEpochMilli(row.time))} ${row.text}")
            }
        }
    }
}
