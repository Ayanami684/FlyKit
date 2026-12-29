package com.oplus.flexibletask.utils

import android.app.ActivityManager.RunningTaskInfo
import android.graphics.Rect
import android.os.Bundle

object FlexibleUtils {
    const val FLEXIBLE_DEFAULT_STATE = 1
    const val FLEXIBLE_TASK_CLOSE_EVENT = 2003
    var state = FLEXIBLE_DEFAULT_STATE
    val requests = mutableListOf<Pair<Int, Int>>()

    @JvmStatic fun getFlexibleTaskState(info: RunningTaskInfo) = state
    @JvmStatic fun getFlexibleTaskScaleBounds(info: RunningTaskInfo) = Rect(100, 200, 300, 600)
    @JvmStatic fun notifyFlexibleTaskEvent(id: Int, event: Int, extras: Bundle) {
        check(extras.getBoolean("notify_event_async"))
        requests.add(id to event)
    }
}
