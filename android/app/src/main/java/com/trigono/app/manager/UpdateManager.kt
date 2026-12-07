package com.trigono.app.manager

import com.trigono.app.model.InstallProgress
import com.trigono.app.model.InstallResult
import com.trigono.app.model.OsReleaseInfo
import com.trigono.app.model.VersionComparator
import com.trigono.app.model.XpcManifest
import com.trigono.app.repository.ReleaseRepository
import com.trigono.app.xpc.XpcInstaller

sealed interface ReleaseDecision {
    data class LaunchInstalledOs(val manifest: XpcManifest, val releaseId: String) : ReleaseDecision
    data class PromptFirstInstall(val release: OsReleaseInfo) : ReleaseDecision
    data class PromptUpdate(val osName: String, val release: OsReleaseInfo) : ReleaseDecision
    data class ShowConnectionError(val message: String) : ReleaseDecision
}

/**
 * Evaluates RTDB release metadata against the locally installed OS,
 * enforcing first-install, normal update dismissal, force update, and offline rules.
 */
class UpdateManager(
    private val xpcInstaller: XpcInstaller,
    private val releaseRepository: ReleaseRepository
) {
    fun evaluateRelease(
        rtdbResult: Result<OsReleaseInfo?>,
        fromNotificationTap: Boolean
    ): ReleaseDecision {
        val installedManifest = xpcInstaller.readInstalledManifest()
        val installedMeta = releaseRepository.getInstalledMetadata()
        val installedReleaseId = installedMeta?.releaseId.orEmpty()

        if (rtdbResult.isFailure) {
            return if (installedManifest != null) {
                ReleaseDecision.LaunchInstalledOs(installedManifest, installedReleaseId)
            } else {
                ReleaseDecision.ShowConnectionError(
                    rtdbResult.exceptionOrNull()?.message
                        ?: "Unable to reach update server. Check your network connection and Firebase configuration."
                )
            }
        }

        val release = rtdbResult.getOrNull()
        if (release == null || !release.enabled) {
            return if (installedManifest != null) {
                ReleaseDecision.LaunchInstalledOs(installedManifest, installedReleaseId)
            } else {
                ReleaseDecision.ShowConnectionError("No enabled OS release is published at /trigono/os/.")
            }
        }

        if (installedManifest == null) {
            return ReleaseDecision.PromptFirstInstall(release)
        }

        val isNewerVersion = VersionComparator.isNewer(release.latestVersion, installedManifest.version)
        val isNewForcedRelease = release.forceUpdate && release.releaseId != installedReleaseId

        if (!isNewerVersion && !isNewForcedRelease) {
            return ReleaseDecision.LaunchInstalledOs(installedManifest, installedReleaseId)
        }

        if (release.forceUpdate) {
            return ReleaseDecision.PromptUpdate(installedManifest.name, release)
        }

        val dismissed = releaseRepository.isReleasePopupDismissed(release.releaseId)
        return if (dismissed && !fromNotificationTap) {
            ReleaseDecision.LaunchInstalledOs(installedManifest, installedReleaseId)
        } else {
            ReleaseDecision.PromptUpdate(installedManifest.name, release)
        }
    }

    suspend fun installRelease(
        release: OsReleaseInfo,
        onProgress: (InstallProgress) -> Unit
    ): InstallResult {
        return xpcInstaller.installRelease(release, onProgress)
    }

    fun dismissPopupForRelease(releaseId: String) {
        releaseRepository.setDismissedReleaseId(releaseId)
    }
}
