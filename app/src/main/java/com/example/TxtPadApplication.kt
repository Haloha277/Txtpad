package com.example

import android.app.Application
import com.example.bridge.BridgeApiClient
import com.example.bridge.BridgeManager
import com.example.bridge.BridgePreferencesStore
import com.example.bridge.RemoteBridgeExecutor
import com.example.bridge.RepositoryBridgeDocumentGateway
import com.example.data.local.SettingsDataStore
import com.example.data.local.TxtPadDatabase
import com.example.data.repository.TxtPadRepository
import com.example.security.CrashLogger
import com.example.security.KeystoreCryptoManager
import com.example.storage.SafStorageManager
import com.example.work.DraftCleanupWorker

class AppContainer(application: Application) {
    val database: TxtPadDatabase by lazy { TxtPadDatabase.create(application) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(application) }
    val safStorageManager: SafStorageManager by lazy { SafStorageManager(application) }
    val cryptoManager: KeystoreCryptoManager by lazy { KeystoreCryptoManager() }
    val repository: TxtPadRepository by lazy {
        TxtPadRepository(
            documentDao = database.documentDao(),
            folderDao = database.folderDao(),
            tagDao = database.tagDao(),
            settingsDataStore = settingsDataStore,
            safStorageManager = safStorageManager,
            cryptoManager = cryptoManager
        )
    }
    val bridgePreferencesStore: BridgePreferencesStore by lazy {
        BridgePreferencesStore(application, cryptoManager)
    }
    val bridgeApiClient: BridgeApiClient by lazy { BridgeApiClient() }
    val remoteBridgeExecutor: RemoteBridgeExecutor by lazy {
        RemoteBridgeExecutor(RepositoryBridgeDocumentGateway(repository))
    }
    val bridgeManager: BridgeManager by lazy {
        BridgeManager(bridgePreferencesStore, bridgeApiClient, remoteBridgeExecutor)
    }
}

class TxtPadApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        container = AppContainer(this)
        DraftCleanupWorker.schedule(this)
    }
}
