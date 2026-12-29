package io.github.aiexile.flykit

import android.app.job.JobScheduler
import android.content.Context
import io.github.aiexile.flykit.ui.UpdateSession
import java.io.File
import java.net.SocketTimeoutException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class GitHubUpdatesTest {
    private fun tags(vararg names: String) = JSONArray().apply {
        names.forEach { put(JSONObject().put("name", it)) }
    }

    private val tag = "v0.8.0"
    private val name = "FlyKit-$tag.apk"
    private val url = "https://github.com/Ayanami684/FlyKit/releases/download/$tag/$name"
    private fun asset(file: String = name) = JSONObject().put("name", file).put("size", 1000)
        .put("state", "uploaded").put("browser_download_url", url.substringBeforeLast('/') + "/" + file)
    private fun release(vararg files: JSONObject) = JSONObject().put("tag_name", tag)
        .put("assets", JSONArray(files.toList())).put("body", "新的手势\n修复问题\n")

    @Test fun readsReleaseNotesAndSelectsTheWorkflowApk() {
        val data = release(asset("notes.txt"), asset("debug.apk"), asset())
        assertEquals(ReleaseInfo("新的手势\n修复问题", UpdateApk(name, url, 1000)), GitHubUpdates.parseRelease(tag, data))
        assertEquals(ReleaseInfo("", null), GitHubUpdates.parseRelease(tag, release().put("body", JSONObject.NULL)))
    }

    @Test fun rejectsUnrelatedOrIncompleteDownloads() {
        assertThrows(org.json.JSONException::class.java) { GitHubUpdates.parseRelease("v0.9.0", release(asset())) }
        val data = release(asset().put("browser_download_url", "https://example.org/app.apk"),
            asset("../other.apk"), asset().put("state", "new"), asset().put("size", 0))
        assertEquals(null, GitHubUpdates.parseRelease(tag, data).apk)
        assertEquals(null, GitHubUpdates.parseRelease(tag, release(asset("a.apk"), asset("b.apk"))).apk)
    }

    @Test fun pausedTaskRetainsItsOffsetAndCanBeRescheduled() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val apk = UpdateApk(name, url, 1000)
        val scheduler = app.getSystemService(JobScheduler::class.java)!!
        val file = ApkDownloads.partial(app, apk)
        assertEquals(DownloadState.Ready, ApkDownloads.status(app, apk))
        ApkDownloads.start(app, apk)
        ApkDownloads.start(app, apk)
        assertEquals(1, scheduler.allPendingJobs.count { it.id == ApkDownloads.JOB })
        file.writeBytes(ByteArray(350))
        assertEquals(DownloadState.Running(35, waiting = true), ApkDownloads.status(app, apk))
        ApkDownloads.pause(app, apk)
        assertEquals(DownloadState.Paused(35), ApkDownloads.status(app, apk))
        ApkDownloads.start(app, apk)
        assertEquals(350L, file.length())
        assertEquals(DownloadState.Running(35, waiting = true), ApkDownloads.status(app, apk))
    }

    @Test fun cancelledTaskLosesItsPartialFilesAndRestartsFromZero() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val apk = UpdateApk(name, url, 1000)
        val scheduler = app.getSystemService(JobScheduler::class.java)!!
        ApkDownloads.start(app, apk)
        val request = scheduler.getPendingJob(ApkDownloads.JOB)!!.extras.getString("request")
        val file = ApkDownloads.partial(app, apk)
        val validator = File(file.path + ".etag")
        file.writeBytes(ByteArray(350))
        validator.writeText("asset1")
        ApkDownloads.progress(app, apk, true)
        assertEquals(DownloadState.Running(35), ApkDownloads.status(app, apk))

        ApkDownloads.cancel(app, apk)
        assertNull(scheduler.getPendingJob(ApkDownloads.JOB))
        assertFalse(file.exists())
        assertFalse(validator.exists())
        assertEquals(DownloadState.Ready, ApkDownloads.status(app, apk))
        ApkDownloads.start(app, apk)
        assertFalse(ApkDownloads.isScheduled(app, apk, request))
        assertEquals(DownloadState.Running(0, waiting = true), ApkDownloads.status(app, apk))
    }

    @Test fun cancellingPausedTaskDoesNotStopAnotherVersion() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val apk = UpdateApk(name, url, 1000)
        val other = apk.copy(url = url.replace(tag, "v0.9.0"))
        ApkDownloads.start(app, apk)
        ApkDownloads.partial(app, apk).writeBytes(ByteArray(350))
        ApkDownloads.pause(app, apk)
        ApkDownloads.start(app, other)
        ApkDownloads.cancel(app, apk)
        assertEquals(DownloadState.Ready, ApkDownloads.status(app, apk))
        assertEquals(DownloadState.Running(0, waiting = true), ApkDownloads.status(app, other))
    }

    @Test fun skippedTagStaysHiddenOnRelaunchAndNewTagsStillShow() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        var checked: UpdateResult = UpdateResult.Available(tag)
        fun session() = UpdateSession(app, check = { checked }, loadRelease = { version, save ->
            val raw = release().put("tag_name", version)
            save(raw.toString())
            GitHubUpdates.parseRelease(version, raw)
        })
        val first = session()
        first.refresh()
        assertEquals(tag, first.advertised)
        first.skip(tag)
        assertNull(first.advertised)

        val relaunched = session()
        relaunched.refresh()
        assertNull(relaunched.advertised)
        assertEquals(tag, relaunched.available)
        assertEquals(tag, relaunched.tag)
        assertTrue(relaunched.release?.notes?.isNotBlank() == true)

        checked = UpdateResult.Failed
        relaunched.refresh()
        assertTrue(relaunched.fromCache)
        assertEquals(tag, relaunched.available)
        assertNull(relaunched.advertised)
        relaunched.unskip(tag)
        assertEquals(tag, relaunched.advertised)
        relaunched.skip(tag)
        checked = UpdateResult.Available("v0.9.0")
        relaunched.refresh()
        assertEquals("v0.9.0", relaunched.advertised)
    }

    @Test fun cleanupRequiresInstalledVersionAndUnchangedFile() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences("apk_downloads", Context.MODE_PRIVATE)
        val resolver = shadowOf(app.contentResolver)
        fun track(id: Int, version: String, contents: String) {
            val uri = android.net.Uri.parse("content://media/external/downloads/$id")
            resolver.registerInputStream(uri, contents.byteInputStream())
            val record = JSONObject().put("tag", version).put("uri", uri.toString())
                .put("sha256", ApkTransfer.sha256("original".byteInputStream()))
            prefs.edit().putString("saved:$id", record.toString()).apply()
        }
        track(1, "v${BuildConfig.VERSION_NAME}", "original")
        track(2, "v999.0.0", "original")
        track(3, "0.1.0", "replaced")
        ApkDownloads.cleanup(app)
        assertEquals(listOf("content://media/external/downloads/1"),
            resolver.deleteStatements.map { it.uri.toString() })
        assertTrue(prefs.contains("saved:2"))
    }

    @Test fun comparesNumbersAndPreservesTheOriginalTag() = runBlocking {
        val result = GitHubUpdates.check("0.7.9") {
            JSONArray("""[{"name":"0.7.8"},{"name":"v0.7.10"},{"name":"v1.0.0-rc1"},{"name":"0.7.9"}]""")
        }
        assertEquals(UpdateResult.Available("v0.7.10"), result)
        assertEquals(UpdateResult.Current("v0.7.10"), GitHubUpdates.check("0.7.10") { tags("v0.7.10", "0.7.9") })
        assertEquals(UpdateResult.Current(null), GitHubUpdates.check("1.0.0") { tags("0.99.99") })
    }

    @Test fun checksAllPagesBeforeSelectingTheHighestVersion() = runBlocking {
        val result = GitHubUpdates.check("0.7.10") { page ->
            when (page) {
                1 -> tags(*Array(100) { "v0.7.$it" })
                2 -> tags("0.10.0", "0.9.1")
                else -> error("Unexpected page $page")
            }
        }
        assertEquals(UpdateResult.Available("0.10.0"), result)
    }

    @Test fun distinguishesMissingTagsFromNoUpdate() = runBlocking {
        assertEquals(UpdateResult.NoTags, GitHubUpdates.check { tags() })
        assertEquals(UpdateResult.NoTags, GitHubUpdates.check {
            tags("nightly", "1.0.0-beta", "v12345678901234.0.0", "feature/2.0.0")
        })
    }

    @Test fun doesNotReportSuccessForNetworkOrResponseErrors() = runBlocking {
        assertEquals(UpdateResult.Inaccessible, GitHubUpdates.check { throw GitHubUpdates.HttpError(404) })
        assertEquals(UpdateResult.RateLimited, GitHubUpdates.check { throw GitHubUpdates.HttpError(429) })
        assertEquals(UpdateResult.Failed, GitHubUpdates.check { throw SocketTimeoutException() })
        assertEquals(UpdateResult.Failed, GitHubUpdates.check { JSONArray("[{}]") })
        assertEquals(UpdateResult.Failed, GitHubUpdates.check { page ->
            if (page == 1) tags(*Array(100) { "1.0.$it" }) else throw GitHubUpdates.HttpError(500)
        })
    }
}
