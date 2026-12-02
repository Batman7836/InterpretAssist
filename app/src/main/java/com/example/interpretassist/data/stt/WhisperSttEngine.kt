package com.example.interpretassist.data.stt

import com.example.interpretassist.data.audio.PcmAudioRecorder
import com.example.interpretassist.data.models.ModelStorageManager
import com.example.interpretassist.domain.stt.SttEngine
import com.example.interpretassist.domain.stt.SttEngineKind
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Offline multilingual Whisper STT engine via sherpa-onnx.
 * Loads quantized encoder/decoder/tokens files strictly from app storage (`assetManager = null`),
 * automatically choosing the highest-accuracy installed tier (Large-v3-Turbo > Small > Base > Tiny).
 */
class WhisperSttEngine(
    private val storageManager: ModelStorageManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SttEngine {

    private val engineMutex = Mutex()

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    @Volatile
    private var loadedLanguageCode: String? = null

    @Volatile
    private var loadedEncoderPath: String? = null

    @Volatile
    private var activeModelLabel: String = "Whisper (int8)"

    override val kind: SttEngineKind = SttEngineKind.WHISPER

    override val displayName: String
        get() = activeModelLabel

    override val isLoaded: Boolean
        get() = recognizer != null

    override fun isModelAvailable(): Boolean = storageManager.resolveActiveWhisperFiles() != null

    override suspend fun ensureLoaded(languageCode: String): Result<Unit> =
        withContext(ioDispatcher) {
            engineMutex.withLock {
                ensureLoadedLocked(languageCode)
            }
        }

    override suspend fun transcribe(pcm16kSamples: FloatArray, languageCode: String): String =
        withContext(ioDispatcher) {
            if (pcm16kSamples.isEmpty()) return@withContext ""
            engineMutex.withLock {
                ensureLoadedLocked(languageCode).getOrThrow()
                val activeRecognizer = recognizer ?: return@withLock ""
                val stream = activeRecognizer.createStream()
                try {
                    stream.acceptWaveform(pcm16kSamples, PcmAudioRecorder.SAMPLE_RATE_HZ)
                    activeRecognizer.decode(stream)
                    activeRecognizer.getResult(stream).text.trim()
                } finally {
                    runCatching { stream.release() }
                }
            }
        }

    override fun release() {
        runBlocking {
            engineMutex.withLock {
                releaseLocked()
            }
        }
    }

    private fun ensureLoadedLocked(languageCode: String): Result<Unit> {
        val targetLang = languageCode.trim().lowercase()
        val whisperFiles = storageManager.resolveActiveWhisperFiles()
            ?: return Result.failure(
                IllegalStateException("Whisper STT model is not downloaded yet.")
            )

        if (recognizer != null &&
            loadedLanguageCode == targetLang &&
            loadedEncoderPath == whisperFiles.encoderFile.absolutePath
        ) {
            return Result.success(Unit)
        }

        releaseLocked()

        return try {
            val createdRecognizer = OfflineRecognizer(
                assetManager = null,
                config = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(
                        sampleRate = PcmAudioRecorder.SAMPLE_RATE_HZ,
                        featureDim = 80
                    ),
                    modelConfig = OfflineModelConfig(
                        whisper = OfflineWhisperModelConfig(
                            encoder = whisperFiles.encoderFile.absolutePath,
                            decoder = whisperFiles.decoderFile.absolutePath,
                            language = targetLang,
                            task = "transcribe"
                        ),
                        tokens = whisperFiles.tokensFile.absolutePath,
                        numThreads = 2,
                        debug = false,
                        provider = "cpu",
                        modelType = "whisper"
                    ),
                    decodingMethod = "greedy_search"
                )
            )
            recognizer = createdRecognizer
            loadedLanguageCode = targetLang
            loadedEncoderPath = whisperFiles.encoderFile.absolutePath
            activeModelLabel = whisperFiles.displayName
            Result.success(Unit)
        } catch (t: Throwable) {
            releaseLocked()
            Result.failure(t)
        }
    }

    private fun releaseLocked() {
        val active = recognizer
        recognizer = null
        loadedLanguageCode = null
        loadedEncoderPath = null
        if (active != null) {
            runCatching { active.release() }
        }
    }
}
