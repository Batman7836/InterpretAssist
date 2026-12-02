package com.example.interpretassist.ui.interpreter

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.core.model.AudioCaptureMode
import com.example.interpretassist.core.model.ExecutionMode
import com.example.interpretassist.core.model.InterpretationOutputMode
import com.example.interpretassist.data.audio.AudioDspProcessor
import com.example.interpretassist.data.audio.AudioInputDeviceOption
import com.example.interpretassist.data.llm.LlmEngineState
import com.example.interpretassist.data.memory.DeviceMemorySnapshot
import com.example.interpretassist.data.remote.AudioFileAnalysisResult
import com.example.interpretassist.data.remote.AudioFileMetadata
import com.example.interpretassist.domain.model.InterpreterTurn
import com.example.interpretassist.domain.model.TranslationSource
import com.example.interpretassist.domain.stt.SttEngineKind
import com.example.interpretassist.domain.stt.SttEngineState
import com.example.interpretassist.domain.stt.SttRouterStatus

data class InterpreterUiState(
    val sessionId: Long? = null,
    val sessionTitle: String = "Clinic Consultation (Demo)",
    val sourceLanguage: AppLanguage = AppLanguage.ENGLISH,
    val targetLanguage: AppLanguage = AppLanguage.PERSIAN,
    val turns: List<InterpreterTurn> = emptyList(),
    val isRecording: Boolean = false,
    val holdToRecordMode: Boolean = false,
    val executionMode: ExecutionMode = ExecutionMode.OFFLINE,
    val interpretationMode: InterpretationOutputMode = InterpretationOutputMode.FULL_TRANSLATION,
    val hasSavedGeminiKey: Boolean = false,
    val liveConnectionStatus: String? = null,
    val liveFallbackErrorMessage: String? = null,
    val liveFallbackIsAuthError: Boolean = false,
    val audioCaptureMode: AudioCaptureMode = AudioCaptureMode.CLOSE_TALK,
    val micSensitivityMaxGain: Float = AudioDspProcessor.DEFAULT_MAX_GAIN,
    val preferredMicDeviceId: Int? = null,
    val availableInputDevices: List<AudioInputDeviceOption> = emptyList(),
    val sequentialLowRamMode: Boolean = false,
    val memorySnapshot: DeviceMemorySnapshot? = null,
    val areSttModelsReady: Boolean = false,
    val isShenavaReady: Boolean = false,
    val isWhisperReady: Boolean = false,
    val isLlmModelReady: Boolean = false,
    val sttEngineState: SttEngineState = SttEngineState.Unloaded,
    val sttRouterStatus: SttRouterStatus = SttRouterStatus(),
    val llmEngineState: LlmEngineState = LlmEngineState.Unloaded,
    val audioRmsLevel: Float = 0f,
    val isSpeechDetected: Boolean = false,
    val activeSourceTranscript: String = "",
    val activeTranslationText: String = "",
    val activeTranslationSource: TranslationSource = TranslationSource.MOCK,
    val isTranslating: Boolean = false,
    val isCloudPolishing: Boolean = false,
    val pendingAudioImport: AudioFileMetadata? = null,
    val isImportingAudio: Boolean = false,
    val audioImportStageText: String? = null,
    val audioAnalysisResult: AudioFileAnalysisResult? = null,
    val statusMessage: String? = null
) {
    val latestTurn: InterpreterTurn?
        get() = turns.lastOrNull()

    val isMemoryPressure: Boolean
        get() = memorySnapshot?.isMemoryPressure == true

    val isOnlineLiveMode: Boolean
        get() = executionMode == ExecutionMode.ONLINE_LIVE

    val isAssistantMode: Boolean
        get() = interpretationMode == InterpretationOutputMode.ASSISTANT_NOTES

    val activeSttBadgeLabel: String
        get() {
            val langTag = sourceLanguage.code.uppercase()
            if (isOnlineLiveMode) {
                return "LIVE: Gemini ($langTag)"
            }
            return when (sttRouterStatus.activeEngine) {
                SttEngineKind.SHENAVA -> "STT: Shenava ($langTag)"
                SttEngineKind.WHISPER -> "STT: Whisper ($langTag)"
                SttEngineKind.NONE -> "STT: None ($langTag)"
            }
        }

    val selectedMicShortLabel: String
        get() {
            val id = preferredMicDeviceId ?: return "Mic: Auto"
            val found = availableInputDevices.firstOrNull { it.id == id }
            return if (found != null) "Mic: ${found.typeLabel}" else "Mic: Auto"
        }
}
