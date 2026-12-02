package com.example.interpretassist.domain.stt

import com.example.interpretassist.core.model.AppLanguage
import kotlinx.coroutines.flow.StateFlow

sealed interface SttEngineState {
    data object Unloaded : SttEngineState
    data object Loading : SttEngineState
    data class Ready(val modelName: String) : SttEngineState
    data class Error(val message: String) : SttEngineState
}

data class SttRouterStatus(
    val activeEngine: SttEngineKind = SttEngineKind.NONE,
    val activeLanguageCode: String = "en",
    val isShenavaAvailable: Boolean = false,
    val isWhisperAvailable: Boolean = false,
    val shouldPromptShenavaDownload: Boolean = false,
    val loadedModelName: String? = null
)

data class SttPartialUpdate(
    val accumulatedTranscript: String,
    val isSpeechDetected: Boolean
)

interface SpeechToTextEngine {
    val state: StateFlow<SttEngineState>
    val routerStatus: StateFlow<SttRouterStatus>

    fun isReadyForLanguage(language: AppLanguage): Boolean
    fun refreshRoutingStatus(sourceLanguage: AppLanguage)
    suspend fun loadForLanguage(language: AppLanguage, forceReload: Boolean = false): Result<Unit>
    suspend fun loadFromDisk(forceReload: Boolean = false): Result<Unit>
    suspend fun release()
    suspend fun releaseActiveEngine()
    suspend fun startTurn(sourceLanguage: AppLanguage, meetingRoomMode: Boolean = false)
    suspend fun acceptAudioChunk(samples: FloatArray): SttPartialUpdate
    suspend fun finishTurn(): String
}
