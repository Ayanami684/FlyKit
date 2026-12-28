package io.github.aiexile.flykit.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.View
import android.window.SplashScreen
import androidx.core.animation.doOnEnd
import androidx.core.view.doOnDetach
import java.time.Duration
import java.time.Instant

internal fun SplashScreen.finishLaunchAnimation() {
    setOnExitAnimationListener { splash ->
        if (splash.iconView == null || !ValueAnimator.areAnimatorsEnabled()) {
            splash.remove()
            return@setOnExitAnimationListener
        }
        val startedAt = splash.iconAnimationStart
        val iconDuration = splash.iconAnimationDuration ?: Duration.ZERO
        val remainingMs = if (startedAt == null) 0L else {
            Duration.between(Instant.now(), startedAt.plus(iconDuration)).toMillis().coerceAtLeast(0L)
        }
        val fade = ObjectAnimator.ofFloat(splash, View.ALPHA, 1f, 0f).apply {
            startDelay = remainingMs
            duration = 180L
            doOnEnd { splash.remove() }
        }
        splash.doOnDetach {
            fade.removeAllListeners()
            fade.cancel()
        }
        fade.start()
    }
}
