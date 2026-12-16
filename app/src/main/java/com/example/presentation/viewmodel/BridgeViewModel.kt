package com.example.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.bridge.BridgeManager
import com.example.bridge.BridgeRuntimeStatus
import com.example.bridge.BridgeStoredConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BridgeUiState(
    val storedConfig: BridgeStoredConfig = BridgeStoredConfig(),
    val runtimeStatus: BridgeRuntimeStatus = BridgeRuntimeStatus(),
    val serverUrlInput: String = "",
    val userIdInput: String = "txtpad-default-user",
    val isPairing: Boolean = false,
    val statusBanner: String? = null,
    val errorMessage: String? = null
)

class BridgeViewModel(
    private val bridgeManager: BridgeManager
) : ViewModel() {

    private val formInputs = MutableStateFlow(FormDraft())
    private var initializedFromStorage = false

    val uiState: StateFlow<BridgeUiState> = combine(
        bridgeManager.configFlow,
        bridgeManager.runtimeStatus,
        formInputs
    ) { stored, runtime, draft ->
        if (!initializedFromStorage && (stored.serverUrl.isNotBlank() || stored.userId.isNotBlank())) {
            initializedFromStorage = true
            if (draft.serverUrl.isBlank() && stored.serverUrl.isNotBlank()) {
                formInputs.update {
                    it.copy(
                        serverUrl = stored.serverUrl,
                        userId = stored.userId
                    )
                }
            }
        }
        BridgeUiState(
            storedConfig = stored,
            runtimeStatus = runtime,
            serverUrlInput = draft.serverUrl.ifBlank { stored.serverUrl },
            userIdInput = draft.userId.ifBlank { stored.userId },
            isPairing = draft.isPairing,
            statusBanner = draft.statusBanner,
            errorMessage = draft.errorMessage ?: runtime.lastErrorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BridgeUiState()
    )

    init {
        viewModelScope.launch {
            val snap = bridgeManager.getSnapshot()
            formInputs.update {
                it.copy(
                    serverUrl = snap.serverUrl,
                    userId = snap.userId
                )
            }
            initializedFromStorage = true
        }
    }

    fun onServerUrlChange(value: String) {
        formInputs.update { it.copy(serverUrl = value, errorMessage = null, statusBanner = null) }
    }

    fun onUserIdChange(value: String) {
        formInputs.update { it.copy(userId = value, errorMessage = null, statusBanner = null) }
    }

    fun pairDevice() {
        val currentUrl = uiState.value.serverUrlInput
        val currentUser = uiState.value.userIdInput
        viewModelScope.launch {
            formInputs.update { it.copy(isPairing = true, errorMessage = null, statusBanner = null) }
            bridgeManager.pairDevice(currentUrl, currentUser)
                .onSuccess { res ->
                    formInputs.update {
                        it.copy(
                            isPairing = false,
                            serverUrl = currentUrl.trim().trimEnd('/'),
                            userId = res.device.userId,
                            statusBanner = "Device paired! Toggle Remote Bridge ON to accept ChatGPT commands."
                        )
                    }
                }
                .onFailure { err ->
                    formInputs.update {
                        it.copy(
                            isPairing = false,
                            errorMessage = err.message ?: "Pairing failed."
                        )
                    }
                }
        }
    }

    fun toggleBridgeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            formInputs.update { it.copy(errorMessage = null, statusBanner = null) }
            bridgeManager.setBridgeEnabled(enabled)
                .onSuccess {
                    formInputs.update {
                        it.copy(
                            statusBanner = if (enabled) {
                                "Remote Bridge started. ChatGPT can now reach your local notes."
                            } else {
                                "Remote Bridge paused. Device is offline."
                            }
                        )
                    }
                }
                .onFailure { err ->
                    formInputs.update {
                        it.copy(errorMessage = err.message ?: "Unable to toggle bridge.")
                    }
                }
        }
    }

    fun unpairDevice() {
        viewModelScope.launch {
            bridgeManager.unpairDevice()
            formInputs.update {
                it.copy(
                    statusBanner = "Device unpaired and local bridge token removed.",
                    errorMessage = null
                )
            }
        }
    }

    fun clearBanner() {
        formInputs.update { it.copy(statusBanner = null, errorMessage = null) }
    }

    private data class FormDraft(
        val serverUrl: String = "",
        val userId: String = "txtpad-default-user",
        val isPairing: Boolean = false,
        val statusBanner: String? = null,
        val errorMessage: String? = null
    )

    class Factory(
        private val bridgeManager: BridgeManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BridgeViewModel(bridgeManager) as T
        }
    }
}
