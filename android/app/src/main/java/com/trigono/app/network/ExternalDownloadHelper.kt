package com.trigono.app.network

import android.net.Uri
import java.net.HttpURLConnection
import java.net.URL

/**
 * Normalizes common external file-hosting URLs into direct binary download URLs
 * and opens HttpURLConnection with standard browser headers, redirect cookie forwarding,
 * and automatic Referer fallback for CDN/WAF-protected hosts that return HTTP 403 to default Dalvik clients.
 */
object ExternalDownloadHelper {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val MAX_REDIRECTS = 10

    fun normalizeDirectDownloadUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val uri = try {
            Uri.parse(trimmed)
        } catch (_: Exception) {
            return trimmed
        }
        val host = uri.host?.lowercase() ?: return trimmed

        // Google Drive share / uc links -> direct usercontent download endpoint
        if (host == "drive.google.com" || host == "docs.google.com") {
            val pathSegments = uri.pathSegments
            val fileIdFromPath = if (pathSegments.size >= 3 && pathSegments[0] == "file" && pathSegments[1] == "d") {
                pathSegments[2]
            } else {
                null
            }
            val fileId = fileIdFromPath ?: uri.getQueryParameter("id")
            if (!fileId.isNullOrBlank()) {
                return "https://drive.usercontent.google.com/download?id=${Uri.encode(fileId)}&export=download&confirm=t"
            }
        }

        // Dropbox share links -> force dl=1
        if (host == "www.dropbox.com" || host == "dropbox.com") {
            val builder = uri.buildUpon().clearQuery()
            uri.queryParameterNames.forEach { key ->
                if (key != "dl") {
                    uri.getQueryParameters(key).forEach { value ->
                        builder.appendQueryParameter(key, value)
                    }
                }
            }
            builder.appendQueryParameter("dl", "1")
            return builder.build().toString()
        }

        // GitHub blob page -> raw file URL
        if (host == "github.com") {
            val segments = uri.pathSegments
            if (segments.size >= 5 && segments[2] == "blob") {
                val owner = segments[0]
                val repo = segments[1]
                val rest = segments.drop(3).joinToString("/")
                return "https://raw.githubusercontent.com/$owner/$repo/$rest"
            }
        }

        return trimmed
    }

    fun openDownloadConnection(
        rawUrl: String,
        isCancelled: () -> Boolean
    ): HttpURLConnection {
        val normalizedUrl = normalizeDirectDownloadUrl(rawUrl)
        val firstAttempt = openWithRedirects(normalizedUrl, sendOriginReferer = false, isCancelled = isCancelled)
        if (firstAttempt.responseCode == HttpURLConnection.HTTP_FORBIDDEN) {
            firstAttempt.disconnect()
            // Retry once with same-origin Referer for CDNs enforcing hotlink protection
            return openWithRedirects(normalizedUrl, sendOriginReferer = true, isCancelled = isCancelled)
        }
        return firstAttempt
    }

    private fun openWithRedirects(
        startUrl: String,
        sendOriginReferer: Boolean,
        isCancelled: () -> Boolean
    ): HttpURLConnection {
        var currentUrl = startUrl
        var redirects = 0
        val cookies = linkedMapOf<String, String>()

        while (redirects < MAX_REDIRECTS) {
            if (isCancelled()) {
                throw InterruptedException("Download cancelled")
            }

            val url = URL(currentUrl)
            val protocol = url.protocol.lowercase()
            if (protocol != "https" && protocol != "http") {
                throw SecurityException("Unsupported URL protocol: $protocol")
            }

            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 45_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/octet-stream, application/zip, */*;q=0.8")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                setRequestProperty("Cache-Control", "no-cache")
                if (sendOriginReferer) {
                    val portSuffix = if (url.port != -1 && url.port != url.defaultPort) ":${url.port}" else ""
                    setRequestProperty("Referer", "${url.protocol}://${url.host}$portSuffix/")
                }
                if (cookies.isNotEmpty()) {
                    setRequestProperty(
                        "Cookie",
                        cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
                    )
                }
            }

            val code = conn.responseCode
            collectCookies(conn, cookies)

            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect response ($code) missing Location header")
                }
                val resolved = URL(url, location)
                val nextProto = resolved.protocol.lowercase()
                if (nextProto != "https" && nextProto != "http") {
                    throw SecurityException("Blocked unsafe redirect scheme: $nextProto")
                }
                currentUrl = resolved.toString()
                redirects++
                continue
            }

            return conn
        }

        throw IllegalStateException("Too many redirects while downloading file")
    }

    private fun collectCookies(conn: HttpURLConnection, jar: MutableMap<String, String>) {
        conn.headerFields?.forEach { (key, values) ->
            if (key != null && key.equals("Set-Cookie", ignoreCase = true)) {
                values.forEach { headerValue ->
                    val nameValue = headerValue.substringBefore(';').trim()
                    val eqIdx = nameValue.indexOf('=')
                    if (eqIdx > 0) {
                        val name = nameValue.substring(0, eqIdx).trim()
                        val value = nameValue.substring(eqIdx + 1).trim()
                        if (name.isNotEmpty()) {
                            jar[name] = value
                        }
                    }
                }
            }
        }
    }
}
