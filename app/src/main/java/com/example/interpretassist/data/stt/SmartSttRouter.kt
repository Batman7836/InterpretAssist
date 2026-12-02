package com.example.interpretassist.data.stt

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.data.audio.PcmAudioRecorder
import com.example.interpretassist.domain.stt.SpeechToTextEngine
import com.example.interpretassist.domain.stt.SttEngine
import com.example.interpretassist.domain.stt.SttEngineKind
import com.example.interpretassist.domain.stt.SttEngineState
import com.example.interpretassist.domain.stt.SttPartialUpdate
import com.example.interpretassist.domain.stt.SttRouterStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.sqrt

/**
 * Language-aware STT router:
 * - Persian (`fa`, `fa-IR`, `persian`) -> [ShenavaPersianSttEngine] when installed;
 *   otherwise gracefully falls back to [WhisperSttEngine] with language forced to `"fa"`
 *   and sets [SttRouterStatus.shouldPromptShenavaDownload].
 * - All other languages (`en`, `es`, etc.) -> [WhisperSttEngine].
 *
 * Memory / OOM protection:
 * - Lazy-loads engines only on demand.
 * - Releases the inactive STT engine whenever switching between Shenava and Whisper
 *   or when constrained RAM / low-RAM mode is active.
 * - Guards all transcribe and release calls with [routerMutex].
 */
