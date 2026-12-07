package com.trigono.app.manager

import com.trigono.app.model.OsReleaseInfo
import com.trigono.app.repository.RtdbRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/**
 * Coordinates the boot sequence: keeps the pure black ∆ boot screen visible
 * for at least 2000ms while checking Firebase Realtime Database for OS releases.
 */
class BootManager(
    private val rtdbRepository: RtdbRepository
) {
    suspend fun runBootCheck(): Result<OsReleaseInfo?> = coroutineScope {
        val minBootInterval = async { delay(MIN_BOOT_INTERVAL_MS) }
        val remoteCheck = async { rtdbRepository.fetchLatestRelease() }
        minBootInterval.await()
        remoteCheck.await()
    }

    companion object {
        const val MIN_BOOT_INTERVAL_MS = 2000L
    }
}
