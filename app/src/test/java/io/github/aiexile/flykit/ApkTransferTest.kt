package io.github.aiexile.flykit

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkTransferTest {
    @get:Rule val temp = TemporaryFolder()
    private val url = "https://github.com/Ayanami684/FlyKit/releases/download/v0.8.0/FlyKit-v0.8.0.apk"
    private val apk = UpdateApk("FlyKit-v0.8.0.apk", url, 6, ApkTransfer.sha256("abcdef".byteInputStream()))

    private inner class Response(val status: Int, val data: String, val range: String? = null) :
        HttpURLConnection(URL(url)) {
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getInputStream() = data.byteInputStream()
        override fun getResponseCode() = status
        override fun getHeaderField(name: String?) = when (name) {
            "Content-Range" -> range
            "ETag" -> "asset1"
            else -> null
        }
    }

    @Test fun interruptedDownloadResumesFromLastByteAndChecksDigest() {
        val file = temp.newFile()
        assertThrows(IOException::class.java) {
            runBlocking { ApkTransfer.download(apk, file) { Response(200, "abc") } }
        }
        assertEquals("abc", file.readText())
        val next = Response(206, "def", "bytes 3-5/6")
        val digest = runBlocking { ApkTransfer.download(apk, file) { next } }
        assertEquals("bytes=3-", next.getRequestProperty("Range"))
        assertEquals("asset1", next.getRequestProperty("If-Range"))
        assertEquals("abcdef", file.readText())
        assertEquals(apk.digest, digest)
    }

    @Test fun fullResponseReplacesPartialFile() {
        val file = temp.newFile()
        file.writeText("old")
        runBlocking { ApkTransfer.download(apk, file) { Response(200, "abcdef") } }
        assertEquals("abcdef", file.readText())
    }

    @Test fun cancelledDownloadDoesNotWriteAfterAReadUnblocks() {
        val file = temp.newFile()
        var cancelled = false
        val response = object : HttpURLConnection(URL(url)) {
            override fun connect() {}
            override fun disconnect() {}
            override fun usingProxy() = false
            override fun getResponseCode() = 200
            override fun getInputStream() = object : java.io.InputStream() {
                override fun read(): Int {
                    cancelled = true
                    return 'a'.code
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    buffer[offset] = read().toByte()
                    return 1
                }
            }
        }
        assertThrows(CancellationException::class.java) {
            runBlocking {
                ApkTransfer.download(apk, file, checkActive = {
                    if (cancelled) throw CancellationException()
                }) { response }
            }
        }
        assertEquals(0L, file.length())
    }

    @Test fun rejectsIncorrectOffsetAndCorruptContent() {
        val file = temp.newFile()
        file.writeText("abc")
        assertThrows(IOException::class.java) {
            runBlocking { ApkTransfer.download(apk, file) { Response(206, "def", "bytes 2-4/6") } }
        }
        assertFalse(file.exists())
        assertThrows(IOException::class.java) {
            runBlocking { ApkTransfer.download(apk, file) { Response(200, "badapk") } }
        }
        assertFalse(file.exists())
    }
}