class SmartSttRouter(
    private val shenavaEngine: SttEngine,
    private val whisperEngine: SttEngine,
    private val speechSegmenter: SpeechSegmenter? = null,
    private val isConstrainedMemory: () -> Boolean = { false },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SpeechToTextEngine {

    private val routerMutex = Mutex()

    private val _state = MutableStateFlow<SttEngineState>(SttEngineState.Unloaded)
    override val state: StateFlow<SttEngineState> = _state.asStateFlow()

    private val _routerStatus = MutableStateFlow(SttRouterStatus())
    override val routerStatus: StateFlow<SttRouterStatus> = _routerStatus.asStateFlow()

    private var activeTurnLanguageCode: String = AppLanguage.ENGLISH.code
    private val turnTranscript = StringBuilder()
    private val bufferedSamples = mutableListOf<Float>()
    private var usingVadForCurrentTurn = false

    init {
        refreshRoutingStatus(AppLanguage.ENGLISH)
    }

    override fun isReadyForLanguage(language: AppLanguage): Boolean {
        val normalized = normalizeLanguageCode(language.code)
        return if (normalized == PERSIAN_CODE) {
            shenavaEngine.isModelAvailable() || whisperEngine.isModelAvailable()
        } else {
            whisperEngine.isModelAvailable()
        }
    }

    override fun refreshRoutingStatus(sourceLanguage: AppLanguage) {
        val selection = resolveRoute(sourceLanguage.code)
        _routerStatus.value = SttRouterStatus(
            activeEngine = selection.displayKind,
            activeLanguageCode = selection.normalizedLanguage,
            isShenavaAvailable = shenavaEngine.isModelAvailable(),
            isWhisperAvailable = whisperEngine.isModelAvailable(),
            shouldPromptShenavaDownload = selection.shouldPromptShenavaDownload,
            loadedEngineLabelOrNull()
        )
    }

    suspend fun transcribe(pcm16kSamples: FloatArray, languageCode: String): String =
        withContext(ioDispatcher) {
            routerMutex.withLock {
                transcribeLocked(pcm16kSamples, languageCode)
            }
        }

    override suspend fun loadForLanguage(
        language: AppLanguage,
        forceReload: Boolean
    ): Result<Unit> = withContext(ioDispatcher) {
        routerMutex.withLock {
            loadForLanguageCodeLocked(language.code, forceReload)
        }
    }

    override suspend fun loadFromDisk(forceReload: Boolean): Result<Unit> =
        loadForLanguage(
            language = AppLanguage.fromCode(activeTurnLanguageCode),
            forceReload = forceReload
        )

    override suspend fun startTurn(sourceLanguage: AppLanguage, meetingRoomMode: Boolean) {
        withContext(ioDispatcher) {
            routerMutex.withLock {
                activeTurnLanguageCode = normalizeLanguageCode(sourceLanguage.code)
                loadForLanguageCodeLocked(activeTurnLanguageCode, forceReload = false).getOrThrow()

                turnTranscript.clear()
                bufferedSamples.clear()
                usingVadForCurrentTurn = speechSegmenter?.prepare(meetingRoomMode = meetingRoomMode) == true
            }
        }
    }

    override suspend fun acceptAudioChunk(samples: FloatArray): SttPartialUpdate =
        withContext(ioDispatcher) {
            routerMutex.withLock {
                if (samples.isEmpty()) {
                    return@withLock SttPartialUpdate(turnTranscript.toString(), false)
                }

                if (usingVadForCurrentTurn && speechSegmenter != null) {
                    val (segments, speechDetected) = speechSegmenter.acceptChunk(samples)
                    for (segment in segments) {
                        val decoded = transcribeLocked(segment, activeTurnLanguageCode)
                        if (decoded.isNotBlank()) {
                            if (turnTranscript.isNotEmpty()) turnTranscript.append(' ')
                            turnTranscript.append(decoded)
                        }
                    }
                    SttPartialUpdate(
                        accumulatedTranscript = turnTranscript.toString(),
                        isSpeechDetected = speechDetected
                    )
                } else {
                    if (bufferedSamples.size + samples.size <= MAX_BUFFERED_SAMPLES) {
                        for (sample in samples) {
                            bufferedSamples.add(sample)
                        }
                    }
                    val rms = computeRms(samples)
                    SttPartialUpdate(
                        accumulatedTranscript = turnTranscript.toString(),
                        isSpeechDetected = rms >= FALLBACK_SPEECH_RMS_THRESHOLD
                    )
                }
            }
        }

    override suspend fun finishTurn(): String = withContext(ioDispatcher) {
        routerMutex.withLock {
            if (usingVadForCurrentTurn && speechSegmenter != null) {
                val trailingSegments = speechSegmenter.flushAll()
                for (segment in trailingSegments) {
                    val decoded = transcribeLocked(segment, activeTurnLanguageCode)
                    if (decoded.isNotBlank()) {
                        if (turnTranscript.isNotEmpty()) turnTranscript.append(' ')
                        turnTranscript.append(decoded)
                    }
                }
                usingVadForCurrentTurn = false
                turnTranscript.toString().trim()
            } else {
                val samples = bufferedSamples.toFloatArray()
                bufferedSamples.clear()
                if (samples.isEmpty()) return@withLock turnTranscript.toString().trim()
                val decoded = transcribeLocked(samples, activeTurnLanguageCode)
                if (decoded.isNotBlank()) {
                    if (turnTranscript.isNotEmpty()) turnTranscript.append(' ')
                    turnTranscript.append(decoded)
                }
                turnTranscript.toString().trim()
            }
        }
    }

    override suspend fun release() {
        withContext(ioDispatcher) {
            routerMutex.withLock {
                releaseAllLocked()
            }
        }
    }

    /**
     * Releases any loaded STT recognizer (Shenava or Whisper) to reclaim RAM before
     * running LiteRT-LM inference; the next turn lazy-reloads the model automatically.
     */
    override suspend fun releaseActiveEngine() {
        withContext(ioDispatcher) {
            routerMutex.withLock {
                if (shenavaEngine.isLoaded) shenavaEngine.release()
                if (whisperEngine.isLoaded) whisperEngine.release()
                _state.value = SttEngineState.Unloaded
                val currentRoute = resolveRoute(activeTurnLanguageCode)
                _routerStatus.value = SttRouterStatus(
                    activeEngine = currentRoute.displayKind,
                    activeLanguageCode = currentRoute.normalizedLanguage,
                    isShenavaAvailable = shenavaEngine.isModelAvailable(),
                    isWhisperAvailable = whisperEngine.isModelAvailable(),
                    shouldPromptShenavaDownload = currentRoute.shouldPromptShenavaDownload,
                    loadedModelName = null
                )
            }
        }
    }

    fun releaseBlocking() {
        runBlocking {
            routerMutex.withLock {
                releaseAllLocked()
            }
        }
    }

    private suspend fun transcribeLocked(pcm16kSamples: FloatArray, languageCode: String): String {
        if (pcm16kSamples.isEmpty()) return ""

        val route = resolveRoute(languageCode)
        val primaryEngine = route.targetEngine
            ?: throw IllegalStateException("No offline STT model installed for ${route.normalizedLanguage}")

        releaseInactiveEngineIfNeeded(targetEngine = primaryEngine)

        _state.value = SttEngineState.Loading
        val ensureResult = primaryEngine.ensureLoaded(route.effectiveLanguageCode)
        if (ensureResult.isSuccess) {
            val text = try {
                primaryEngine.transcribe(pcm16kSamples, route.effectiveLanguageCode)
            } catch (t: Throwable) {
                if (primaryEngine === shenavaEngine && whisperEngine.isModelAvailable()) {
                    shenavaEngine.release()
                    return transcribeWithWhisperFallbackLocked(pcm16kSamples, route.normalizedLanguage)
                }
                _state.value = SttEngineState.Error(t.message ?: "STT decode failed")
                throw t
            }
            updateReadyStatus(primaryEngine, route)
            return text
        }

        // Graceful fallback if Shenava failed to initialize while Whisper is available.
        if (primaryEngine === shenavaEngine && whisperEngine.isModelAvailable()) {
            shenavaEngine.release()
            return transcribeWithWhisperFallbackLocked(pcm16kSamples, route.normalizedLanguage)
        }

        val err = ensureResult.exceptionOrNull()
        _state.value = SttEngineState.Error(err?.message ?: "Failed to load STT model")
        throw err ?: IllegalStateException("Failed to load STT model")
    }

    private suspend fun transcribeWithWhisperFallbackLocked(
        pcm16kSamples: FloatArray,
        normalizedLang: String
    ): String {
        whisperEngine.ensureLoaded(normalizedLang).getOrThrow()
        val text = whisperEngine.transcribe(pcm16kSamples, normalizedLang)
        val fallbackRoute = RouteDecision(
            targetEngine = whisperEngine,
            displayKind = SttEngineKind.WHISPER,
            normalizedLanguage = normalizedLang,
            effectiveLanguageCode = normalizedLang,
            shouldPromptShenavaDownload = normalizedLang == PERSIAN_CODE && !shenavaEngine.isModelAvailable()
        )
        updateReadyStatus(whisperEngine, fallbackRoute)
        return text
    }

    private suspend fun loadForLanguageCodeLocked(
        languageCode: String,
        forceReload: Boolean
    ): Result<Unit> {
        val route = resolveRoute(languageCode)
        activeTurnLanguageCode = route.normalizedLanguage

        val targetEngine = route.targetEngine
        if (targetEngine == null) {
            val missingMsg = if (route.normalizedLanguage == PERSIAN_CODE) {
                "Download Shenava Persian (or a Whisper pack) in Model Manager."
            } else {
                "Download a Whisper STT pack in Model Manager."
            }
            _state.value = SttEngineState.Error(missingMsg)
            _routerStatus.value = SttRouterStatus(
                activeEngine = SttEngineKind.NONE,
                activeLanguageCode = route.normalizedLanguage,
                isShenavaAvailable = shenavaEngine.isModelAvailable(),
                isWhisperAvailable = whisperEngine.isModelAvailable(),
                shouldPromptShenavaDownload = route.shouldPromptShenavaDownload,
                loadedModelName = null
            )
            return Result.failure(IllegalStateException(missingMsg))
        }

        releaseInactiveEngineIfNeeded(targetEngine = targetEngine)
        if (forceReload && targetEngine.isLoaded) {
            targetEngine.release()
        }

        _state.value = SttEngineState.Loading
        val loadResult = targetEngine.ensureLoaded(route.effectiveLanguageCode)
        if (loadResult.isSuccess) {
            updateReadyStatus(targetEngine, route)
            return Result.success(Unit)
        }

        if (targetEngine === shenavaEngine && whisperEngine.isModelAvailable()) {
            shenavaEngine.release()
            val fallbackResult = whisperEngine.ensureLoaded(PERSIAN_CODE)
            if (fallbackResult.isSuccess) {
                val fallbackRoute = RouteDecision(
                    targetEngine = whisperEngine,
                    displayKind = SttEngineKind.WHISPER,
                    normalizedLanguage = PERSIAN_CODE,
                    effectiveLanguageCode = PERSIAN_CODE,
                    shouldPromptShenavaDownload = !shenavaEngine.isModelAvailable()
                )
                updateReadyStatus(whisperEngine, fallbackRoute)
                return Result.success(Unit)
            }
        }

        val err = loadResult.exceptionOrNull()
        _state.value = SttEngineState.Error(err?.message ?: "Failed to load STT model")
        return Result.failure(err ?: IllegalStateException("Failed to load STT model"))
    }

    private fun releaseInactiveEngineIfNeeded(targetEngine: SttEngine) {
        val inactive = if (targetEngine === shenavaEngine) whisperEngine else shenavaEngine
        // Always release the inactive STT engine when switching engines or under constrained RAM.
        if (inactive.isLoaded || isConstrainedMemory()) {
            if (inactive.isLoaded) {
                inactive.release()
            }
        }
    }

    private fun releaseAllLocked() {
        if (shenavaEngine.isLoaded) shenavaEngine.release()
        if (whisperEngine.isLoaded) whisperEngine.release()
        speechSegmenter?.release()
        usingVadForCurrentTurn = false
        bufferedSamples.clear()
        _state.value = SttEngineState.Unloaded
        val currentRoute = resolveRoute(activeTurnLanguageCode)
        _routerStatus.value = SttRouterStatus(
            activeEngine = currentRoute.displayKind,
            activeLanguageCode = currentRoute.normalizedLanguage,
            isShenavaAvailable = shenavaEngine.isModelAvailable(),
            isWhisperAvailable = whisperEngine.isModelAvailable(),
            shouldPromptShenavaDownload = currentRoute.shouldPromptShenavaDownload,
            loadedModelName = null
        )
    }

    private fun updateReadyStatus(engine: SttEngine, route: RouteDecision) {
        _state.value = SttEngineState.Ready(engine.displayName)
        _routerStatus.value = SttRouterStatus(
            activeEngine = engine.kind,
            activeLanguageCode = route.normalizedLanguage,
            isShenavaAvailable = shenavaEngine.isModelAvailable(),
            isWhisperAvailable = whisperEngine.isModelAvailable(),
            shouldPromptShenavaDownload = route.shouldPromptShenavaDownload,
            loadedModelName = engine.displayName
        )
    }

    private fun loadedEngineLabelOrNull(): String? = when {
        shenavaEngine.isLoaded -> shenavaEngine.displayName
        whisperEngine.isLoaded -> whisperEngine.displayName
        else -> null
    }

    internal fun resolveRoute(languageCode: String): RouteDecision {
        val normalized = normalizeLanguageCode(languageCode)
        val shenavaReady = shenavaEngine.isModelAvailable()
        val whisperReady = whisperEngine.isModelAvailable()

        return when {
            normalized == PERSIAN_CODE && shenavaReady -> RouteDecision(
                targetEngine = shenavaEngine,
                displayKind = SttEngineKind.SHENAVA,
                normalizedLanguage = PERSIAN_CODE,
                effectiveLanguageCode = PERSIAN_CODE,
                shouldPromptShenavaDownload = false
            )

            normalized == PERSIAN_CODE && whisperReady -> RouteDecision(
                targetEngine = whisperEngine,
                displayKind = SttEngineKind.WHISPER,
                normalizedLanguage = PERSIAN_CODE,
                effectiveLanguageCode = PERSIAN_CODE,
                shouldPromptShenavaDownload = true
            )

            normalized == PERSIAN_CODE -> RouteDecision(
                targetEngine = null,
                displayKind = SttEngineKind.NONE,
                normalizedLanguage = PERSIAN_CODE,
                effectiveLanguageCode = PERSIAN_CODE,
                shouldPromptShenavaDownload = true
            )

            whisperReady -> RouteDecision(
                targetEngine = whisperEngine,
                displayKind = SttEngineKind.WHISPER,
                normalizedLanguage = normalized,
                effectiveLanguageCode = normalized,
                shouldPromptShenavaDownload = false
            )

            else -> RouteDecision(
                targetEngine = null,
                displayKind = SttEngineKind.NONE,
                normalizedLanguage = normalized,
                effectiveLanguageCode = normalized,
                shouldPromptShenavaDownload = false
            )
        }
    }

    private fun computeRms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sum = 0.0
        for (s in samples) {
            sum += s * s
        }
        return sqrt(sum / samples.size).toFloat()
    }

    internal data class RouteDecision(
        val targetEngine: SttEngine?,
        val displayKind: SttEngineKind,
        val normalizedLanguage: String,
        val effectiveLanguageCode: String,
        val shouldPromptShenavaDownload: Boolean
    )

    companion object {
        const val PERSIAN_CODE = "fa"
        private const val FALLBACK_SPEECH_RMS_THRESHOLD = 0.015f
        private const val MAX_BUFFERED_SAMPLES = PcmAudioRecorder.SAMPLE_RATE_HZ * 60

        fun normalizeLanguageCode(languageCode: String): String {
            val cleaned = languageCode.trim().lowercase(Locale.ROOT)
            return when {
                cleaned == "fa" ||
                    cleaned.startsWith("fa-") ||
                    cleaned.startsWith("fa_") ||
                    cleaned == "persian" ||
                    cleaned == "farsi" -> PERSIAN_CODE

                cleaned == "en" ||
                    cleaned.startsWith("en-") ||
                    cleaned.startsWith("en_") ||
                    cleaned == "english" -> "en"

                cleaned == "es" ||
                    cleaned.startsWith("es-") ||
                    cleaned.startsWith("es_") ||
                    cleaned == "spanish" ||
                    cleaned == "español" -> "es"

                else -> cleaned.substringBefore('-').substringBefore('_').ifBlank { "en" }
            }
        }
    }
}
