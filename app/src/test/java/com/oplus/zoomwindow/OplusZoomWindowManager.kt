package com.oplus.zoomwindow
import android.content.Intent
import android.os.Bundle
object OplusZoomWindowManager {
    @JvmStatic fun getInstance() = this
    fun isSupportZoomMode(pkg: String, user: Int, calling: String, opts: Bundle) = false
    fun startZoomWindow(intent: Intent, opts: Bundle, user: Int, calling: String) = -1
}
