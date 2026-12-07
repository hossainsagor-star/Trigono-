package com.trigono.app.runtime

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.trigono.app.BuildConfig
import com.trigono.app.bridge.TrigonoApiBridge
import com.trigono.app.model.XpcManifest
import com.trigono.app.storage.StoragePaths
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import kotlin.math.min

/**
 * Configures and manages the local Android WebView OS runtime.
 * Serves storage/os/installed/ strictly through https://trigono.appassets.local/
 * with HTTP 206 byte-range support for audio/video media and blocks external navigation.
 */
class OsRuntimeManager(
    private val storagePaths: StoragePaths,
    private val bridge: TrigonoApiBridge,
    private val onRuntimeError: (String) -> Unit
) {
    private var webView: WebView? = null
    private var loadedSignatureKey: String? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun createOrReuseWebView(context: android.content.Context): WebView {
        webView?.let { return it }

        val created = WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
            overScrollMode = WebView.OVER_SCROLL_NEVER

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false
                allowContentAccess = false
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                useWideViewPort = true
                loadWithOverviewMode = true
            }

            bridge.attachToWebView(this)
            webChromeClient = WebChromeClient()
            webViewClient = LocalOsWebViewClient()
        }

        webView = created
        return created
    }

    fun loadInstalledOs(manifest: XpcManifest, releaseId: String = "") {
        val wv = webView ?: return
        val key = "${manifest.name}:${manifest.version}:$releaseId:${manifest.start}"
        if (loadedSignatureKey == key && wv.url != null) {
            return
        }
        loadedSignatureKey = key
        val startPath = manifest.start.trimStart('/')
        val entryUrl = "https://${BuildConfig.LOCAL_OS_HOST}/$startPath"
        bridge.isLocalOriginAuthorized = true
        wv.loadUrl(entryUrl)
    }

    fun reloadCurrentOs(manifest: XpcManifest, releaseId: String = "") {
        loadedSignatureKey = null
        loadInstalledOs(manifest, releaseId)
    }

    fun handleBackPress(): Boolean {
        val wv = webView ?: return false
        return if (wv.canGoBack()) {
            wv.goBack()
            true
        } else {
            false
        }
    }

    fun onResume() {
        webView?.onResume()
    }

    fun onPause() {
        webView?.onPause()
    }

    fun destroy() {
        bridge.detach()
        webView?.let { wv ->
            wv.stopLoading()
            wv.removeJavascriptInterface("TrigonoNative")
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
        webView = null
        loadedSignatureKey = null
    }

    private inner class LocalOsWebViewClient : WebViewClient() {

        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val uri = request?.url ?: return true
            val isAuthorized = isLocalOsUri(uri)
            // Block any navigation outside the installed OS origin
            return !isAuthorized
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            val parsed = url?.let { Uri.parse(it) }
            val authorized = parsed != null && isLocalOsUri(parsed)
            bridge.isLocalOriginAuthorized = authorized
            if (authorized && view != null) {
                bridge.injectBootstrap(view)
            }
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            val parsed = url?.let { Uri.parse(it) }
            if (parsed != null && isLocalOsUri(parsed) && view != null) {
                bridge.injectBootstrap(view)
            }
        }

        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?
        ): WebResourceResponse? {
            val uri = request?.url ?: return null
            if (!isLocalOsUri(uri)) {
                return null
            }

            val rawPath = uri.path?.trimStart('/') ?: ""
            if (rawPath.isEmpty() || rawPath.contains("..")) {
                return notFoundResponse()
            }

            val installedRoot = storagePaths.osInstalledDir.canonicalFile
            val targetFile = File(installedRoot, rawPath).canonicalFile
            if (!storagePaths.isInsideDirectory(targetFile, installedRoot) ||
                !targetFile.exists() ||
                !targetFile.isFile
            ) {
                return notFoundResponse()
            }

            val mimeType = resolveMimeType(targetFile)
            val rangeHeader = request.requestHeaders?.entries
                ?.firstOrNull { it.key.equals("Range", ignoreCase = true) }
                ?.value

            return if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=")) {
                servePartialRange(targetFile, mimeType, rangeHeader)
            } else {
                serveFullFile(targetFile, mimeType)
            }
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame == true) {
                onRuntimeError(error?.description?.toString() ?: "OS runtime failed to load")
            }
        }

        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?
        ): Boolean {
            onRuntimeError("OS rendering process terminated unexpectedly")
            return true
        }
    }

    private fun isLocalOsUri(uri: Uri): Boolean {
        return uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals(BuildConfig.LOCAL_OS_HOST, ignoreCase = true)
    }

    private fun serveFullFile(file: File, mimeType: String): WebResourceResponse {
        val length = file.length()
        val headers = mapOf(
            "Accept-Ranges" to "bytes",
            "Content-Length" to length.toString(),
            "Cache-Control" to "no-store"
        )
        return WebResourceResponse(
            mimeType,
            "UTF-8",
            200,
            "OK",
            headers,
            FileInputStream(file)
        )
    }

    private fun servePartialRange(
        file: File,
        mimeType: String,
        rangeHeader: String
    ): WebResourceResponse {
        val fileLength = file.length()
        val spec = rangeHeader.removePrefix("bytes=").trim()
        val dashIdx = spec.indexOf('-')
        if (dashIdx < 0) return serveFullFile(file, mimeType)

        val startStr = spec.substring(0, dashIdx).trim()
        val endStr = spec.substring(dashIdx + 1).trim()

        val start = if (startStr.isEmpty()) {
            val suffix = endStr.toLongOrNull() ?: return serveFullFile(file, mimeType)
            (fileLength - suffix).coerceAtLeast(0L)
        } else {
            startStr.toLongOrNull() ?: return serveFullFile(file, mimeType)
        }

        val end = if (endStr.isEmpty()) {
            fileLength - 1L
        } else {
            min(endStr.toLongOrNull() ?: (fileLength - 1L), fileLength - 1L)
        }

        if (start > end || start >= fileLength) {
            return WebResourceResponse(
                "text/plain",
                "UTF-8",
                416,
                "Range Not Satisfiable",
                mapOf("Content-Range" to "bytes */$fileLength"),
                ByteArrayInputStream(ByteArray(0))
            )
        }

        val contentLength = (end - start) + 1L
        val headers = mapOf(
            "Accept-Ranges" to "bytes",
            "Content-Range" to "bytes $start-$end/$fileLength",
            "Content-Length" to contentLength.toString(),
            "Cache-Control" to "no-store"
        )

        return WebResourceResponse(
            mimeType,
            "UTF-8",
            206,
            "Partial Content",
            headers,
            BoundedFileInputStream(file, start, contentLength)
        )
    }

    private fun notFoundResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            404,
            "Not Found",
            emptyMap(),
            ByteArrayInputStream("Not Found".toByteArray())
        )
    }

    private fun resolveMimeType(file: File): String {
        return when (val ext = file.extension.lowercase()) {
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "js", "mjs" -> "application/javascript"
            "json" -> "application/json"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "woff2" -> "font/woff2"
            "woff" -> "font/woff"
            "ttf" -> "font/ttf"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: "application/octet-stream"
        }
    }

    private class BoundedFileInputStream(
        file: File,
        startOffset: Long,
        private var remaining: Long
    ) : InputStream() {
        private val raf = RandomAccessFile(file, "r").apply {
            seek(startOffset)
        }

        override fun read(): Int {
            if (remaining <= 0L) return -1
            val b = raf.read()
            if (b != -1) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            val toRead = min(len.toLong(), remaining).toInt()
            val count = raf.read(b, off, toRead)
            if (count > 0) remaining -= count
            return count
        }

        override fun close() {
            raf.close()
        }
    }
}
