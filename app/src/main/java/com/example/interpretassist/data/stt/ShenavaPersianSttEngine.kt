package com.example.interpretassist.data.stt

import com.example.interpretassist.data.audio.PcmAudioRecorder
import com.example.interpretassist.data.models.ModelStorageManager
import com.example.interpretassist.domain.stt.SttEngine
import com.example.interpretassist.domain.stt.SttEngineKind
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Offline Persian (Farsi) Speech-to-Text engine powered by Shenava (Rizeh 32M or Koochik 114M)
 * NeMo FastConformer CTC model via sherpa-onnx.
 *
 * - Always loads `model.onnx` and `tokens.txt` from app storage (`assetManager = null`).
 * - Leaves feature normalization untouched because Shenava's ONNX metadata intentionally
 *   leaves `normalize_type` empty for unnormalized NeMo log-mel features.
 */
class ShenavaPersianSttEngine(
    private val storageManager: ModelStorageManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SttEngine {

    private val engineMutex = Mutex()

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    @Volatile
    private var loadedModelPath: String? = null

    @Volatile
    private var activeModelLabel: String = "Shenava Persian"

    override val kind: SttEngineKind = SttEngineKind.SHENAVA

    override val displayName: String
        get() = activeModelLabel

    override val isLoaded: Boolean
        get() = recognizer != null

    override fun isModelAvailable(): Boolean = storageManager.resolveShenavaFiles() != null

    override suspend fun ensureLoaded(languageCode: String): Result<Unit> =
        withContext(ioDispatcher) {
            engineMutex.withLock {
                ensureLoadedLocked()
            }
        }

    override suspend fun transcribe(pcm16kSamples: FloatArray, languageCode: String): String =
        withContext(ioDispatcher) {
            if (pcm16kSamples.isEmpty()) return@withContext ""
            engineMutex.withLock {
                ensureLoadedLocked().getOrThrow()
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

    private fun ensureLoadedLocked(): Result<Unit> {
        val files = storageManager.resolveShenavaFiles()
            ?: return Result.failure(
                IllegalStateException("Shenava Persian model files are not downloaded yet.")
            )

        if (recognizer != null && loadedModelPath == files.modelFile.absolutePath) {
            return Result.success(Unit)
        }

        releaseLocked()

        return try {
            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(
                    sampleRate = PcmAudioRecorder.SAMPLE_RATE_HZ,
                    featureDim = 80
                ),
                modelConfig = OfflineModelConfig(
                    nemo = OfflineNemoEncDecCtcModelConfig(
                        model = files.modelFile.absolutePath
                    ),
                    tokens = files.tokensFile.absolutePath,
                    numThreads = 4,
                    debug = false,
                    provider = "cpu"
                ),
                decodingMethod = "greedy_search"
            )

            recognizer = OfflineRecognizer(
                assetManager = null,
                config = config
            )
            loadedModelPath = files.modelFile.absolutePath
            activeModelLabel = files.displayName
            Result.success(Unit)
        } catch (t: Throwable) {
            releaseLocked()
            Result.failure(t)
        }
    }

    private fun releaseLocked() {
        val active = recognizer
        recognizer = null
        loadedModelPath = null
        if (active != null) {
            runCatching { active.release() }
        }
    }
}
