package com.trigono.app.storage

import android.content.Context
import java.io.File

/**
 * Resolves and initializes Trigono's private internal storage hierarchy:
 * <filesDir>/storage/
 *   os/
 *     os.xpc
 *     installed/
 *     staging/
 *     backup/
 *   user/
 *     Downloads/
 *     Documents/
 *     Pictures/
 *     Music/
 */
class StoragePaths(context: Context) {
    private val appRootDir: File = context.filesDir.canonicalFile

    val storageRoot: File = File(appRootDir, "storage").canonicalFile
    val osRoot: File = File(storageRoot, "os").canonicalFile
    val osPackageFile: File = File(osRoot, "os.xpc").canonicalFile
    val osInstalledDir: File = File(osRoot, "installed").canonicalFile
    val osStagingDir: File = File(osRoot, "staging").canonicalFile
    val osBackupDir: File = File(osRoot, "backup").canonicalFile
    val osBackupPackageFile: File = File(osRoot, "backup_os.xpc").canonicalFile

    val userRoot: File = File(storageRoot, "user").canonicalFile
    val userDownloadsDir: File = File(userRoot, "Downloads").canonicalFile
    val userDocumentsDir: File = File(userRoot, "Documents").canonicalFile
    val userPicturesDir: File = File(userRoot, "Pictures").canonicalFile
    val userMusicDir: File = File(userRoot, "Music").canonicalFile

    fun ensureInitialized() {
        listOf(
            storageRoot,
            osRoot,
            osInstalledDir,
            userRoot,
            userDownloadsDir,
            userDocumentsDir,
            userPicturesDir,
            userMusicDir
        ).forEach { dir ->
            if (!dir.exists()) {
                dir.mkdirs()
            }
        }
    }

    fun isInsideDirectory(candidate: File, baseDir: File): Boolean {
        val canonicalBase = baseDir.canonicalFile
        val canonicalTarget = candidate.canonicalFile
        val basePath = canonicalBase.path
        val targetPath = canonicalTarget.path
        return targetPath == basePath || targetPath.startsWith(basePath + File.separator)
    }
}
