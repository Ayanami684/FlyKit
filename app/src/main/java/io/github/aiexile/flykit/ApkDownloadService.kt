package io.github.aiexile.flykit

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ApkDownloadService : JobService() {
    private val scope = CoroutineScope(Dispatchers.Main)
    private var task: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val data = params.extras
        val apk = UpdateApk(data.getString("name") ?: return false, data.getString("url") ?: return false,
            data.getLong("size"), data.getString("digest"), data.getLong("id"))
        if (GitHubUpdates.installed(apk.tag)) return false
        task = scope.launch {
            val retry = withContext(Dispatchers.IO) {
                ApkDownloads.transfer.withLock {
                    if (!ApkDownloads.isScheduled(this@ApkDownloadService, apk, data.getString("request"))) {
                        return@withLock false
                    }
                    val checkActive = {
                        ensureActive()
                        if (ApkDownloads.isCancelling(apk)) throw CancellationException("Download cancelled")
                    }
                    var failed = false
                    try {
                        ApkDownloads.progress(this@ApkDownloadService, apk, true)
                        val file = ApkDownloads.partial(this@ApkDownloadService, apk)
                        val digest = ApkTransfer.download(apk, file, checkActive = checkActive)
                        checkActive()
                        ApkDownloads.publish(this@ApkDownloadService, apk, file, digest, checkActive)
                        false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        checkActive()
                        failed = true
                        e is IOException
                    } finally {
                        ApkDownloads.progress(this@ApkDownloadService, apk, false, failed)
                    }
                }
            }
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        task?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

class UpdateInstalledReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ApkDownloads.cleanup(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}
