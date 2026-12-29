package io.github.aiexile.flykit

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal object ApkTransfer {
    fun sha256(stream: InputStream, checkActive: () -> Unit = {}): String {
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        while (true) {
            checkActive()
            val n = stream.read(buffer)
            if (n < 0) break
            hash.update(buffer, 0, n)
        }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun download(apk: UpdateApk, file: File, checkActive: () -> Unit = {}, open: (URL) -> HttpURLConnection = {
        it.openConnection() as HttpURLConnection
    }): String {
        val context = currentCoroutineContext()
        fun checkDownloadActive() {
            context.ensureActive()
            checkActive()
        }
        checkDownloadActive()
        val validator = File(file.path + ".etag")
        if (file.length() > apk.size) file.delete()
        if (file.length() != apk.size) {
            val offset = file.length()
            val previous = if (validator.exists()) validator.readText() else ""
            val connection = open(URL(apk.url))
            try {
                connection.connectTimeout = 12000
                connection.readTimeout = 15000
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("User-Agent", "FlyKit")
                if (offset > 0) {
                    connection.setRequestProperty("Range", "bytes=$offset-")
                    if (previous.isNotBlank()) connection.setRequestProperty("If-Range", previous)
                }
                val code = connection.responseCode
                checkDownloadActive()
                val etag = connection.getHeaderField("ETag").orEmpty()
                when (code) {
                    200 -> Unit // Range ignored or entity changed. Truncate before writing the full response.
                    206 -> {
                        val range = connection.getHeaderField("Content-Range")
                        if (range != "bytes $offset-${apk.size - 1}/${apk.size}" ||
                            (previous.isNotBlank() && etag.isNotBlank() && previous != etag)) {
                            file.delete()
                            validator.delete()
                            throw IOException("Inconsistent range")
                        }
                    }
                    416 -> {
                        file.delete()
                        validator.delete()
                        throw IOException("Invalid offset")
                    }
                    408, 429, in 500..599 -> throw IOException("Download HTTP $code")
                    else -> error("Download HTTP $code")
                }
                connection.inputStream.use { input ->
                    java.io.FileOutputStream(file, code == 206).use { output ->
                        if (code == 200 || etag.isNotEmpty()) validator.writeText(etag)
                        val buffer = ByteArray(65536)
                        var bytes = if (code == 206) offset else 0L
                        while (true) {
                            checkDownloadActive()
                            val n = input.read(buffer)
                            checkDownloadActive()
                            if (n < 0) break
                            bytes += n
                            if (bytes > apk.size) throw IOException("Oversize APK")
                            output.write(buffer, 0, n)
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
        }
        if (file.length() != apk.size) throw IOException("Incomplete APK")
        val digest = file.inputStream().use { sha256(it, ::checkDownloadActive) }
        validator.delete()
        if (apk.digest != null && !apk.digest.equals(digest, ignoreCase = true)) {
            file.delete()
            throw IOException("Invalid APK digest")
        }
        return digest
    }
}
