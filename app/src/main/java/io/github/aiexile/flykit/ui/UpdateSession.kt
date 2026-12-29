package io.github.aiexile.flykit.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import io.github.aiexile.flykit.GitHubUpdates
import io.github.aiexile.flykit.ReleaseInfo
import io.github.aiexile.flykit.UpdateResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class UpdateSession(
    context: Context,
    private val check: suspend () -> UpdateResult = { GitHubUpdates.check() },
    private val loadRelease: suspend (String, (String) -> Unit) -> ReleaseInfo = GitHubUpdates::release,
) {
    private val cache = context.getSharedPreferences("update_release", Context.MODE_PRIVATE)
    private var skippedTags by mutableStateOf(cache.getStringSet("skippedTags", null).orEmpty())
    var result by mutableStateOf<UpdateResult?>(null)
        private set
    var release by mutableStateOf<ReleaseInfo?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var fromCache by mutableStateOf(false)
        private set
    val available get() = (result as? UpdateResult.Available)?.tag
    val skipped get() = available in skippedTags
    val advertised get() = available?.takeUnless { skipped }
    val tag get() = available ?: (result as? UpdateResult.Current)?.tag

    fun skip(tag: String) {
        if (tag != available) return
        saveSkippedTags(skippedTags + tag)
    }

    fun unskip(tag: String) {
        saveSkippedTags(skippedTags - tag)
    }

    private fun saveSkippedTags(tags: Set<String>) {
        skippedTags = tags
        cache.edit { putStringSet("skippedTags", tags) }
    }

    suspend fun refresh() {
        if (busy) return
        busy = true
        try {
            val checked = check()
            val previous = tag
            result = checked
            fromCache = false
            message = null
            if (previous != tag) release = null
            val target = tag
            if (target == null) {
                if (checked == UpdateResult.Failed || checked == UpdateResult.RateLimited) restore()
                return
            }
            try {
                release = loadRelease(target) { raw ->
                    cache.edit { putString("tag", target); putString("release", raw) }
                }
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                message = when ((e as? GitHubUpdates.HttpError)?.code) {
                    404 -> "此版本尚未发布，请稍后重新检测"
                    403, 429 -> "GitHub 限制了请求，请稍后重试"
                    else -> "无法加载更新日志和安装包，请重新检测"
                }
                if ((e as? GitHubUpdates.HttpError)?.code != 404) restore(target)
                else release = null
            }
        } finally {
            busy = false
        }
    }

    private suspend fun restore(target: String? = null) {
        val cached = withContext(Dispatchers.IO) {
            val saved = cache.getString("tag", null) ?: return@withContext null
            if (target != null && saved != target || GitHubUpdates.installed(saved)) return@withContext null
            val raw = cache.getString("release", null) ?: return@withContext null
            runCatching { saved to GitHubUpdates.parseRelease(saved, JSONObject(raw)) }.getOrNull()
        } ?: return
        result = UpdateResult.Available(cached.first)
        fromCache = true
        release = cached.second
        message = "无法连接 GitHub，正在显示上次检测结果"
    }
}
