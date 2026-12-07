package com.trigono.app.storage

import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class StorageSecurityException(message: String) : SecurityException(message)
class StorageOperationException(message: String) : IllegalArgumentException(message)

/**
 * Private user filesystem confined strictly inside storage/user/.
 * Prevents directory traversal, blocks access to storage/os/, and never exposes
 * internal absolute filesystem paths to the JavaScript runtime.
 */
class UserStorageManager(private val storagePaths: StoragePaths) {

    init {
        storagePaths.ensureInitialized()
    }

    fun list(rawPath: String): JSONArray {
        val target = resolveConfinedUserPath(rawPath.ifBlank { "/" })
        if (!target.exists()) {
            throw StorageOperationException("Directory does not exist: ${toVirtualPath(target)}")
        }
        if (!target.isDirectory) {
            throw StorageOperationException("Path is not a directory: ${toVirtualPath(target)}")
        }
        val children = target.listFiles()?.sortedWith(
            compareBy<File>({ !it.isDirectory }, { it.name.lowercase() })
        ) ?: emptyList()

        val result = JSONArray()
        children.forEach { child ->
            result.put(buildFileInfoJson(child))
        }
        return result
    }

    fun createFolder(rawPath: String): JSONObject {
        val target = resolveConfinedUserPath(rawPath)
        if (target == storagePaths.userRoot) {
            return buildFileInfoJson(target)
        }
        if (target.exists() && !target.isDirectory) {
            throw StorageOperationException("A file already exists at: ${toVirtualPath(target)}")
        }
        if (!target.exists() && !target.mkdirs()) {
            throw StorageOperationException("Failed to create folder: ${toVirtualPath(target)}")
        }
        return buildFileInfoJson(target)
    }

    fun copy(rawSource: String, rawDestination: String): JSONObject {
        val src = resolveConfinedUserPath(rawSource)
        val dst = resolveConfinedUserPath(rawDestination)
        if (!src.exists()) {
            throw StorageOperationException("Source does not exist: ${toVirtualPath(src)}")
        }
        if (src == storagePaths.userRoot) {
            throw StorageSecurityException("Cannot copy user storage root")
        }
        val finalDst = if (dst.exists() && dst.isDirectory) File(dst, src.name).canonicalFile else dst
        ensureInsideUserRoot(finalDst)
        if (src == finalDst) {
            throw StorageOperationException("Source and destination are identical")
        }
        if (src.isDirectory && isChildPath(finalDst, src)) {
            throw StorageOperationException("Cannot copy a directory into itself")
        }

        finalDst.parentFile?.mkdirs()
        if (src.isDirectory) {
            src.copyRecursively(finalDst, overwrite = true)
        } else {
            src.copyTo(finalDst, overwrite = true)
        }
        return buildFileInfoJson(finalDst)
    }

    fun move(rawSource: String, rawDestination: String): JSONObject {
        val src = resolveConfinedUserPath(rawSource)
        val dst = resolveConfinedUserPath(rawDestination)
        if (!src.exists()) {
            throw StorageOperationException("Source does not exist: ${toVirtualPath(src)}")
        }
        if (src == storagePaths.userRoot) {
            throw StorageSecurityException("Cannot move user storage root")
        }
        val finalDst = if (dst.exists() && dst.isDirectory) File(dst, src.name).canonicalFile else dst
        ensureInsideUserRoot(finalDst)
        if (src == finalDst) {
            return buildFileInfoJson(finalDst)
        }
        if (src.isDirectory && isChildPath(finalDst, src)) {
            throw StorageOperationException("Cannot move a directory into itself")
        }

        finalDst.parentFile?.mkdirs()
        if (!src.renameTo(finalDst)) {
            if (src.isDirectory) {
                src.copyRecursively(finalDst, overwrite = true)
                src.deleteRecursively()
            } else {
                src.copyTo(finalDst, overwrite = true)
                src.delete()
            }
        }
        return buildFileInfoJson(finalDst)
    }

    fun rename(rawPath: String, rawNewName: String): JSONObject {
        val src = resolveConfinedUserPath(rawPath)
        if (!src.exists()) {
            throw StorageOperationException("Path does not exist: ${toVirtualPath(src)}")
        }
        if (src == storagePaths.userRoot) {
            throw StorageSecurityException("Cannot rename user storage root")
        }
        val cleanName = rawNewName.trim()
        if (cleanName.isEmpty() || cleanName.contains("/") || cleanName.contains("\\") ||
            cleanName == "." || cleanName == ".." || cleanName.contains('\u0000')
        ) {
            throw StorageOperationException("Invalid target name: $rawNewName")
        }
        val parent = src.parentFile ?: throw StorageOperationException("Invalid parent directory")
        val target = File(parent, cleanName).canonicalFile
        ensureInsideUserRoot(target)
        if (target.exists()) {
            throw StorageOperationException("Target already exists: ${toVirtualPath(target)}")
        }
        if (!src.renameTo(target)) {
            throw StorageOperationException("Failed to rename ${toVirtualPath(src)}")
        }
        return buildFileInfoJson(target)
    }

