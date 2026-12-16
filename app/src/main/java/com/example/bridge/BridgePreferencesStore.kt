package com.example.bridge

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.security.KeystoreCryptoManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.bridgeDataStore by preferencesDataStore(name = "txtpad_bridge_prefs")

/**
 * Persists MCP Bridge settings in DataStore while encrypting the sensitive deviceToken
 * using TxtPad's hardware-backed Android Keystore AES-256-GCM cipher.
 */
class BridgePreferencesStore(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager
) {
    private object Keys {
        val SERVER_URL = stringPreferencesKey("bridge_server_url")
        val USER_ID = stringPreferencesKey("bridge_user_id")
        val DEVICE_ID = stringPreferencesKey("bridge_device_id")
        val ENCRYPTED_TOKEN = stringPreferencesKey("bridge_encrypted_device_token")
        val BRIDGE_ENABLED = booleanPreferencesKey("bridge_enabled")
        val HANDLED_COUNT = intPreferencesKey("bridge_handled_count")
    }

    private val _runtimeStatus = MutableStateFlow(BridgeRuntimeStatus())
    val runtimeStatus: StateFlow<BridgeRuntimeStatus> = _runtimeStatus.asStateFlow()

    val configFlow: Flow<BridgeStoredConfig> = context.bridgeDataStore.data.map { prefs ->
        val storedDeviceId = prefs[Keys.DEVICE_ID] ?: generateDefaultDeviceId()
        val encryptedToken = prefs[Keys.ENCRYPTED_TOKEN]
        val decryptedToken = encryptedToken?.let { payload ->
            cryptoManager.decrypt(payload).getOrNull()
        }
        BridgeStoredConfig(
            serverUrl = prefs[Keys.SERVER_URL].orEmpty(),
            userId = prefs[Keys.USER_ID] ?: "txtpad-default-user",
            deviceId = storedDeviceId,
            deviceToken = decryptedToken,
            bridgeEnabled = prefs[Keys.BRIDGE_ENABLED] ?: false,
            handledCommandCount = prefs[Keys.HANDLED_COUNT] ?: 0
        )
    }

    suspend fun getSnapshot(): BridgeStoredConfig {
        val snapshot = configFlow.first()
        // Ensure generated deviceId is persisted once so it stays stable across restarts.
        val existing = context.bridgeDataStore.data.first()[Keys.DEVICE_ID]
        if (existing.isNullOrBlank()) {
            context.bridgeDataStore.edit { prefs ->
                prefs[Keys.DEVICE_ID] = snapshot.deviceId
            }
        }
        return snapshot
    }

    suspend fun savePairing(
        serverUrl: String,
        userId: String,
        deviceId: String,
        deviceToken: String
    ) {
        val encryptedToken = cryptoManager.encrypt(deviceToken)
        context.bridgeDataStore.edit { prefs ->
            prefs[Keys.SERVER_URL] = serverUrl.trim().trimEnd('/')
            prefs[Keys.USER_ID] = userId.trim()
            prefs[Keys.DEVICE_ID] = deviceId.trim()
            prefs[Keys.ENCRYPTED_TOKEN] = encryptedToken
        }
        updateRuntimeStatus {
            it.copy(
                connectionState = BridgeConnectionState.DISCONNECTED,
                lastErrorMessage = null
            )
        }
    }

    suspend fun setBridgeEnabled(enabled: Boolean) {
        context.bridgeDataStore.edit { prefs ->
            prefs[Keys.BRIDGE_ENABLED] = enabled
        }
    }

    suspend fun incrementHandledCount(action: String) {
        context.bridgeDataStore.edit { prefs ->
            val current = prefs[Keys.HANDLED_COUNT] ?: 0
            prefs[Keys.HANDLED_COUNT] = current + 1
        }
        updateRuntimeStatus {
            it.copy(
                lastCommandAction = action,
                sessionCommandCount = it.sessionCommandCount + 1
            )
        }
    }

    suspend fun clearPairing() {
        context.bridgeDataStore.edit { prefs ->
            prefs.remove(Keys.ENCRYPTED_TOKEN)
            prefs[Keys.BRIDGE_ENABLED] = false
        }
        updateRuntimeStatus {
            BridgeRuntimeStatus(connectionState = BridgeConnectionState.UNPAIRED)
        }
    }

    fun updateRuntimeStatus(transform: (BridgeRuntimeStatus) -> BridgeRuntimeStatus) {
        _runtimeStatus.value = transform(_runtimeStatus.value)
    }

    private fun generateDefaultDeviceId(): String {
        val model = (Build.MODEL ?: "android")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(20)
            .ifBlank { "android" }
        val suffix = UUID.randomUUID().toString().replace("-", "").take(8)
        return "txtpad-$model-$suffix"
    }
}
