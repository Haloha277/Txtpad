package com.example

import android.app.Application
import com.example.data.local.SettingsDataStore
import com.example.data.local.TxtPadDatabase
import com.example.data.repository.TxtPadRepository
import com.example.security.KeystoreCryptoManager
import com.example.storage.SafStorageManager
import com.example.work.DraftCleanupWorker
import com.example.mcp.TxtPadMcpServer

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
    val mcpServer: TxtPadMcpServer by lazy { TxtPadMcpServer(repository) }
    val remoteMcpRelay: com.example.mcp.RemoteMcpRelay by lazy { com.example.mcp.RemoteMcpRelay(application) }
}

class TxtPadApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        DraftCleanupWorker.schedule(this)
    }
}
