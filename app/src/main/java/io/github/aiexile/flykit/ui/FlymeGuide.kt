package io.github.aiexile.flykit.ui

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import io.github.aiexile.flykit.R

/** Both original Flyme clips are silent, 472 × 988. Keep the phone frame intact. */
@Composable
internal fun FlymeGuide() {
    val resource = if (CouiTheme.isDark) R.raw.flyme_guide_night else R.raw.flyme_guide_day
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var active by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            active = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var failed by remember(resource, active) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
        if (failed) {
            Text(text = "从屏幕下角向内斜滑，滑到应用图标后松手", kind = CouiTextKind.ItemSummary,
                color = CouiTheme.colorScheme.onSurfaceVariant)
        } else if (active) {
            key(resource) {
                AndroidView(
                    modifier = Modifier.height(224.dp).aspectRatio(472f / 988f)
                        .clip(CouiShape(18.dp)).semantics { contentDescription = "侧滑打开小窗演示" },
                    factory = { GuideView(it, resource) { failed = true } },
                    onRelease = { it.release() },
                )
            }
        }
    }
}

// A TextureView follows the Compose page's clipping, scrolling and navigation transitions.
@android.annotation.SuppressLint("ViewConstructor")
private class GuideView(context: Context, private val resource: Int, private val failed: () -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        try {
            val media = MediaPlayer()
            player = media
            val output = Surface(texture)
            try { media.setSurface(output) } finally { output.release() }
            resources.openRawResourceFd(resource).use { file ->
                media.setDataSource(file.fileDescriptor, file.startOffset, file.length)
            }
            media.setVolume(0f, 0f)
            media.isLooping = true
            media.setOnErrorListener { _, _, _ -> failed(); true }
            media.setOnPreparedListener { if (player === it) it.start() }
            media.prepareAsync()
        } catch (_: Exception) {
            release()
            failed()
        }
    }

    fun release() {
        player?.release()
        player = null
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        release()
        return true
    }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}
