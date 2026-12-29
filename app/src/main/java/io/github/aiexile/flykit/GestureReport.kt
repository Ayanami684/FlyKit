package io.github.aiexile.flykit

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Emit only fixed labels. Window titles, package names and raw log lines stay out of the file. */
internal object GestureReport {
    private val stamp = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault())
    private val header = Regex("""\s*(\d{10})\.(\d{3})\s+\d+\s+\d+\s+\w\s+(\w+)\s*:\s*(.*)""")
    private val window = Regex("""^\[([a-f0-9]+) """)
    private val interval = Regex("""^#(\d+) \+(\d+) begin """)

    private fun marker(tag: String, msg: String): String? = when (tag) {
        "input_interaction" -> {
            val targets = msg.substringAfter("Interaction with: [", "")
            val channels = listOf("swipe-up", "edge-swipe", "FlyKit", "recents_animation_input_consumer")
                .filter { "[Gesture Monitor] $it" in targets || targets.startsWith(it) }
            if (channels.isEmpty()) null else "targets window=${window.containsMatchIn("[$targets")} " +
                channels.joinToString(" ")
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
            msg.startsWith("[Focus leaving ") -> "focus leaving"
            msg.startsWith("[Focus entering ") -> "focus entering"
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
        val (shell, gestures) = local.partition { it.text.startsWith("shell ") }
        val related = (shell + system).filter { row ->
            if (starts.isEmpty()) row.time in (now - 60_000)..now
            else starts.any { row.time in (it - 100)..(it + 2500) }
        }
        return buildString {
            appendLine(trace.substringBefore('\n'))
            appendLine("gestures=${starts.size} systemMarkers=${related.size}")
            appendLine("Local time | #downUptimeMs +callbackMs | event | samples=msSinceDown@xPx,yPx")
            for (row in (gestures + related).sortedBy { it.time }) {
                appendLine("${stamp.format(Instant.ofEpochMilli(row.time))} ${row.text}")
            }
        }
    }
}
