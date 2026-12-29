package com.android.systemui.shared.system

import android.os.Looper
import android.view.Choreographer
import android.view.MotionEvent

class InputChannelCompat {
    fun interface InputEventListener {
        fun onInputEvent(event: MotionEvent)
    }

    class InputEventReceiver(val listener: InputEventListener) {
        var disposed = false
        fun dispose() { disposed = true }
    }
}

/** Mirrors just the SystemUI methods used by the independent outside-tap monitor. */
class InputMonitorCompat(val name: String, val displayId: Int) {
    class Monitor {
        var claims = 0
        fun pilferPointers() { claims++ }
    }

    @JvmField val mInputMonitor = Monitor()
    lateinit var receiver: InputChannelCompat.InputEventReceiver

    fun getInputReceiver(looper: Looper, choreographer: Choreographer,
                         listener: InputChannelCompat.InputEventListener): InputChannelCompat.InputEventReceiver {
        check(active == null)
        active = this
        receiver = InputChannelCompat.InputEventReceiver(listener)
        return receiver
    }

    fun dispose() {
        check(receiver.disposed)
        active = null
    }

    companion object {
        var active: InputMonitorCompat? = null
    }
}
