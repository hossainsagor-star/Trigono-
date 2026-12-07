package com.trigono.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.trigono.app.manager.BootManager
import com.trigono.app.manager.ReleaseDecision
import com.trigono.app.manager.UpdateManager
import com.trigono.app.model.InstallProgress
import com.trigono.app.model.InstallResult
import com.trigono.app.model.OsReleaseInfo
import com.trigono.app.model.XpcManifest
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface TrigonoUiState {
    data object Booting : TrigonoUiState

    data class UpdateAvailable(
        val osName: String,
        val release: OsReleaseInfo,
        val isFirstInstall: Boolean
    ) : TrigonoUiState

    data class Installing(
        val osName: String,
        val version: String,
        val progress: InstallProgress
    ) : TrigonoUiState

    data class Error(
        val title: String,
        val message: String,
        val canContinueExistingOs: Boolean,
        val retryAction: RetryAction
    ) : TrigonoUiState

    data class RunningOs(
        val manifest: XpcManifest,
        val releaseId: String
    ) : TrigonoUiState
}

enum class RetryAction {
    CHECK_RELEASES,
    RETRY_INSTALL
}

class TrigonoViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val bootManager = BootManager(container.rtdbRepository)
    private val updateManager = UpdateManager(container.xpcInstaller, container.releaseRepository)

    private val _uiState = MutableStateFlow<TrigonoUiState>(TrigonoUiState.Booting)
    val uiState: StateFlow<TrigonoUiState> = _uiState.asStateFlow()

    private var pendingReleaseForRetry: OsReleaseInfo? = null
    private var pendingIsFirstInstall: Boolean = false
    private var observerStarted = false
    private var activeInstallJob: Job? = null

    init {
        startBootSequence(fromNotificationTap = false)
        startForegroundReleaseObserver()
    }

    fun startBootSequence(fromNotificationTap: Boolean) {
        viewModelScope.launch {
            _uiState.value = TrigonoUiState.Booting
            val rtdbResult = bootManager.runBootCheck()
            applyDecision(updateManager.evaluateRelease(rtdbResult, fromNotificationTap))
        }
    }

    fun handleNotificationTapUpdateCheck() {
        if (_uiState.value is TrigonoUiState.Installing) return
        viewModelScope.launch {
            val rtdbResult = container.rtdbRepository.fetchLatestRelease()
            applyDecision(updateManager.evaluateRelease(rtdbResult, fromNotificationTap = true))
        }
    }

    private fun applyDecision(decision: ReleaseDecision) {
        when (decision) {
            is ReleaseDecision.LaunchInstalledOs -> {
                _uiState.value = TrigonoUiState.RunningOs(decision.manifest, decision.releaseId)
            }
            is ReleaseDecision.PromptFirstInstall -> {
                pendingReleaseForRetry = decision.release
                pendingIsFirstInstall = true
                _uiState.value = TrigonoUiState.UpdateAvailable(
                    osName = "Trigono OS",
                    release = decision.release,
                    isFirstInstall = true
                )
            }
            is ReleaseDecision.PromptUpdate -> {
                pendingReleaseForRetry = decision.release
                pendingIsFirstInstall = false
                _uiState.value = TrigonoUiState.UpdateAvailable(
                    osName = decision.osName,
                    release = decision.release,
                    isFirstInstall = false
                )
            }
            is ReleaseDecision.ShowConnectionError -> {
                _uiState.value = TrigonoUiState.Error(
                    title = "Connection Error",
                    message = decision.message,
                    canContinueExistingOs = false,
                    retryAction = RetryAction.CHECK_RELEASES
                )
            }
        }
    }

    fun startSelectedUpdate(release: OsReleaseInfo, osName: String, isFirstInstall: Boolean) {
        if (activeInstallJob?.isActive == true) return
        pendingReleaseForRetry = release
        pendingIsFirstInstall = isFirstInstall

        activeInstallJob = viewModelScope.launch {
            _uiState.value = TrigonoUiState.Installing(
                osName = osName,
                version = release.latestVersion,
                progress = InstallProgress(0.02f, 0L, release.packageSize, "Preparing installation...")
            )

            when (val result = updateManager.installRelease(release) { progress ->
                _uiState.value = TrigonoUiState.Installing(
                    osName = osName,
                    version = release.latestVersion,
                    progress = progress
                )
            }) {
                is InstallResult.Success -> {
                    _uiState.value = TrigonoUiState.RunningOs(result.manifest, result.release.releaseId)
                }
                is InstallResult.Failure -> {
                    val canContinue = result.preservedExistingOs && !release.forceUpdate && !isFirstInstall
                    _uiState.value = TrigonoUiState.Error(
                        title = "Installation Failed",
                        message = result.reason,
                        canContinueExistingOs = canContinue,
                        retryAction = RetryAction.RETRY_INSTALL
                    )
                }
            }
        }
    }

    fun skipNormalUpdate(release: OsReleaseInfo, dontShowUntilNextRelease: Boolean) {
        if (release.forceUpdate) return
        if (dontShowUntilNextRelease) {
            updateManager.dismissPopupForRelease(release.releaseId)
        }
        val manifest = container.xpcInstaller.readInstalledManifest()
        val releaseId = container.releaseRepository.getInstalledMetadata()?.releaseId.orEmpty()
        if (manifest != null) {
            _uiState.value = TrigonoUiState.RunningOs(manifest, releaseId)
        }
    }

    fun retryLastAction() {
        val currentError = _uiState.value as? TrigonoUiState.Error ?: return
        when (currentError.retryAction) {
            RetryAction.CHECK_RELEASES -> startBootSequence(fromNotificationTap = false)
            RetryAction.RETRY_INSTALL -> {
                val release = pendingReleaseForRetry
                if (release != null) {
                    val osName = container.xpcInstaller.readInstalledManifest()?.name ?: "Trigono OS"
                    startSelectedUpdate(release, osName, pendingIsFirstInstall)
                } else {
                    startBootSequence(fromNotificationTap = false)
                }
            }
        }
    }

    fun continueWithExistingOs() {
        val release = pendingReleaseForRetry
        if (release?.forceUpdate == true || pendingIsFirstInstall) return
        val manifest = container.xpcInstaller.readInstalledManifest()
        val releaseId = container.releaseRepository.getInstalledMetadata()?.releaseId.orEmpty()
        if (manifest != null) {
            _uiState.value = TrigonoUiState.RunningOs(manifest, releaseId)
        }
    }

    fun reportRuntimeError(message: String) {
        _uiState.value = TrigonoUiState.Error(
            title = "OS Runtime Error",
            message = message,
            canContinueExistingOs = false,
            retryAction = RetryAction.CHECK_RELEASES
        )
    }

    private fun startForegroundReleaseObserver() {
        if (observerStarted) return
        observerStarted = true
        viewModelScope.launch {
            container.rtdbRepository.observeReleases().collect { release ->
                if (release != null) {
                    container.notificationManager.processIncomingReleaseForNotification(release)
                }
            }
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return TrigonoViewModel(container) as T
                }
            }
    }
}
