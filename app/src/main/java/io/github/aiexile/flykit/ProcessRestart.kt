package io.github.aiexile.flykit

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeUnit

/** Restart the exact SystemUI process and wait for Android to start its replacement. */
internal object ProcessRestart {
    private val running = AtomicBoolean()

    fun systemUi(): String {
        if (!running.compareAndSet(false, true)) return "系统界面正在重启，请稍候。"
        return try { restart() } finally { running.set(false) }
    }

    private fun restart(): String {
        val command = """
            old=${'$'}(pidof '${Zoom.HOST}')
            [ -n "${'$'}old" ] || exit 41
            kill -TERM ${'$'}old || exit 42
            for attempt in 1 2 3 4 5 6 7 8 9 10; do
                sleep 1
                current=${'$'}(pidof '${Zoom.HOST}')
                [ -n "${'$'}current" ] || continue
                replaced=1
                for pid in ${'$'}current; do
                    case " ${'$'}old " in
                        *" ${'$'}pid "*) replaced=0 ;;
                    esac
                done
                [ "${'$'}replaced" = 1 ] && exit 0
            done
            exit 43
        """.trimIndent()
        return when (run(command)) {
            0 -> "已重启系统界面，检测到新的 SystemUI 进程。"
            41 -> "找不到正在运行的 SystemUI 进程。"
            42 -> "停止 SystemUI 失败，请检查 Root 授权。"
            43 -> "已请求重启，但暂未检测到新的 SystemUI 进程。"
            else -> "重启系统界面失败。请确认已授予 FlyKit Root 权限。"
        }
    }

    private fun run(command: String): Int = runCatching {
        val process = ProcessBuilder("su", "-c", "{\n$command\n} >/dev/null 2>&1").start()
        try {
            if (process.waitFor(30, TimeUnit.SECONDS)) process.exitValue() else -1
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }.getOrDefault(-1)
}
