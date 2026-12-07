package com.trigono.app.xpc

import com.trigono.app.BuildConfig
import com.trigono.app.model.OsOrientation
import com.trigono.app.model.XpcManifest
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

class XpcValidationException(message: String) : Exception(message)

/**
 * Reads and validates manifest.x inside an extracted XPC package directory.
 * Validates all required properties, relative asset paths, and the 16-character
 * signature directly inside manifest.x against BuildConfig.XPC_SIGNATURE.
 */
object XpcPackageParser {
    private val REQUIRED_KEYS = setOf("name", "version", "ic", "start", "orientation", "signature")

    fun parseAndValidate(extractedDir: File): XpcManifest {
        val canonicalRoot = extractedDir.canonicalFile
        val manifestFile = File(canonicalRoot, "manifest.x")
        if (!manifestFile.exists() || !manifestFile.isFile) {
            throw XpcValidationException("Package missing required manifest.x")
        }

        val fields = parseManifestText(manifestFile.readText(StandardCharsets.UTF_8))

        for (key in REQUIRED_KEYS) {
            if (fields[key].isNullOrBlank()) {
                throw XpcValidationException("manifest.x missing required field: $key")
            }
        }

        val name = fields.getValue("name")
        val version = fields.getValue("version")
        val ic = sanitizeRelativePath(fields.getValue("ic"), "ic")
        val start = sanitizeRelativePath(fields.getValue("start"), "start")
        val orientationCode = fields.getValue("orientation")
        val signature = fields.getValue("signature")

        val orientation = OsOrientation.fromCode(orientationCode)
            ?: throw XpcValidationException("Unsupported orientation '$orientationCode' in manifest.x (expected L, P, or A)")

        validateSignature(signature)

        val startFile = resolveConfinedFile(canonicalRoot, start, "start")
        if (!startFile.exists() || !startFile.isFile) {
            throw XpcValidationException("Startup HTML '$start' specified in manifest.x does not exist in package")
        }

        val iconFile = resolveConfinedFile(canonicalRoot, ic, "ic")
        if (!iconFile.exists() || !iconFile.isFile) {
            throw XpcValidationException("Icon file '$ic' specified in manifest.x does not exist in package")
        }

        val resDir = File(canonicalRoot, "res")
        if (!resDir.exists() || !resDir.isDirectory) {
            throw XpcValidationException("Package missing required res/ directory")
        }

        return XpcManifest(
            name = name,
            version = version,
            ic = ic,
            start = start,
            orientation = orientation,
            signature = signature
        )
    }

    fun parseManifestText(content: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val colonIndex = line.indexOf(':')
            if (colonIndex <= 0) {
                throw XpcValidationException("Malformed line in manifest.x: '$line'")
            }
            val key = line.substring(0, colonIndex).trim().lowercase()
            val value = line.substring(colonIndex + 1).trim()
            if (key.isEmpty()) {
                throw XpcValidationException("Empty key in manifest.x")
            }
            result[key] = value
        }
        return result
    }

    private fun validateSignature(actualSignature: String) {
        val expectedSignature = BuildConfig.XPC_SIGNATURE
        if (actualSignature.length != 16) {
            throw XpcValidationException("Invalid manifest.x signature length (expected 16 characters)")
        }
        val actualBytes = actualSignature.toByteArray(StandardCharsets.UTF_8)
        val expectedBytes = expectedSignature.toByteArray(StandardCharsets.UTF_8)
        if (!MessageDigest.isEqual(actualBytes, expectedBytes)) {
            throw XpcValidationException("Package signature verification failed")
        }
    }

    private fun sanitizeRelativePath(rawPath: String, fieldName: String): String {
        val normalized = rawPath.trim().replace('\\', '/')
        if (normalized.startsWith("/") || normalized.contains("..")) {
            throw XpcValidationException("Invalid relative path for '$fieldName': $rawPath")
        }
        return normalized
    }

    private fun resolveConfinedFile(root: File, relativePath: String, fieldName: String): File {
        val resolved = File(root, relativePath).canonicalFile
        val rootPath = root.canonicalPath
        if (!resolved.path.startsWith(rootPath + File.separator)) {
            throw XpcValidationException("Path escape detected for '$fieldName': $relativePath")
        }
        return resolved
    }
}
