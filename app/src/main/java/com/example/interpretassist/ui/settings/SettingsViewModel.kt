package com.example.interpretassist.ui.settings

import android.media.audiofx.NoiseSuppressor
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.interpretassist.core.model.AudioCaptureMode
import com.example.interpretassist.data.audio.AudioInputDeviceManager
import com.example.interpretassist.data.local.prefs.UserSettingsDataStore
import com.example.interpretassist.data.remote.ApiKeyValidationResult
import com.example.interpretassist.data.remote.GeminiApiKeyValidator
import com.example.interpretassist.data.security.ApiKeyStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val userSettingsDataStore: UserSettingsDataStore,
    private val audioInputDeviceManager: AudioInputDeviceManager,
    private val apiKeyStore: ApiKeyStore,
    private val apiKeyValidator: GeminiApiKeyValidator
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            availableInputDevices = audioInputDeviceManager.getAvailableInputDevices(),
            isHardwareNoiseSuppressorSupported = NoiseSuppressor.isAvailable()
        )
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                userSettingsDataStore.settingsFlow,
                apiKeyStore.hasKeyFlow,
                apiKeyStore.maskedKeyHintFlow
            ) { settings, hasKey, maskedHint ->
                Triple(settings, hasKey, maskedHint)
            }.collectLatest { (settings, hasKey, maskedHint) ->
                _uiState.update {
                    it.copy(
                        audioCaptureMode = settings.audioCaptureMode,
                        micSensitivityMaxGain = settings.micSensitivityMaxGain,
                        preferredMicDeviceId = settings.preferredMicDeviceId,
                        holdToRecordMode = settings.holdToRecordMode,
                        sequentialLowRamMode = settings.sequentialLowRamMode,
                        hasSavedGeminiKey = hasKey,
                        maskedGeminiKeyHint = maskedHint
                    )
                }
            }
        }
    }

    fun setAudioCaptureMode(mode: AudioCaptureMode) {
        viewModelScope.launch {
            userSettingsDataStore.setAudioCaptureMode(mode)
        }
    }

    fun setMicSensitivityMaxGain(maxGain: Float) {
        viewModelScope.launch {
            userSettingsDataStore.setMicSensitivityMaxGain(maxGain)
        }
    }

    fun setPreferredMicDevice(deviceId: Int?) {
        viewModelScope.launch {
            userSettingsDataStore.setPreferredMicDeviceId(deviceId)
        }
    }

    fun refreshInputDevices() {
        val devices = audioInputDeviceManager.getAvailableInputDevices()
        _uiState.update {
            it.copy(
                availableInputDevices = devices,
                statusMessage = "Detected ${devices.size} audio input device(s)"
            )
        }
    }

    fun setHoldToRecordMode(enabled: Boolean) {
        viewModelScope.launch {
            userSettingsDataStore.setHoldToRecordMode(enabled)
        }
    }

    fun setSequentialLowRamMode(enabled: Boolean) {
        viewModelScope.launch {
            userSettingsDataStore.setSequentialLowRamMode(enabled)
        }
    }

    fun onApiKeyInputChange(value: String) {
        _uiState.update {
            it.copy(
                apiKeyInput = value,
                connectionTestResult = null
            )
        }
    }

    fun toggleApiKeyVisibility() {
        _uiState.update { it.copy(isApiKeyVisible = !it.isApiKeyVisible) }
    }

    fun saveApiKey() {
        val candidate = _uiState.value.apiKeyInput.trim()
        if (candidate.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Enter a Gemini API key before saving") }
            return
        }
        viewModelScope.launch {
            val result = apiKeyStore.saveApiKey(candidate)
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            apiKeyInput = "",
                            isApiKeyVisible = false,
                            connectionTestResult = null,
                            statusMessage = "Gemini API key encrypted & saved"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(statusMessage = err.message ?: "Failed to encrypt API key")
                    }
                }
            )
        }
    }

    fun testApiKeyConnection() {
        if (_uiState.value.isTestingConnection) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isTestingConnection = true,
                    connectionTestResult = null
                )
            }
            val typedKey = _uiState.value.apiKeyInput.trim()
            val keyToTest = if (typedKey.isNotEmpty()) {
                typedKey
            } else {
                apiKeyStore.getApiKey().orEmpty()
            }

            val validation = if (keyToTest.isEmpty()) {
                ApiKeyValidationResult.Invalid("Enter or save a Gemini API key first.")
            } else {
                apiKeyValidator.validateKey(keyToTest)
            }

            _uiState.update {
                it.copy(
                    isTestingConnection = false,
                    connectionTestResult = validation
                )
            }
        }
    }

    fun clearApiKey() {
        viewModelScope.launch {
            apiKeyStore.clearApiKey()
            _uiState.update {
                it.copy(
                    apiKeyInput = "",
                    isApiKeyVisible = false,
                    connectionTestResult = null,
                    statusMessage = "Saved Gemini API key cleared"
                )
            }
        }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    class Factory(
        private val userSettingsDataStore: UserSettingsDataStore,
        private val audioInputDeviceManager: AudioInputDeviceManager,
        private val apiKeyStore: ApiKeyStore,
        private val apiKeyValidator: GeminiApiKeyValidator
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(
                userSettingsDataStore = userSettingsDataStore,
                audioInputDeviceManager = audioInputDeviceManager,
                apiKeyStore = apiKeyStore,
                apiKeyValidator = apiKeyValidator
            ) as T
        }
    }
}
