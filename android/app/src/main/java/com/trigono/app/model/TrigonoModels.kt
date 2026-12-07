package com.trigono.app.model

import android.content.pm.ActivityInfo

enum class OsOrientation(val manifestCode: String, val androidOrientation: Int) {
    LANDSCAPE("L", ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE),
    PORTRAIT("P", ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT),
    ALL("A", ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);

    companion object {
        fun fromCode(code: String): OsOrientation? =
            entries.firstOrNull { it.manifestCode.equals(code.trim(), ignoreCase = true) }
    }
}

data class XpcManifest(
    val name: String,
    val version: String,
    val ic: String,
    val start: String,
    val orientation: OsOrientation,
    val signature: String
)

data class OsReleaseInfo(
    val latestVersion: String,
    val releaseId: String,
    val packageUrl: String,
    val packageSize: Long,
    val forceUpdate: Boolean,
    val enabled: Boolean,
    val changelog: List<String>
)

data class InstalledOsMetadata(
    val name: String,
    val version: String,
    val releaseId: String,
    val ic: String,
    val start: String,
    val orientation: OsOrientation,
    val installedAtEpochMs: Long
)

data class InstallProgress(
    val fraction: Float,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val statusMessage: String
)

sealed interface InstallResult {
    data class Success(val manifest: XpcManifest, val release: OsReleaseInfo) : InstallResult
    data class Failure(val reason: String, val preservedExistingOs: Boolean) : InstallResult
}
