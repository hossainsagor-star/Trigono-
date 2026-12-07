package com.trigono.app.repository

import android.content.Context
import android.content.SharedPreferences
import com.trigono.app.model.InstalledOsMetadata
import com.trigono.app.model.OsOrientation

/**
 * Local persistence for installed OS metadata, dismissed update popup release IDs,
 * and already-notified release IDs.
 */
class ReleaseRepository(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getInstalledMetadata(): InstalledOsMetadata? {
        val name = prefs.getString(KEY_OS_NAME, null) ?: return null
        val version = prefs.getString(KEY_OS_VERSION, null) ?: return null
        val releaseId = prefs.getString(KEY_OS_RELEASE_ID, null) ?: return null
        val ic = prefs.getString(KEY_OS_IC, null) ?: return null
        val start = prefs.getString(KEY_OS_START, null) ?: return null
        val orientationCode = prefs.getString(KEY_OS_ORIENTATION, "A") ?: "A"
        val orientation = OsOrientation.fromCode(orientationCode) ?: OsOrientation.ALL
        val installedAt = prefs.getLong(KEY_OS_INSTALLED_AT, 0L)
        return InstalledOsMetadata(
            name = name,
            version = version,
            releaseId = releaseId,
            ic = ic,
            start = start,
            orientation = orientation,
            installedAtEpochMs = installedAt
        )
    }

    fun saveInstalledMetadata(metadata: InstalledOsMetadata) {
        prefs.edit()
            .putString(KEY_OS_NAME, metadata.name)
            .putString(KEY_OS_VERSION, metadata.version)
            .putString(KEY_OS_RELEASE_ID, metadata.releaseId)
            .putString(KEY_OS_IC, metadata.ic)
            .putString(KEY_OS_START, metadata.start)
            .putString(KEY_OS_ORIENTATION, metadata.orientation.manifestCode)
            .putLong(KEY_OS_INSTALLED_AT, metadata.installedAtEpochMs)
            .apply()
    }

    fun getDismissedReleaseId(): String? = prefs.getString(KEY_DISMISSED_RELEASE_ID, null)

    fun setDismissedReleaseId(releaseId: String) {
        prefs.edit().putString(KEY_DISMISSED_RELEASE_ID, releaseId).apply()
    }

    fun isReleasePopupDismissed(releaseId: String): Boolean {
        val dismissed = getDismissedReleaseId() ?: return false
        return dismissed == releaseId
    }

    fun getLastNotifiedReleaseId(): String? = prefs.getString(KEY_LAST_NOTIFIED_RELEASE_ID, null)

    fun setLastNotifiedReleaseId(releaseId: String) {
        prefs.edit().putString(KEY_LAST_NOTIFIED_RELEASE_ID, releaseId).apply()
    }

    companion object {
        private const val PREFS_NAME = "trigono_release_prefs"
        private const val KEY_OS_NAME = "installed_os_name"
        private const val KEY_OS_VERSION = "installed_os_version"
        private const val KEY_OS_RELEASE_ID = "installed_os_release_id"
        private const val KEY_OS_IC = "installed_os_ic"
        private const val KEY_OS_START = "installed_os_start"
        private const val KEY_OS_ORIENTATION = "installed_os_orientation"
        private const val KEY_OS_INSTALLED_AT = "installed_os_installed_at"
        private const val KEY_DISMISSED_RELEASE_ID = "dismissed_release_id"
        private const val KEY_LAST_NOTIFIED_RELEASE_ID = "last_notified_release_id"
    }
}
