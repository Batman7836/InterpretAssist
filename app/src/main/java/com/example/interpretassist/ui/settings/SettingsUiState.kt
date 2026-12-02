package com.example.interpretassist.ui.settings

import com.example.interpretassist.core.model.AudioCaptureMode
import com.example.interpretassist.data.audio.AudioDspProcessor
import com.example.interpretassist.data.audio.AudioInputDeviceOption
import com.example.interpretassist.data.remote.ApiKeyValidationResult

data class SettingsUiState(
    val audioCaptureMode: AudioCaptureMode = AudioCaptureMode.CLOSE_TALK,
    val micSensitivityMaxGain: Float = AudioDspProcessor.DEFAULT_MAX_GAIN,
    val preferredMicDeviceId: Int? = null,
    val availableInputDevices: List<AudioInputDeviceOption> = emptyList(),
    val holdToRecordMode: Boolean = false,
    val sequentialLowRamMode: Boolean = false,
    val isHardwareNoiseSuppressorSupported: Boolean = false,
    val hasSavedGeminiKey: Boolean = false,
    val maskedGeminiKeyHint: String? = null,
    val apiKeyInput: String = "",
    val isApiKeyVisible: Boolean = false,
    val isTestingConnection: Boolean = false,
    val connectionTestResult: ApiKeyValidationResult? = null,
    val statusMessage: String? = null
) {
    val selectedMicLabel: String
        get() {
            val id = preferredMicDeviceId ?: return "Auto (System Default)"
            return availableInputDevices.firstOrNull { it.id == id }?.displayLabel
                ?: "Auto (Previously selected mic disconnected)"
        }
}