    fun delete(rawPath: String): JSONObject {
        val target = resolveConfinedUserPath(rawPath)
        if (target == storagePaths.userRoot) {
            throw StorageSecurityException("Cannot delete user storage root")
        }
        if (!target.exists()) {
            throw StorageOperationException("Path does not exist: ${toVirtualPath(target)}")
        }
        val virtualPath = toVirtualPath(target)
        val deleted = if (target.isDirectory) target.deleteRecursively() else target.delete()
        if (!deleted) {
            throw StorageOperationException("Failed to delete: $virtualPath")
        }
        return JSONObject().apply {
            put("path", virtualPath)
            put("deleted", true)
        }
    }

    fun exists(rawPath: String): JSONObject {
        val target = resolveConfinedUserPath(rawPath)
        return JSONObject().apply {
            put("path", toVirtualPath(target))
            put("exists", target.exists())
        }
    }

    fun info(rawPath: String): JSONObject {
        val target = resolveConfinedUserPath(rawPath)
        if (!target.exists()) {
            throw StorageOperationException("Path does not exist: ${toVirtualPath(target)}")
        }
        return buildFileInfoJson(target)
    }

    fun resolveDownloadFile(rawDestination: String?, fallbackFileName: String): File {
        val sanitizedFallback = fallbackFileName
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "download.bin" }

        if (rawDestination.isNullOrBlank()) {
            storagePaths.userDownloadsDir.mkdirs()
            val target = File(storagePaths.userDownloadsDir, sanitizedFallback).canonicalFile
            ensureInsideUserRoot(target)
            return target
        }

        val candidate = resolveConfinedUserPath(rawDestination)
        val target = if (rawDestination.trim().endsWith("/") || (candidate.exists() && candidate.isDirectory)) {
            candidate.mkdirs()
            File(candidate, sanitizedFallback).canonicalFile
        } else {
            candidate.parentFile?.mkdirs()
            candidate
        }
        ensureInsideUserRoot(target)
        return target
    }

    fun toVirtualPath(file: File): String {
        val canonicalRoot = storagePaths.userRoot.canonicalPath
        val canonicalFile = file.canonicalPath
        if (canonicalFile == canonicalRoot) return "/"
        val relative = canonicalFile.removePrefix(canonicalRoot + File.separator)
        return relative.replace(File.separatorChar, '/')
    }

    private fun resolveConfinedUserPath(rawPath: String): File {
        if (rawPath.contains('\u0000')) {
            throw StorageSecurityException("Invalid null byte in path")
        }
        val normalized = rawPath.trim().replace('\\', '/').trimStart('/')
        if (normalized.isEmpty() || normalized == ".") {
            return storagePaths.userRoot
        }
        val segments = normalized.split('/').filter { it.isNotEmpty() }
        for (segment in segments) {
            if (segment == "." || segment == "..") {
                throw StorageSecurityException("Directory traversal is not permitted: $rawPath")
            }
        }
        val resolved = File(storagePaths.userRoot, segments.joinToString(File.separator)).canonicalFile
        ensureInsideUserRoot(resolved)
        return resolved
    }

    private fun ensureInsideUserRoot(candidate: File) {
        if (!storagePaths.isInsideDirectory(candidate, storagePaths.userRoot)) {
            throw StorageSecurityException("Access denied outside private user storage")
        }
    }

    private fun isChildPath(possibleChild: File, parent: File): Boolean {
        val pPath = parent.canonicalPath
        val cPath = possibleChild.canonicalPath
        return cPath.startsWith(pPath + File.separator)
    }

    private fun buildFileInfoJson(file: File): JSONObject {
        val isDir = file.isDirectory
        val ext = if (!isDir) file.extension.lowercase() else ""
        val mime = if (!isDir && ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        } else {
            if (isDir) "inode/directory" else "application/octet-stream"
        }
        return JSONObject().apply {
            put("name", if (file == storagePaths.userRoot) "user" else file.name)
            put("path", toVirtualPath(file))
            put("type", if (isDir) "directory" else "file")
            put("size", if (isDir) 0L else file.length())
            put("lastModified", file.lastModified())
            put("mimeType", mime)
        }
    }
}
