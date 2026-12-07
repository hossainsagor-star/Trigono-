package com.trigono.app.download

import com.trigono.app.storage.UserStorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Native Kotlin download manager saving exclusively inside storage/user/.
 * Never uses Android's public Download directory or system DownloadManager.
 */
class NativeDownloadManager(
    private val userStorageManager: UserStorageManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tasks = ConcurrentHashMap<String, DownloadRecord>()

    data class DownloadRecord(
        val downloadId: String,
        val url: String,
        val virtualDestination: String,
        @Volatile var status: String,
        @Volatile var bytesDownloaded: Long,
        @Volatile var totalBytes: Long,
        @Volatile var error: String?,
        var job: Job? = null
    )

    fun start(rawUrl: String, rawDestination: String?): JSONObject {
        val urlStr = rawUrl.trim()
        val parsedUrl = try {
            URL(urlStr)
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid download URL")
        }
        val scheme = parsedUrl.protocol.lowercase()
        if (scheme != "https" && scheme != "http") {
            throw IllegalArgumentException("Only http and https URLs are permitted")
        }

        val urlFilename = parsedUrl.path.substringAfterLast('/').ifBlank { "download.bin" }
        val targetFile = userStorageManager.resolveDownloadFile(rawDestination, urlFilename)
        val virtualDest = userStorageManager.toVirtualPath(targetFile)
        val downloadId = "dl_${UUID.randomUUID().toString().replace("-", "").take(12)}"

        val record = DownloadRecord(
            downloadId = downloadId,
            url = urlStr,
            virtualDestination = virtualDest,
            status = "queued",
            bytesDownloaded = 0L,
            totalBytes = -1L,
            error = null
        )
        tasks[downloadId] = record

        val job = scope.launch {
            executeDownload(record, targetFile)
        }
        record.job = job

        return record.toJson()
    }

    fun cancel(downloadId: String): JSONObject {
        val cleanId = downloadId.trim()
        val record = tasks[cleanId]
            ?: throw IllegalArgumentException("Unknown downloadId: $cleanId")
        if (record.status == "queued" || record.status == "downloading") {
            record.status = "cancelled"
            record.job?.cancel()
        }
        return record.toJson()
    }

    fun status(downloadId: String): JSONObject {
        val cleanId = downloadId.trim()
        val record = tasks[cleanId]
            ?: throw IllegalArgumentException("Unknown downloadId: $cleanId")
        return record.toJson()
    }

    private suspend fun executeDownload(record: DownloadRecord, targetFile: File) {
        val tempFile = File(targetFile.parentFile, ".${targetFile.name}.${record.downloadId}.part")
        var activeConn: HttpURLConnection? = null
        try {
            record.status = "downloading"
            var currentUrl = record.url
            var redirects = 0

            while (redirects < 5) {
                if (!scope.isActive || record.status == "cancelled") return
                val url = URL(currentUrl)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    requestMethod = "GET"
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrBlank()) {
                        throw IllegalStateException("Redirect missing Location header")
                    }
                    val nextUrl = URL(url, loc)
                    val proto = nextUrl.protocol.lowercase()
                    if (proto != "https" && proto != "http") {
                        throw SecurityException("Blocked unsafe redirect scheme: $proto")
                    }
                    currentUrl = nextUrl.toString()
                    redirects++
                    continue
                }
                activeConn = conn
                break
            }

            val conn = activeConn ?: throw IllegalStateException("Too many redirects")
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP error $code")
            }

            record.totalBytes = conn.contentLengthLong
            targetFile.parentFile?.mkdirs()

            BufferedInputStream(conn.inputStream).use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var totalRead = 0L
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        if (!scope.isActive || record.status == "cancelled") {
                            tempFile.delete()
                            return
                        }
                        output.write(buffer, 0, read)
                        totalRead += read
                        record.bytesDownloaded = totalRead
                    }
                    output.fd.sync()
                }
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            record.status = "completed"
        } catch (ex: Exception) {
            tempFile.delete()
            if (record.status != "cancelled") {
                record.status = "failed"
                record.error = ex.message ?: "Download failed"
            }
        } finally {
            activeConn?.disconnect()
        }
    }

    private fun DownloadRecord.toJson(): JSONObject {
        val progress = if (totalBytes > 0L) {
            ((bytesDownloaded.toDouble() / totalBytes.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        } else if (status == "completed") {
            100.0
        } else {
            0.0
        }
        return JSONObject().apply {
            put("downloadId", downloadId)
            put("url", url)
            put("destination", virtualDestination)
            put("status", status)
            put("bytesDownloaded", bytesDownloaded)
            put("totalBytes", totalBytes)
            put("progress", progress)
            put("error", error ?: JSONObject.NULL)
        }
    }
}
