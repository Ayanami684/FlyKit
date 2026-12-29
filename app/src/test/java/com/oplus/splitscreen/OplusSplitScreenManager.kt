package com.oplus.splitscreen

object OplusSplitScreenManager {
    @JvmStatic fun getInstance() = this

    var active = false
    fun isInSplitScreenMode() = active
}
