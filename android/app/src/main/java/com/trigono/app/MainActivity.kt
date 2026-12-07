package com.trigono.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trigono.app.bridge.TrigonoApiBridge
import com.trigono.app.notification.NativeNotificationManager
import com.trigono.app.runtime.OsRuntimeManager
import com.trigono.app.runtime.OsViewportManager
import com.trigono.app.ui.BootScreen
import com.trigono.app.ui.ErrorScreen
import com.trigono.app.ui.InstallProgressScreen
import com.trigono.app.ui.OsViewportScreen
import com.trigono.app.ui.UpdatePromptScreen

class MainActivity : ComponentActivity() {

    private val appContainer by lazy { (application as TrigonoApplication).container }
    private val viewModel: TrigonoViewModel by viewModels {
        TrigonoViewModel.factory(appContainer)
    }

    private var pendingPermissionCallback: ((Boolean) -> Unit)? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            pendingPermissionCallback?.invoke(granted)
            pendingPermissionCallback = null
        }

    private lateinit var apiBridge: TrigonoApiBridge
    private lateinit var osRuntimeManager: OsRuntimeManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        apiBridge = TrigonoApiBridge(
            userStorageManager = appContainer.userStorageManager,
            downloadManager = appContainer.downloadManager,
            notificationManager = appContainer.notificationManager,
            onRequestNotificationPermission = { callback ->
                requestPostNotificationsPermission(callback)
            }
        )

        osRuntimeManager = OsRuntimeManager(
            storagePaths = appContainer.storagePaths,
            bridge = apiBridge,
            onRuntimeError = { message ->
                viewModel.reportRuntimeError(message)
            }
        )

        OsViewportManager.applySystemUiAndOrientation(this, orientation = null)

        val launchedFromUpdateNotification =
            intent?.getBooleanExtra(NativeNotificationManager.EXTRA_CHECK_UPDATE_FROM_NOTIFICATION, false) == true
        if (launchedFromUpdateNotification) {
            viewModel.startBootSequence(fromNotificationTap = true)
        }

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()

            when (val current = state) {
                is TrigonoUiState.Booting -> {
                    LaunchedEffect(Unit) {
                        OsViewportManager.applySystemUiAndOrientation(this@MainActivity, null)
                    }
                    BootScreen()
                }

                is TrigonoUiState.UpdateAvailable -> {
                    UpdatePromptScreen(
                        osName = current.osName,
                        release = current.release,
                        isFirstInstall = current.isFirstInstall,
                        onConfirmUpdate = {
                            viewModel.startSelectedUpdate(
                                release = current.release,
                                osName = current.osName,
                                isFirstInstall = current.isFirstInstall
                            )
                        },
                        onSkip = { dontShowAgain ->
                            viewModel.skipNormalUpdate(current.release, dontShowAgain)
                        }
                    )
                }

                is TrigonoUiState.Installing -> {
                    InstallProgressScreen(
                        osName = current.osName,
                        version = current.version,
                        progress = current.progress
                    )
                }

                is TrigonoUiState.Error -> {
                    ErrorScreen(
                        title = current.title,
                        message = current.message,
                        canContinueExistingOs = current.canContinueExistingOs,
                        onRetry = { viewModel.retryLastAction() },
                        onContinueExistingOs = { viewModel.continueWithExistingOs() }
                    )
                }

                is TrigonoUiState.RunningOs -> {
                    LaunchedEffect(current.manifest.orientation) {
                        OsViewportManager.applySystemUiAndOrientation(
                            this@MainActivity,
                            current.manifest.orientation
                        )
                    }
                    OsViewportScreen(
                        manifest = current.manifest,
                        releaseId = current.releaseId,
                        runtimeManager = osRuntimeManager
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val fromUpdateNotification =
            intent.getBooleanExtra(NativeNotificationManager.EXTRA_CHECK_UPDATE_FROM_NOTIFICATION, false)
        if (fromUpdateNotification) {
            // Perform a fresh RTDB check and display update UI if available; never auto-install
            viewModel.handleNotificationTapUpdateCheck()
        }
    }

    override fun onResume() {
        super.onResume()
        osRuntimeManager.onResume()
    }

    override fun onPause() {
        osRuntimeManager.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        osRuntimeManager.destroy()
        super.onDestroy()
    }

    private fun requestPostNotificationsPermission(callback: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            callback(true)
            return
        }
        if (appContainer.notificationManager.hasNotificationPermission()) {
            callback(true)
            return
        }
        pendingPermissionCallback?.invoke(false)
        pendingPermissionCallback = callback
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
