package com.trigono.app.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.trigono.app.MainActivity
import com.trigono.app.R
import com.trigono.app.model.OsReleaseInfo
import com.trigono.app.model.VersionComparator
import com.trigono.app.repository.ReleaseRepository
import com.trigono.app.storage.StoragePaths
import java.io.File
import kotlin.math.abs

/**
 * Native Android notification subsystem using NotificationManager, NotificationChannel,
 * NotificationCompat, PendingIntent, and runtime POST_NOTIFICATIONS permission.
 */
class NativeNotificationManager(
    private val context: Context,
    private val storagePaths: StoragePaths,
    private val releaseRepository: ReleaseRepository
) {
    private val systemManager: NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun ensureChannels() {
        val updateChannel = NotificationChannel(
            CHANNEL_OS_UPDATES,
            context.getString(R.string.notification_channel_updates_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_channel_updates_desc)
        }

        val runtimeChannel = NotificationChannel(
            CHANNEL_OS_RUNTIME,
            context.getString(R.string.notification_channel_os_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_os_desc)
        }

        systemManager.createNotificationChannel(updateChannel)
        systemManager.createNotificationChannel(runtimeChannel)
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun sendOsNotification(
        id: String,
        title: String,
        body: String,
        iconRelativePath: String?
    ): Int {
        if (!hasNotificationPermission()) {
            throw SecurityException("POST_NOTIFICATIONS permission not granted")
        }
        val cleanId = id.trim()
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        if (cleanId.isEmpty()) throw IllegalArgumentException("Notification id is required")
        if (cleanTitle.isEmpty()) throw IllegalArgumentException("Notification title is required")
        if (cleanBody.isEmpty()) throw IllegalArgumentException("Notification body is required")

        ensureChannels()

        val numericId = toStableNotificationId(cleanId)
        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NOTIFICATION_ID, cleanId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            numericId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_OS_RUNTIME)
            .setSmallIcon(R.drawable.ic_trigono_delta)
            .setContentTitle(cleanTitle)
            .setContentText(cleanBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(cleanBody))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        loadConfinedIconBitmap(iconRelativePath)?.let { bitmap ->
            builder.setLargeIcon(bitmap)
        }

        systemManager.notify(numericId, builder.build())
        return numericId
    }

    fun cancel(id: String) {
        val cleanId = id.trim()
        if (cleanId.isEmpty()) throw IllegalArgumentException("Notification id is required")
        systemManager.cancel(toStableNotificationId(cleanId))
    }

    fun cancelAll() {
        systemManager.cancelAll()
    }

    fun notifyOsUpdate(
        releaseId: String,
        version: String,
        osName: String?,
        customMessage: String?
    ) {
        if (!hasNotificationPermission()) return
        val cleanVersion = version.trim()
        val cleanReleaseId = releaseId.trim()
        if (cleanVersion.isEmpty() || cleanReleaseId.isEmpty()) {
            throw IllegalArgumentException("release_id and version are required")
        }

        ensureChannels()

        val title = if (!osName.isNullOrBlank()) {
            "Trigono OS Update"
        } else {
            "Trigono OS Update"
        }
        val body = customMessage?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Version $cleanVersion is now available."

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_CHECK_UPDATE_FROM_NOTIFICATION, true)
            putExtra(EXTRA_RELEASE_ID, cleanReleaseId)
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            UPDATE_NOTIFICATION_ID,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_OS_UPDATES)
            .setSmallIcon(R.drawable.ic_trigono_delta)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        systemManager.notify(UPDATE_NOTIFICATION_ID, notification)
    }

    fun processIncomingReleaseForNotification(release: OsReleaseInfo) {
        if (!release.enabled) return
        val lastNotifiedId = releaseRepository.getLastNotifiedReleaseId()
        if (lastNotifiedId == release.releaseId) return

        val installed = releaseRepository.getInstalledMetadata()
        val isEligible = if (installed == null) {
            true
        } else {
            VersionComparator.isNewer(release.latestVersion, installed.version) ||
                release.releaseId != installed.releaseId && release.forceUpdate
        }

        if (!isEligible) return

        notifyOsUpdate(
            releaseId = release.releaseId,
            version = release.latestVersion,
            osName = installed?.name,
            customMessage = "Version ${release.latestVersion} is now available."
        )
        releaseRepository.setLastNotifiedReleaseId(release.releaseId)
    }

    private fun loadConfinedIconBitmap(relativePath: String?): Bitmap? {
        if (relativePath.isNullOrBlank()) return null
        val normalized = relativePath.trim().replace('\\', '/').trimStart('/')
        if (normalized.contains("..")) return null
        val candidate = File(storagePaths.osInstalledDir, normalized).canonicalFile
        if (!storagePaths.isInsideDirectory(candidate, storagePaths.osInstalledDir)) return null
        if (!candidate.exists() || !candidate.isFile) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(candidate.path, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            val sampleSize = (maxDim / 192).coerceAtLeast(1)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(candidate.path, decodeOpts)
        } catch (_: Exception) {
            null
        }
    }

    private fun toStableNotificationId(stringId: String): Int {
        val hash = abs(stringId.hashCode())
        return if (hash == UPDATE_NOTIFICATION_ID) hash + 1 else hash.coerceAtLeast(100)
    }

    companion object {
        const val CHANNEL_OS_UPDATES = "trigono_os_updates"
        const val CHANNEL_OS_RUNTIME = "trigono_os_runtime"
        const val UPDATE_NOTIFICATION_ID = 9001
        const val EXTRA_CHECK_UPDATE_FROM_NOTIFICATION = "trigono_extra_check_update"
        const val EXTRA_RELEASE_ID = "trigono_extra_release_id"
        const val EXTRA_NOTIFICATION_ID = "trigono_extra_notification_id"
    }
}
