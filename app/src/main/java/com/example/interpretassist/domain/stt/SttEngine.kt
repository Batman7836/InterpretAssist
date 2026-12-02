package com.example.interpretassist.domain.stt

enum class SttEngineKind(val label: String) {
    SHENAVA("Shenava"),
    WHISPER("Whisper"),
    NONE("None")
}

interface SttEngine {
    val kind: SttEngineKind
    val displayName: String
    val isLoaded: Boolean

    fun isModelAvailable(): Boolean
    suspend fun ensureLoaded(languageCode: String): Result<Unit>
    suspend fun transcribe(pcm16kSamples: FloatArray, languageCode: String): String
    fun release()
}
