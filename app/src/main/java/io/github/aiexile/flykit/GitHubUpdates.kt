package io.github.aiexile.flykit

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal sealed interface UpdateResult {
    data class Available(val tag: String) : UpdateResult
    data class Current(val tag: String?) : UpdateResult
    data object NoTags : UpdateResult
    data object Inaccessible : UpdateResult
    data object RateLimited : UpdateResult
    data object Failed : UpdateResult
}

internal data class ReleaseInfo(val notes: String, val apk: UpdateApk?)
internal data class UpdateApk(
    val name: String, val url: String, val size: Long,
    val digest: String? = null, val assetId: Long = 0,
) {
    val tag get() = url.substringBeforeLast('/').substringAfterLast('/')
    val key get() = "$tag-$assetId-$size"
}

internal object GitHubUpdates {
    private const val REPO = "Ayanami684/FlyKit"
    private const val PAGE_SIZE = 100
    const val TAGS_URL = "https://github.com/$REPO/tags"
    fun releaseUrl(tag: String) = "https://github.com/$REPO/releases/tag/$tag"

    private val stable = Regex("""[vV]?(\d+)\.(\d+)\.(\d+)""")
    private data class Version(val tag: String, val major: Int, val minor: Int, val patch: Int)
    private val order = compareBy(Version::major, Version::minor, Version::patch)

    fun installed(tag: String, current: String = BuildConfig.VERSION_NAME): Boolean {
        val target = version(tag) ?: return false
        val local = version(current) ?: return false
        return order.compare(target, local) <= 0
    }

    private fun version(tag: String): Version? {
        val (major, minor, patch) = stable.matchEntire(tag)?.destructured ?: return null
        return Version(tag, major.toIntOrNull() ?: return null, minor.toIntOrNull() ?: return null,
            patch.toIntOrNull() ?: return null)
    }

    suspend fun check(
        current: String = BuildConfig.VERSION_NAME,
        fetch: (Int) -> JSONArray = ::fetchTags,
    ): UpdateResult = withContext(Dispatchers.IO) {
        val installed = version(current) ?: return@withContext UpdateResult.Failed
        var latest: Version? = null
        var page = 1
        try {
            // A tag's position in the API response doesn't determine its version.
            do {
                ensureActive()
                val tags = fetch(page++)
                for (index in 0 until tags.length()) {
                    val candidate = version(tags.getJSONObject(index).getString("name")) ?: continue
                    if (latest == null || order.compare(candidate, latest) > 0) latest = candidate
                }
            } while (tags.length() == PAGE_SIZE)
        } catch (error: HttpError) {
            return@withContext when (error.code) {
                404 -> UpdateResult.Inaccessible
                403, 429 -> UpdateResult.RateLimited
                else -> UpdateResult.Failed
            }
        } catch (_: IOException) {
            return@withContext UpdateResult.Failed
        } catch (_: JSONException) {
            return@withContext UpdateResult.Failed
        } catch (_: SecurityException) {
            return@withContext UpdateResult.Failed
        }
        val newest = latest ?: return@withContext UpdateResult.NoTags
        if (order.compare(newest, installed) > 0) UpdateResult.Available(newest.tag)
        else UpdateResult.Current(newest.tag.takeIf { order.compare(newest, installed) == 0 })
    }

    internal class HttpError(val code: Int) : IOException()

    private fun fetchTags(page: Int) = JSONArray(request("tags?per_page=$PAGE_SIZE&page=$page"))

    suspend fun release(tag: String, save: (String) -> Unit = {}): ReleaseInfo = withContext(Dispatchers.IO) {
        require(stable.matches(tag))
        val raw = request("releases/tags/$tag")
        parseRelease(tag, JSONObject(raw)).also { save(raw) }
    }

    internal fun parseRelease(tag: String, json: JSONObject): ReleaseInfo {
        if (!stable.matches(tag) || json.getString("tag_name") != tag || json.optBoolean("draft")) {
            throw JSONException("Unexpected release")
        }
        val notes = if (json.isNull("body")) "" else json.getString("body").trim()
        val assets = json.getJSONArray("assets")
        val apks = buildList {
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.optString("name")
                val size = asset.optLong("size")
                if (!Regex("""[A-Za-z0-9_-][A-Za-z0-9._-]*\.apk""").matches(name) || size <= 0 ||
                    asset.optString("state") != "uploaded") continue
                // Only accept a public asset from the exact repository and tag we just checked.
                val url = "https://github.com/$REPO/releases/download/$tag/$name"
                val digest = asset.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
                if (asset.optString("browser_download_url") == url) {
                    add(UpdateApk(name, url, size, digest, asset.optLong("id")))
                }
            }
        }
        return ReleaseInfo(notes, apks.find { it.name == "FlyKit-$tag.apk" } ?: apks.singleOrNull())
    }

    private fun request(path: String): String {
        val url = URL("https://api.github.com/repos/$REPO/$path")
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "FlyKit")
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw HttpError(code)
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
