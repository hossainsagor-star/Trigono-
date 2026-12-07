package com.trigono.app.xpc

import com.trigono.app.model.InstallProgress
import com.trigono.app.model.InstallResult
import com.trigono.app.model.InstalledOsMetadata
import com.trigono.app.model.OsReleaseInfo
import com.trigono.app.model.XpcManifest
import com.trigono.app.repository.ReleaseRepository
import com.trigono.app.storage.StoragePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

/**
 * Downloads, inspects, verifies, and atomically installs .xpc OS packages
 * into storage/os/installed with full rollback protection if any step fails.
 */
class XpcInstaller(
    private val storagePaths: StoragePaths,
    private val releaseRepository: ReleaseRepository
) {
    suspend fun installRelease(
        release: OsReleaseInfo,
        onProgress: (InstallProgress) -> Unit
    ): InstallResult = withContext(Dispatchers.IO) {
        storagePaths.ensureInitialized()

        val hasValidPreviousOs = hasValidInstalledOs()
        val stagingRoot = storagePaths.osStagingDir
        val downloadedXpc = File(stagingRoot, "os_download.xpc")
        val extractedDir = File(stagingRoot, "extracted")

        try {
            recreateDirectory(stagingRoot)
            extractedDir.mkdirs()

            validateDownloadUrl(release.packageUrl)

            onProgress(
                InstallProgress(
                    fraction = 0.02f,
                    bytesDownloaded = 0L,
                    totalBytes = release.packageSize.coerceAtLeast(0L),
                    statusMessage = "Connecting to package host..."
                )
            )

            downloadFile(release.packageUrl, downloadedXpc, release.packageSize) { downloaded, total ->
                val downloadFraction = if (total > 0) {
                    (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                } else {
                    0.35f
                }
                // Download spans 0% -> 75% of overall installation progress
                onProgress(
                    InstallProgress(
                        fraction = (downloadFraction * 0.75f).coerceIn(0.02f, 0.75f),
                        bytesDownloaded = downloaded,
                        totalBytes = total,
                        statusMessage = "Downloading OS package..."
                    )
                )
            }

            coroutineContext.ensureActive()
            onProgress(
                InstallProgress(
                    fraction = 0.80f,
                    bytesDownloaded = downloadedXpc.length(),
                    totalBytes = downloadedXpc.length(),
                    statusMessage = "Extracting XPC archive..."
                )
            )

            extractZipSafely(downloadedXpc, extractedDir)

            coroutineContext.ensureActive()
            onProgress(
                InstallProgress(
                    fraction = 0.90f,
                    bytesDownloaded = downloadedXpc.length(),
                    totalBytes = downloadedXpc.length(),
                    statusMessage = "Verifying manifest and signature..."
                )
            )

            val manifest = XpcPackageParser.parseAndValidate(extractedDir)

            onProgress(
                InstallProgress(
                    fraction = 0.96f,
                    bytesDownloaded = downloadedXpc.length(),
                    totalBytes = downloadedXpc.length(),
                    statusMessage = "Installing ${manifest.name} ${manifest.version}..."
                )
            )

            performAtomicSwap(downloadedXpc, extractedDir, manifest, release, hasValidPreviousOs)

            onProgress(
                InstallProgress(
                    fraction = 1.0f,
                    bytesDownloaded = downloadedXpc.length(),
                    totalBytes = downloadedXpc.length(),
                    statusMessage = "Installation complete"
                )
            )

            InstallResult.Success(manifest = manifest, release = release)
        } catch (ex: Exception) {
            cleanupDirectory(stagingRoot)
            InstallResult.Failure(
                reason = ex.message ?: "Installation failed due to an unexpected error",
                preservedExistingOs = hasValidInstalledOs()
            )
        }
    }

    fun hasValidInstalledOs(): Boolean {
        val installedDir = storagePaths.osInstalledDir
        if (!installedDir.exists() || !installedDir.isDirectory) return false
        return try {
            XpcPackageParser.parseAndValidate(installedDir)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun readInstalledManifest(): XpcManifest? {
        val installedDir = storagePaths.osInstalledDir
        if (!installedDir.exists() || !installedDir.isDirectory) return null
        return try {
            XpcPackageParser.parseAndValidate(installedDir)
        } catch (_: Exception) {
            null
        }
    }

    private fun performAtomicSwap(
        stagedXpc: File,
        stagedExtractedDir: File,
        manifest: XpcManifest,
        release: OsReleaseInfo,
        hasPreviousOs: Boolean
    ) {
        val installedDir = storagePaths.osInstalledDir
        val osPackageFile = storagePaths.osPackageFile
        val backupDir = storagePaths.osBackupDir
        val backupXpc = storagePaths.osBackupPackageFile

        cleanupDirectory(backupDir)
        if (backupXpc.exists()) backupXpc.delete()

        var movedInstalledToBackup = false
        var movedPackageToBackup = false

        try {
            if (hasPreviousOs && installedDir.exists()) {
                if (!installedDir.renameTo(backupDir)) {
                    copyDirectoryRecursively(installedDir, backupDir)
                    cleanupDirectory(installedDir)
                }
                movedInstalledToBackup = true
            } else if (installedDir.exists()) {
                cleanupDirectory(installedDir)
            }

            if (osPackageFile.exists()) {
                if (!osPackageFile.renameTo(backupXpc)) {
                    osPackageFile.copyTo(backupXpc, overwrite = true)
                    osPackageFile.delete()
                }
                movedPackageToBackup = true
            }

            if (!stagedExtractedDir.renameTo(installedDir)) {
                copyDirectoryRecursively(stagedExtractedDir, installedDir)
            }

            if (!stagedXpc.renameTo(osPackageFile)) {
                stagedXpc.copyTo(osPackageFile, overwrite = true)
            }

            // Double-check live installed directory before committing metadata
            XpcPackageParser.parseAndValidate(installedDir)

            releaseRepository.saveInstalledMetadata(
                InstalledOsMetadata(
                    name = manifest.name,
                    version = manifest.version,
                    releaseId = release.releaseId,
                    ic = manifest.ic,
                    start = manifest.start,
                    orientation = manifest.orientation,
                    installedAtEpochMs = System.currentTimeMillis()
                )
            )

            // Swap committed: safely remove backup and staging
            cleanupDirectory(backupDir)
            if (backupXpc.exists()) backupXpc.delete()
            cleanupDirectory(storagePaths.osStagingDir)
        } catch (swapEx: Exception) {
            // Rollback to previous working OS
            cleanupDirectory(installedDir)
            if (movedInstalledToBackup && backupDir.exists()) {
                if (!backupDir.renameTo(installedDir)) {
                    copyDirectoryRecursively(backupDir, installedDir)
                }
            }
            if (osPackageFile.exists()) osPackageFile.delete()
            if (movedPackageToBackup && backupXpc.exists()) {
                if (!backupXpc.renameTo(osPackageFile)) {
                    backupXpc.copyTo(osPackageFile, overwrite = true)
                }
            }
            throw XpcValidationException("Installation swap failed and rolled back: ${swapEx.message}")
        }
    }

    private fun validateDownloadUrl(rawUrl: String) {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            throw XpcValidationException("Release package_url is empty")
        }
        val parsed = URL(trimmed)
        val protocol = parsed.protocol.lowercase()
        if (protocol != "https" && protocol != "http") {
            throw XpcValidationException("Unsupported package_url protocol: $protocol")
        }
    }

    private suspend fun downloadFile(
        packageUrl: String,
        targetFile: File,
        expectedSize: Long,
        onBytes: (Long, Long) -> Unit
    ) {
        var currentUrl = packageUrl
        var connection: HttpURLConnection? = null
        var redirects = 0

        try {
            while (redirects < 5) {
                coroutineContext.ensureActive()
                val url = URL(currentUrl)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    requestMethod = "GET"
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) {
                        throw XpcValidationException("Redirect response missing Location header")
                    }
                    val resolvedRedirect = URL(url, location)
                    val redirectProto = resolvedRedirect.protocol.lowercase()
                    if (redirectProto != "https" && redirectProto != "http") {
                        throw XpcValidationException("Blocked unsafe redirect scheme: $redirectProto")
                    }
                    currentUrl = resolvedRedirect.toString()
                    redirects++
                    continue
                }
                connection = conn
                break
            }

            val activeConn = connection
                ?: throw XpcValidationException("Too many redirects while downloading package")

            val status = activeConn.responseCode
            if (status !in 200..299) {
                throw XpcValidationException("Package download failed with HTTP $status")
            }

            val headerLen = activeConn.contentLengthLong
            val totalBytes = if (headerLen > 0) headerLen else expectedSize.coerceAtLeast(0L)

            BufferedInputStream(activeConn.inputStream).use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        coroutineContext.ensureActive()
                        output.write(buffer, 0, read)
                        downloaded += read
                        onBytes(downloaded, totalBytes)
                    }
                    output.fd.sync()
                }
            }

            if (targetFile.length() <= 0L) {
                throw XpcValidationException("Downloaded XPC package is empty")
            }
        } finally {
            connection?.disconnect()
        }
    }

    private suspend fun extractZipSafely(zipFile: File, destDir: File) {
        val canonicalDest = destDir.canonicalFile
        val destPrefix = canonicalDest.path + File.separator
        var entryCount = 0

        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                coroutineContext.ensureActive()
                val outFile = File(canonicalDest, entry.name).canonicalFile
                if (!outFile.path.startsWith(destPrefix) && outFile.path != canonicalDest.path) {
                    throw XpcValidationException("Blocked unsafe ZIP entry path: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        val buffer = ByteArray(16 * 1024)
                        var len: Int
                        while (zis.read(buffer).also { len = it } != -1) {
                            coroutineContext.ensureActive()
                            fos.write(buffer, 0, len)
                        }
                    }
                }
                entryCount++
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        if (entryCount == 0) {
            throw XpcValidationException("XPC archive contains no entries")
        }
    }

    private fun recreateDirectory(dir: File) {
        cleanupDirectory(dir)
        dir.mkdirs()
    }

    private fun cleanupDirectory(dir: File) {
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    private fun copyDirectoryRecursively(src: File, dst: File) {
        if (src.isDirectory) {
            if (!dst.exists()) dst.mkdirs()
            src.listFiles()?.forEach { child ->
                copyDirectoryRecursively(child, File(dst, child.name))
            }
        } else {
            dst.parentFile?.mkdirs()
            src.copyTo(dst, overwrite = true)
        }
    }
}
