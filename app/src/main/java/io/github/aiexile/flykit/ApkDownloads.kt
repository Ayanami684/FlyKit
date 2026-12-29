package io.github.aiexile.flykit

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.PersistableBundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.edit
import androidx.core.net.toUri
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal sealed interface DownloadState {
    data object Ready : DownloadState
    data object Cancelling : DownloadState
    data class Running(val percent: Int, val waiting: Boolean = false) : DownloadState
    data class Paused(val percent: Int) : DownloadState
    data class Saved(val uri: Uri) : DownloadState
    data object Failed : DownloadState
}

internal object ApkDownloads {
    const val JOB = 710
    private const val MIME = "application/vnd.android.package-archive"
    val transfer = Mutex()
    private val cancelling = ConcurrentHashMap.newKeySet<String>()
    private fun prefs(context: Context) = context.getSharedPreferences("apk_downloads", Context.MODE_PRIVATE)
    private fun scheduler(context: Context) = checkNotNull(context.getSystemService(JobScheduler::class.java))
    fun partial(context: Context, apk: UpdateApk) = File(context.noBackupFilesDir, "update-${apk.key}.part.apk")

    suspend fun status(context: Context, apk: UpdateApk): DownloadState = withContext(Dispatchers.IO) {
        if (apk.key in cancelling) return@withContext DownloadState.Cancelling
        val store = prefs(context)
        val saved = store.getString("saved:${apk.key}", null)
        if (saved != null) {
            val uri = JSONObject(saved).getString("uri").toUri()
            try {
                context.contentResolver.openFileDescriptor(uri, "r")?.use {
                    if (it.statSize == apk.size) return@withContext DownloadState.Saved(uri)
                }
            } catch (_: FileNotFoundException) { /* removed in Files */ }
            store.edit { remove("saved:${apk.key}") }
        }
        val bytes = partial(context, apk).length()
        val percent = (100 * bytes / apk.size).coerceIn(0, 99).toInt()
        val job = scheduler(context).getPendingJob(JOB)
        when {
            job?.extras?.getString("key") == apk.key ->
                DownloadState.Running(percent, store.getString("running", null) != apk.key)
            bytes > 0 -> DownloadState.Paused(percent)
            store.getString("failed", null) == apk.key -> DownloadState.Failed
            else -> DownloadState.Ready
        }
    }

    fun start(context: Context, apk: UpdateApk) {
        if (apk.key in cancelling) return
        val scheduler = scheduler(context)
        if (scheduler.getPendingJob(JOB)?.extras?.getString("key") == apk.key) return
        val extras = PersistableBundle().apply {
            putString("key", apk.key)
            putString("request", UUID.randomUUID().toString())
            putString("name", apk.name)
            putString("url", apk.url)
            putLong("size", apk.size)
            putString("digest", apk.digest)
            putLong("id", apk.assetId)
        }
        prefs(context).edit { remove("failed"); remove("running") }
        val job = JobInfo.Builder(JOB, ComponentName(context, ApkDownloadService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setBackoffCriteria(10000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .setExtras(extras).build()
        check(scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS)
    }

    fun pause(context: Context, apk: UpdateApk) {
        val scheduler = scheduler(context)
        if (scheduler.getPendingJob(JOB)?.extras?.getString("key") == apk.key) scheduler.cancel(JOB)
    }

    fun isScheduled(context: Context, apk: UpdateApk, request: String?): Boolean {
        val extras = scheduler(context).getPendingJob(JOB)?.extras ?: return false
        return apk.key !in cancelling && extras.getString("key") == apk.key && extras.getString("request") == request
    }

    fun isCancelling(apk: UpdateApk) = apk.key in cancelling

    suspend fun cancel(context: Context, apk: UpdateApk) {
        if (!cancelling.add(apk.key)) return
        try {
            withContext(Dispatchers.IO + NonCancellable) {
                pause(context, apk)
                // The service may still be closing its streams after JobScheduler cancels it.
                transfer.withLock {
                    val file = partial(context, apk)
                    for (path in listOf(file, File(file.path + ".etag"))) {
                        if (!path.delete() && path.exists()) throw IOException("Unable to remove partial download")
                    }
                    val store = prefs(context)
                    store.edit {
                        for (key in listOf("running", "failed")) {
                            if (store.getString(key, null) == apk.key) remove(key)
                        }
                    }
                }
            }
        } finally {
            cancelling.remove(apk.key)
        }
    }

    fun progress(context: Context, apk: UpdateApk, running: Boolean, failed: Boolean = false) {
        val store = prefs(context)
        store.edit {
            if (running) putString("running", apk.key)
            else if (store.getString("running", null) == apk.key) remove("running")
            if (failed) putString("failed", apk.key)
        }
    }

    fun publish(context: Context, apk: UpdateApk, file: File, digest: String, checkActive: () -> Unit) {
        val archive = context.packageManager.getPackageArchiveInfo(file.path, 0)
        if (archive == null || archive.packageName != context.packageName ||
            archive.versionName != apk.tag.trimStart('v', 'V') || archive.longVersionCode <= BuildConfig.VERSION_CODE) {
            file.delete()
            error("Unexpected APK")
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, apk.name)
            put(MediaStore.MediaColumns.MIME_TYPE, MIME)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { output ->
                file.inputStream().use { input ->
                    val buffer = ByteArray(65536)
                    var bytes = 0L
                    while (true) {
                        checkActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        bytes += count
                    }
                    check(bytes == apk.size)
                }
            }
            checkActive()
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) == 1)
            checkActive()
            val record = JSONObject().put("uri", uri.toString()).put("tag", apk.tag).put("sha256", digest)
            prefs(context).edit(commit = true) { putString("saved:${apk.key}", record.toString()) }
            file.delete()
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    fun install(context: Context, uri: Uri) {
        val intent = if (context.packageManager.canRequestPackageInstalls()) {
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, MIME).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
        }
        context.startActivity(intent)
    }

    // An installation request can be cancelled. Only the installed version authorizes cleanup.
    fun cleanup(context: Context) {
        val store = prefs(context)
        val resolver = context.contentResolver
        val incomplete = Regex("""update-([vV]?\d+\.\d+\.\d+)-\d+-\d+\.part\.apk(?:\.etag)?""")
        for (file in context.noBackupFilesDir.listFiles().orEmpty()) {
            val match = incomplete.matchEntire(file.name) ?: continue
            if (GitHubUpdates.installed(match.groupValues[1])) file.delete()
        }
        for ((key, value) in store.all) {
            if (!key.startsWith("saved:") || value !is String) continue
            try {
                val record = JSONObject(value)
                if (!GitHubUpdates.installed(record.getString("tag"))) continue
                val uri = record.getString("uri").toUri()
                if (uri.authority != MediaStore.AUTHORITY) continue
                val actual = resolver.openInputStream(uri)?.use { ApkTransfer.sha256(it) } ?: continue
                if (actual == record.getString("sha256")) resolver.delete(uri, null, null)
                store.edit { remove(key) }
            } catch (_: FileNotFoundException) {
                store.edit { remove(key) }
            } catch (_: Exception) {
                // Retry on the next launch if shared storage is temporarily unavailable.
            }
        }
    }
}
