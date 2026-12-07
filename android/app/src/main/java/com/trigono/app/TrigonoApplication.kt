package com.trigono.app

import android.app.Application
import com.trigono.app.download.NativeDownloadManager
import com.trigono.app.notification.NativeNotificationManager
import com.trigono.app.repository.ReleaseRepository
import com.trigono.app.repository.RtdbRepository
import com.trigono.app.storage.StoragePaths
import com.trigono.app.storage.UserStorageManager
import com.trigono.app.worker.ReleaseCheckWorker
import com.trigono.app.xpc.XpcInstaller

class AppContainer(application: Application) {
    val storagePaths = StoragePaths(application).apply { ensureInitialized() }
    val releaseRepository = ReleaseRepository(application)
    val rtdbRepository = RtdbRepository(application)
    val userStorageManager = UserStorageManager(storagePaths)
    val downloadManager = NativeDownloadManager(userStorageManager)
    val notificationManager = NativeNotificationManager(application, storagePaths, releaseRepository)
    val xpcInstaller = XpcInstaller(storagePaths, releaseRepository)
}

class TrigonoApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notificationManager.ensureChannels()
        ReleaseCheckWorker.schedulePeriodicCheck(this)
    }
}
