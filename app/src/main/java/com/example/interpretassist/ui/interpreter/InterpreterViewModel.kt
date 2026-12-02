package com.example.interpretassist.ui.interpreter

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.core.model.AudioCaptureMode
import com.example.interpretassist.core.model.ExecutionMode
import com.example.interpretassist.core.model.InterpretationOutputMode
import com.example.interpretassist.data.audio.AudioCaptureConfig
import com.example.interpretassist.data.audio.AudioInputDeviceManager
import com.example.interpretassist.data.audio.PcmAudioRecorder
import com.example.interpretassist.data.llm.LiteRtLmEngineOwner
import com.example.interpretassist.data.llm.LlmEngineState
import com.example.interpretassist.data.local.prefs.UserSettingsDataStore
import com.example.interpretassist.data.memory.DeviceCapabilityChecker
import android.net.Uri
import com.example.interpretassist.data.memory.DeviceMemoryMonitor
import com.example.interpretassist.data.models.ModelStorageManager
import com.example.interpretassist.data.remote.AudioAnalysisStage
import com.example.interpretassist.data.remote.GeminiAudioFileClient
import com.example.interpretassist.data.remote.GeminiLiveClient
import com.example.interpretassist.data.remote.GeminiLiveEvent
import com.example.interpretassist.data.remote.GeminiLiveSessionConfig
import com.example.interpretassist.data.security.ApiKeyStore
import com.example.interpretassist.domain.model.InterpreterTurn
import com.example.interpretassist.domain.model.TranslationSource
import com.example.interpretassist.domain.prompt.TranslationPromptBuilder
import com.example.interpretassist.domain.repository.GlossaryRepository
import com.example.interpretassist.domain.repository.InterpreterRepository
import com.example.interpretassist.domain.repository.TranslationEvent
import com.example.interpretassist.domain.repository.TranslationRepository
import com.example.interpretassist.domain.repository.TranslationRequest
import com.example.interpretassist.domain.stt.SpeechToTextEngine
import com.example.interpretassist.domain.stt.SttEngineState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class InterpreterViewModel(
    private val interpreterRepository: InterpreterRepository,
    private val glossaryRepository: GlossaryRepository,
    private val translationRepository: TranslationRepository,
    private val userSettingsDataStore: UserSettingsDataStore,
    private val modelStorageManager: ModelStorageManager,
    private val pcmAudioRecorder: PcmAudioRecorder,
    private val audioInputDeviceManager: AudioInputDeviceManager,
    private val speechToTextEngine: SpeechToTextEngine,
    private val liteRtLmEngineOwner: LiteRtLmEngineOwner,
    private val deviceMemoryMonitor: DeviceMemoryMonitor,
    private val deviceCapabilityChecker: DeviceCapabilityChecker,
    private val apiKeyStore: ApiKeyStore,
    private val geminiLiveClient: GeminiLiveClient,
    private val geminiAudioFileClient: GeminiAudioFileClient,
    private val translationPromptBuilder: TranslationPromptBuilder = TranslationPromptBuilder()
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        InterpreterUiState(
            areSttModelsReady = modelStorageManager.areSttModelsReady(),
            isShenavaReady = modelStorageManager.isShenavaModelReady(),
            isWhisperReady = modelStorageManager.isWhisperModelReady(),
            isLlmModelReady = modelStorageManager.isLlmModelReady(),
            sttRouterStatus = speechToTextEngine.routerStatus.value,
            availableInputDevices = audioInputDeviceManager.getAvailableInputDevices(),
            memorySnapshot = deviceMemoryMonitor.snapshot()
        )
    )
    val uiState: StateFlow<InterpreterUiState> = _uiState.asStateFlow()

    private var recordingJob: Job? = null
    private var translationJob: Job? = null
    private var audioImportJob: Job? = null
    private var liveEventsJob: Job? = null
    private var liveFinalizeTimeoutJob: Job? = null
    private var completedLiveTurnDuringRecording: Boolean = false
    private var demoTurnIndex = 0

    init {
        initializeSessionAndObservers()
    }

    private fun initializeSessionAndObservers() {
        viewModelScope.launch {
            glossaryRepository.seedDefaultEntriesIfEmpty()
            interpreterRepository.seedDemoSessionIfEmpty()

            val recommendedSequential = deviceMemoryMonitor.shouldDefaultToSequentialMode()
            userSettingsDataStore.initSequentialModeDefaultIfUnset(recommendedSequential)

            val settings = userSettingsDataStore.settingsFlow.first()
            val hasKey = apiKeyStore.hasKeyFlow.first()
            val effectiveExecutionMode = if (settings.executionMode == ExecutionMode.ONLINE_LIVE && !hasKey) {
                userSettingsDataStore.setExecutionMode(ExecutionMode.OFFLINE)
                ExecutionMode.OFFLINE
            } else {
                settings.executionMode
            }
            val session = interpreterRepository.ensureActiveSession(
                sourceLanguage = settings.sourceLanguage,
                targetLanguage = settings.targetLanguage
            )
            speechToTextEngine.refreshRoutingStatus(settings.sourceLanguage)

            _uiState.update {
                it.copy(
                    sessionId = session.id,
                    sessionTitle = session.title,
                    sourceLanguage = settings.sourceLanguage,
                    targetLanguage = settings.targetLanguage,
                    holdToRecordMode = settings.holdToRecordMode,
                    executionMode = effectiveExecutionMode,
                    interpretationMode = settings.interpretationMode,
                    hasSavedGeminiKey = hasKey,
                    audioCaptureMode = settings.audioCaptureMode,
                    micSensitivityMaxGain = settings.micSensitivityMaxGain,
                    preferredMicDeviceId = settings.preferredMicDeviceId,
                    availableInputDevices = audioInputDeviceManager.getAvailableInputDevices(),
                    sequentialLowRamMode = settings.sequentialLowRamMode,
                    memorySnapshot = deviceMemoryMonitor.snapshot(),
                    areSttModelsReady = modelStorageManager.areSttModelsReadyFor(settings.sourceLanguage),
                    isShenavaReady = modelStorageManager.isShenavaModelReady(),
                    isWhisperReady = modelStorageManager.isWhisperModelReady(),
                    isLlmModelReady = modelStorageManager.isLlmModelReady(),
                    sttRouterStatus = speechToTextEngine.routerStatus.value
                )
            }

            launch {
                combine(
                    userSettingsDataStore.settingsFlow,
                    apiKeyStore.hasKeyFlow
                ) { latestSettings, latestHasKey ->
                    latestSettings to latestHasKey
                }.collectLatest { (latestSettings, latestHasKey) ->
                    speechToTextEngine.refreshRoutingStatus(latestSettings.sourceLanguage)
                    _uiState.update {
                        it.copy(
                            sourceLanguage = latestSettings.sourceLanguage,
                            targetLanguage = latestSettings.targetLanguage,
                            holdToRecordMode = latestSettings.holdToRecordMode,
                            executionMode = latestSettings.executionMode,
                            interpretationMode = latestSettings.interpretationMode,
                            hasSavedGeminiKey = latestHasKey,
                            audioCaptureMode = latestSettings.audioCaptureMode,
                            micSensitivityMaxGain = latestSettings.micSensitivityMaxGain,
                            preferredMicDeviceId = latestSettings.preferredMicDeviceId,
                            sequentialLowRamMode = latestSettings.sequentialLowRamMode,
                            areSttModelsReady = modelStorageManager.areSttModelsReadyFor(latestSettings.sourceLanguage),
                            sttRouterStatus = speechToTextEngine.routerStatus.value
                        )
                    }
                }
            }

            launch {
                combine(
                    modelStorageManager.diskStates,
                    speechToTextEngine.state,
                    speechToTextEngine.routerStatus,
                    liteRtLmEngineOwner.state
                ) { _, sttState, routerStatus, llmState ->
                    SttLlmObserverSnapshot(
                        sttState = sttState,
                        routerStatus = routerStatus,
                        llmState = llmState
                    )
                }.collectLatest { snapshot ->
                    val currentSource = _uiState.value.sourceLanguage
                    speechToTextEngine.refreshRoutingStatus(currentSource)
                    _uiState.update {
                        it.copy(
                            areSttModelsReady = modelStorageManager.areSttModelsReadyFor(currentSource),
                            isShenavaReady = modelStorageManager.isShenavaModelReady(),
                            isWhisperReady = modelStorageManager.isWhisperModelReady(),
                            isLlmModelReady = modelStorageManager.isLlmModelReady(),
                            sttEngineState = snapshot.sttState,
                            sttRouterStatus = speechToTextEngine.routerStatus.value,
                            llmEngineState = snapshot.llmState,
                            memorySnapshot = deviceMemoryMonitor.snapshot()
                        )
                    }
                }
            }

            launch {
                combine(
                    interpreterRepository.observeActiveSession(),
                    interpreterRepository.observeTurns(session.id)
                ) { activeSession, turns ->
                    activeSession to turns
                }.collectLatest { (activeSession, turns) ->
                    _uiState.update { state ->
                        state.copy(
                            sessionId = activeSession?.id ?: state.sessionId,
                            sessionTitle = activeSession?.title ?: state.sessionTitle,
                            turns = turns
                        )
                    }
                }
            }
        }
    }

    fun toggleRecordMode(holdToRecord: Boolean) {
        viewModelScope.launch {
            userSettingsDataStore.setHoldToRecordMode(holdToRecord)
        }
    }

    fun setInterpretationMode(mode: InterpretationOutputMode) {
        val state = _uiState.value
        if (state.isRecording || state.isTranslating) return
        viewModelScope.launch {
            userSettingsDataStore.setInterpretationMode(mode)
        }
    }

    fun setExecutionMode(mode: ExecutionMode) {
        val state = _uiState.value
        if (state.isRecording || state.isTranslating) return
        if (mode == ExecutionMode.ONLINE_LIVE) {
            viewModelScope.launch {
                val apiKey = apiKeyStore.getApiKey()?.trim().orEmpty()
                if (apiKey.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            liveFallbackErrorMessage = "Add your Gemini API key in Settings to unlock Online Live mode.",
                            liveFallbackIsAuthError = true
                        )
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        liveFallbackErrorMessage = null,
                        liveFallbackIsAuthError = false
                    )
                }
                userSettingsDataStore.setExecutionMode(ExecutionMode.ONLINE_LIVE)
            }
            return
        }

        _uiState.update {
            it.copy(
                liveConnectionStatus = null,
                liveFallbackErrorMessage = null,
                liveFallbackIsAuthError = false
            )
        }
        viewModelScope.launch {
            userSettingsDataStore.setExecutionMode(ExecutionMode.OFFLINE)
        }
    }

    fun switchToOfflineFallback() {
        liveFinalizeTimeoutJob?.cancel()
        liveEventsJob?.cancel()
        recordingJob?.cancel()
        geminiLiveClient.close()

        _uiState.update {
            it.copy(
                isRecording = false,
                isTranslating = false,
                audioRmsLevel = 0f,
                isSpeechDetected = false,
                activeSourceTranscript = "",
                activeTranslationText = "",
                liveConnectionStatus = null,
                liveFallbackErrorMessage = null,
                liveFallbackIsAuthError = false,
                statusMessage = "Switched to Offline mode"
            )
        }
        viewModelScope.launch {
            userSettingsDataStore.setExecutionMode(ExecutionMode.OFFLINE)
        }
    }

    fun dismissLiveFallbackBanner() {
        _uiState.update {
            it.copy(
                liveFallbackErrorMessage = null,
                liveFallbackIsAuthError = false
            )
        }
    }

    fun setAudioCaptureMode(mode: AudioCaptureMode) {
        if (_uiState.value.isRecording) return
        viewModelScope.launch {
            userSettingsDataStore.setAudioCaptureMode(mode)
        }
    }

    fun setPreferredMicDevice(deviceId: Int?) {
        if (_uiState.value.isRecording) return
        viewModelScope.launch {
            userSettingsDataStore.setPreferredMicDeviceId(deviceId)
        }
    }

    fun refreshInputDevices() {
        _uiState.update {
            it.copy(availableInputDevices = audioInputDeviceManager.getAvailableInputDevices())
        }
    }

    fun onStartRecording() {
        val state = _uiState.value
        if (state.isRecording || state.isTranslating) return

        if (state.executionMode == ExecutionMode.ONLINE_LIVE) {
            startOnlineLiveRecording(state)
            return
        }

        modelStorageManager.refreshDiskStatesSync()
        speechToTextEngine.refreshRoutingStatus(state.sourceLanguage)
        if (!speechToTextEngine.isReadyForLanguage(state.sourceLanguage)) {
            val missingMessage = if (state.sourceLanguage == AppLanguage.PERSIAN) {
                "Download Shenava Persian (or a Whisper pack) in Model Manager for Persian STT, or tap Demo."
            } else {
                "Download a Whisper STT pack in Model Manager for live STT, or tap Demo."
            }
            _uiState.update {
                it.copy(
                    areSttModelsReady = false,
                    sttRouterStatus = speechToTextEngine.routerStatus.value,
                    statusMessage = missingMessage
                )
            }
            return
        }

        translationJob?.cancel()
        recordingJob?.cancel()

        val sourceLang = state.sourceLanguage
        val captureMode = state.audioCaptureMode
        val isMeetingRoom = captureMode == AudioCaptureMode.MEETING_ROOM
        val maxGain = state.micSensitivityMaxGain
        val preferredDevice = audioInputDeviceManager.findAudioDeviceInfo(state.preferredMicDeviceId)

        _uiState.update {
            it.copy(
                isRecording = true,
                audioRmsLevel = 0f,
                isSpeechDetected = false,
                activeSourceTranscript = "",
                activeTranslationText = "",
                statusMessage = null
            )
        }

        recordingJob = viewModelScope.launch {
            try {
                // In sequential/low-RAM mode, release loaded LLM before bringing up STT.
                val memorySnapshot = deviceMemoryMonitor.snapshot()
                _uiState.update { it.copy(memorySnapshot = memorySnapshot) }
                if ((_uiState.value.sequentialLowRamMode || deviceCapabilityChecker.shouldTriggerSequentialRelease()) &&
                    liteRtLmEngineOwner.state.value is LlmEngineState.Ready
                ) {
                    liteRtLmEngineOwner.release()
                }

                speechToTextEngine.startTurn(
                    sourceLanguage = sourceLang,
                    meetingRoomMode = isMeetingRoom
                )
                pcmAudioRecorder.recordStream(
                    config = AudioCaptureConfig(
                        mode = captureMode,
                        maxGain = maxGain,
                        preferredDevice = preferredDevice
                    )
                )
                    .catch { err ->
                        _uiState.update {
                            it.copy(
                                isRecording = false,
                                audioRmsLevel = 0f,
                                isSpeechDetected = false,
                                statusMessage = err.message ?: "Audio capture error"
                            )
                        }
                    }
                    .collect { frame ->
                        val update = speechToTextEngine.acceptAudioChunk(frame.samples)
                        _uiState.update {
                            it.copy(
                                audioRmsLevel = frame.rmsLevel,
                                isSpeechDetected = update.isSpeechDetected,
                                activeSourceTranscript = update.accumulatedTranscript
                            )
                        }
                    }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isRecording = false,
                        audioRmsLevel = 0f,
                        isSpeechDetected = false,
                        statusMessage = t.message ?: "Failed to start STT turn"
                    )
                }
            }
        }
    }

    private fun startOnlineLiveRecording(state: InterpreterUiState) {
        translationJob?.cancel()
        recordingJob?.cancel()
        liveEventsJob?.cancel()
        liveFinalizeTimeoutJob?.cancel()
        completedLiveTurnDuringRecording = false

        val sourceLang = state.sourceLanguage
        val targetLang = state.targetLanguage
        val captureMode = state.audioCaptureMode
        val maxGain = state.micSensitivityMaxGain
        val preferredDevice = audioInputDeviceManager.findAudioDeviceInfo(state.preferredMicDeviceId)

        _uiState.update {
            it.copy(
                isRecording = true,
                audioRmsLevel = 0f,
                isSpeechDetected = false,
                activeSourceTranscript = "",
                activeTranslationText = "",
                activeTranslationSource = TranslationSource.CLOUD_GEMINI,
                liveConnectionStatus = "Connecting to Gemini Live...",
                liveFallbackErrorMessage = null,
                liveFallbackIsAuthError = false,
                statusMessage = null
            )
        }

        recordingJob = viewModelScope.launch {
            val apiKey = apiKeyStore.getApiKey()?.trim().orEmpty()
            if (apiKey.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isRecording = false,
                        audioRmsLevel = 0f,
                        isSpeechDetected = false,
                        liveConnectionStatus = null,
                        liveFallbackErrorMessage = "Gemini API key missing. Add your key in Settings or switch to Offline mode.",
                        liveFallbackIsAuthError = true
                    )
                }
                return@launch
            }

            val resolvedSessionId = state.sessionId ?: interpreterRepository.ensureActiveSession(
                sourceLang,
                targetLang
            ).id
            val glossary = glossaryRepository.observeActiveEntriesForPair(
                sourceLang.code,
                targetLang.code
            ).first()
            val systemInstruction = translationPromptBuilder.buildLiveInterpreterInstruction(
                sourceLanguage = sourceLang,
                targetLanguage = targetLang,
                glossaryEntries = glossary,
                recentTurns = state.turns.takeLast(3),
                outputMode = state.interpretationMode
            )

            liveEventsJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                geminiLiveClient.events.collect { event ->
                    when (event) {
                        GeminiLiveEvent.Connecting -> {
                            _uiState.update {
                                it.copy(liveConnectionStatus = "Connecting to Gemini Live...")
                            }
                        }

                        GeminiLiveEvent.Connected -> {
                            _uiState.update {
                                it.copy(liveConnectionStatus = "Live • gemini-3.8-live")
                            }
                        }

                        is GeminiLiveEvent.InputTranscriptUpdated -> {
                            _uiState.update {
                                it.copy(
                                    activeSourceTranscript = event.accumulatedTranscript,
                                    isSpeechDetected = true
                                )
                            }
                        }

                        is GeminiLiveEvent.TranslationDelta -> {
                            _uiState.update {
                                it.copy(
                                    activeTranslationText = event.accumulatedTranslation,
                                    activeTranslationSource = TranslationSource.CLOUD_GEMINI
                                )
                            }
                        }

                        is GeminiLiveEvent.TurnCompleted -> {
                            liveFinalizeTimeoutJob?.cancel()
                            val currentState = _uiState.value
                            val finalSource = event.finalSourceTranscript
                                .ifBlank { currentState.activeSourceTranscript }
                                .ifBlank { "(Live speech)" }
                            val finalTranslation = event.finalTranslation
                                .ifBlank { currentState.activeTranslationText }
                                .trim()

                            if (finalTranslation.isNotEmpty()) {
                                interpreterRepository.addTurn(
                                    sessionId = resolvedSessionId,
                                    sourceLanguage = sourceLang,
                                    targetLanguage = targetLang,
                                    sourceText = finalSource,
                                    translatedText = finalTranslation,
                                    translationSource = TranslationSource.CLOUD_GEMINI
                                )
                                completedLiveTurnDuringRecording = true
                            }

                            if (currentState.isRecording) {
                                // Server VAD completed an utterance while user is still recording;
                                // keep the WebSocket open for additional speech until user stops.
                                _uiState.update {
                                    it.copy(
                                        activeSourceTranscript = "",
                                        activeTranslationText = ""
                                    )
                                }
                            } else {
                                geminiLiveClient.close()
                                _uiState.update {
                                    it.copy(
                                        isRecording = false,
                                        isTranslating = false,
                                        audioRmsLevel = 0f,
                                        isSpeechDetected = false,
                                        activeSourceTranscript = "",
                                        activeTranslationText = "",
                                        activeTranslationSource = TranslationSource.CLOUD_GEMINI,
                                        liveConnectionStatus = null,
                                        statusMessage = if (finalTranslation.isEmpty() && !completedLiveTurnDuringRecording) {
                                            "No speech detected in Gemini Live turn."
                                        } else null
                                    )
                                }
                                liveEventsJob?.cancel()
                            }
                        }

                        is GeminiLiveEvent.Error -> {
                            liveFinalizeTimeoutJob?.cancel()
                            recordingJob?.cancel()
                            geminiLiveClient.close()
                            _uiState.update {
                                it.copy(
                                    isRecording = false,
                                    isTranslating = false,
                                    audioRmsLevel = 0f,
                                    isSpeechDetected = false,
                                    liveConnectionStatus = null,
                                    liveFallbackErrorMessage = event.message,
                                    liveFallbackIsAuthError = event.isAuthError
                                )
                            }
                            liveEventsJob?.cancel()
                        }
                    }
                }
            }

            geminiLiveClient.startSession(
                apiKey = apiKey,
                config = GeminiLiveSessionConfig(
                    sourceLanguage = sourceLang,
                    targetLanguage = targetLang,
                    systemInstruction = systemInstruction
                )
            )

            pcmAudioRecorder.recordStream(
                config = AudioCaptureConfig(
                    mode = captureMode,
                    maxGain = maxGain,
                    preferredDevice = preferredDevice
                )
            )
                .catch { err ->
                    geminiLiveClient.close()
                    liveEventsJob?.cancel()
                    _uiState.update {
                        it.copy(
                            isRecording = false,
                            isTranslating = false,
                            audioRmsLevel = 0f,
                            isSpeechDetected = false,
                            liveConnectionStatus = null,
                            liveFallbackErrorMessage = err.message ?: "Audio capture error during Online Live session.",
                            liveFallbackIsAuthError = false
                        )
                    }
                }
                .collect { frame ->
                    geminiLiveClient.sendPcmChunk(frame.samples)
                    _uiState.update {
                        it.copy(
                            audioRmsLevel = frame.rmsLevel,
                            isSpeechDetected = frame.rmsLevel > 0.02f
                        )
                    }
                }
        }
    }

    fun onStopRecordingAndTranslate() {
        if (!_uiState.value.isRecording) return

        val state = _uiState.value
        if (state.executionMode == ExecutionMode.ONLINE_LIVE) {
            stopOnlineLiveRecording(state)
            return
        }

        _uiState.update {
            it.copy(
                isRecording = false,
                audioRmsLevel = 0f,
                isSpeechDetected = false
            )
        }

        translationJob = viewModelScope.launch {
            recordingJob?.cancelAndJoin()
            recordingJob = null

            val transcript = runCatching { speechToTextEngine.finishTurn() }
                .getOrElse { _uiState.value.activeSourceTranscript }
                .trim()

            if (transcript.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isTranslating = false,
                        activeSourceTranscript = "",
                        statusMessage = "No speech detected — hold or speak clearly closer to the mic."
                    )
                }
                return@launch
            }

            translateAndPersistTurn(
                transcript = transcript,
                sourceLanguage = state.sourceLanguage,
                targetLanguage = state.targetLanguage,
                recentTurns = state.turns.takeLast(3),
                sessionId = state.sessionId,
                outputMode = state.interpretationMode
            )
        }
    }

    private fun stopOnlineLiveRecording(state: InterpreterUiState) {
        _uiState.update {
            it.copy(
                isRecording = false,
                isTranslating = true,
                audioRmsLevel = 0f,
                isSpeechDetected = false,
                liveConnectionStatus = "Finalizing Gemini Live turn..."
            )
        }

        translationJob = viewModelScope.launch {
            recordingJob?.cancelAndJoin()
            recordingJob = null
            geminiLiveClient.finishTurn()

            val timeoutMs = if (completedLiveTurnDuringRecording &&
                _uiState.value.activeSourceTranscript.isBlank() &&
                _uiState.value.activeTranslationText.isBlank()
            ) {
                2_500L
            } else {
                LIVE_FINALIZE_TIMEOUT_MS
            }

            liveFinalizeTimeoutJob?.cancel()
            liveFinalizeTimeoutJob = viewModelScope.launch {
                delay(timeoutMs)
                val current = _uiState.value
                if (!current.isTranslating) return@launch

                val partialTranslation = current.activeTranslationText.trim()
                val partialSource = current.activeSourceTranscript
                    .ifBlank { "(Live speech)" }
                if (partialTranslation.isNotEmpty()) {
                    val resolvedSessionId = current.sessionId ?: interpreterRepository.ensureActiveSession(
                        state.sourceLanguage,
                        state.targetLanguage
                    ).id
                    interpreterRepository.addTurn(
                        sessionId = resolvedSessionId,
                        sourceLanguage = state.sourceLanguage,
                        targetLanguage = state.targetLanguage,
                        sourceText = partialSource,
                        translatedText = partialTranslation,
                        translationSource = TranslationSource.CLOUD_GEMINI
                    )
                }

                geminiLiveClient.close()
                liveEventsJob?.cancel()
                _uiState.update {
                    it.copy(
                        isTranslating = false,
                        activeSourceTranscript = "",
                        activeTranslationText = "",
                        liveConnectionStatus = null,
                        liveFallbackErrorMessage = if (partialTranslation.isEmpty() && !completedLiveTurnDuringRecording) {
                            "Gemini Live timed out waiting for a response. Switch to Offline mode to continue."
                        } else null
                    )
                }
            }
        }
    }

    fun onRunDemoTurn() {
        val state = _uiState.value
        if (state.isRecording || state.isTranslating) return

        val transcript = nextDemoUtterance(state.sourceLanguage)
        translationJob?.cancel()
        translationJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isTranslating = true,
                    activeSourceTranscript = transcript,
                    activeTranslationText = "",
                    statusMessage = null
                )
            }
            delay(200L)
            translateAndPersistTurn(
                transcript = transcript,
                sourceLanguage = state.sourceLanguage,
                targetLanguage = state.targetLanguage,
                recentTurns = state.turns.takeLast(3),
                sessionId = state.sessionId,
                preferCloudPolish = state.executionMode == ExecutionMode.ONLINE_LIVE,
                outputMode = state.interpretationMode
            )
        }
    }

    private suspend fun translateAndPersistTurn(
        transcript: String,
        sourceLanguage: AppLanguage,
        targetLanguage: AppLanguage,
        recentTurns: List<InterpreterTurn>,
        sessionId: Long?,
        preferCloudPolish: Boolean = false,
        outputMode: InterpretationOutputMode = InterpretationOutputMode.FULL_TRANSLATION
    ) {
        _uiState.update {
            it.copy(
                isTranslating = true,
                activeSourceTranscript = transcript,
                activeTranslationText = ""
            )
        }

        // OOM safeguard: when sequential low-RAM mode is active or availMem < 1.5 GB,
        // release the active STT engine before LiteRT-LM inference; it lazy-reloads next turn.
        val memorySnapshot = deviceMemoryMonitor.snapshot()
        _uiState.update { it.copy(memorySnapshot = memorySnapshot) }
        if (!preferCloudPolish &&
            modelStorageManager.isLlmModelReady() &&
            (_uiState.value.sequentialLowRamMode || deviceCapabilityChecker.shouldTriggerSequentialRelease()) &&
            speechToTextEngine.state.value is SttEngineState.Ready
        ) {
            speechToTextEngine.releaseActiveEngine()
        }

        val resolvedSessionId = sessionId ?: interpreterRepository.ensureActiveSession(
            sourceLanguage,
            targetLanguage
        ).id

        val glossary = glossaryRepository.observeActiveEntriesForPair(
            sourceLanguage.code,
            targetLanguage.code
        ).first()

        val request = TranslationRequest(
            sourceText = transcript,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
            recentTurns = recentTurns,
            glossaryEntries = glossary,
            preferCloudPolish = preferCloudPolish,
            outputMode = outputMode
        )

        translationRepository.translateStream(request)
            .catch { err ->
                _uiState.update {
                    it.copy(
                        isTranslating = false,
                        statusMessage = err.message ?: "Translation failed"
                    )
                }
            }
            .collect { event ->
                when (event) {
                    is TranslationEvent.Partial -> {
                        _uiState.update {
                            it.copy(
                                activeTranslationText = event.accumulatedText,
                                activeTranslationSource = event.source
                            )
                        }
                    }

                    is TranslationEvent.Completed -> {
                        interpreterRepository.addTurn(
                            sessionId = resolvedSessionId,
                            sourceLanguage = sourceLanguage,
                            targetLanguage = targetLanguage,
                            sourceText = transcript,
                            translatedText = event.finalText,
                            translationSource = event.source
                        )
                        _uiState.update {
                            it.copy(
                                isTranslating = false,
                                activeSourceTranscript = "",
                                activeTranslationText = "",
                                activeTranslationSource = event.source,
                                memorySnapshot = deviceMemoryMonitor.snapshot()
                            )
                        }
                    }
                }
            }
    }

    fun onSwapLanguages() {
        val state = _uiState.value
        if (state.isRecording || state.isTranslating) return
        val newSource = state.targetLanguage
        val newTarget = state.sourceLanguage
        speechToTextEngine.refreshRoutingStatus(newSource)
        viewModelScope.launch {
            userSettingsDataStore.setLanguagePair(newSource, newTarget)
            state.sessionId?.let { id ->
                interpreterRepository.updateSessionLanguages(id, newSource, newTarget)
            }
        }
    }

    fun onSelectLanguagePair(source: AppLanguage, target: AppLanguage) {
        if (_uiState.value.isRecording || _uiState.value.isTranslating) return
        speechToTextEngine.refreshRoutingStatus(source)
        viewModelScope.launch {
            userSettingsDataStore.setLanguagePair(source, target)
            _uiState.value.sessionId?.let { id ->
                interpreterRepository.updateSessionLanguages(id, source, target)
            }
        }
    }

    fun onCloudPolishLatestTurn() {
        val state = _uiState.value
        val latest = state.latestTurn ?: return
        if (state.isCloudPolishing || state.isRecording || state.isTranslating) return

        viewModelScope.launch {
            _uiState.update { it.copy(isCloudPolishing = true, statusMessage = null) }
            val glossary = glossaryRepository.observeActiveEntriesForPair(
                latest.sourceLanguage.code,
                latest.targetLanguage.code
            ).first()

            val result = runCatching {
                translationRepository.polishWithCloud(
                    TranslationRequest(
                        sourceText = latest.sourceText,
                        sourceLanguage = latest.sourceLanguage,
                        targetLanguage = latest.targetLanguage,
                        recentTurns = state.turns.dropLast(1).takeLast(3),
                        glossaryEntries = glossary,
                        preferCloudPolish = true,
                        existingTranslation = latest.translatedText,
                        outputMode = state.interpretationMode
                    )
                )
            }

            result.fold(
                onSuccess = { polished ->
                    interpreterRepository.updateTurnPolishedText(latest.id, polished)
                    _uiState.update {
                        it.copy(
                            isCloudPolishing = false,
                            statusMessage = "Turn #${latest.turnIndex} polished with Gemini"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isCloudPolishing = false,
                            statusMessage = "Cloud Polish failed: ${err.message ?: "check connection or Gemini API key"}"
                        )
                    }
                }
            )
        }
    }

    fun onNextTurnOrClear() {
        val state = _uiState.value
        if (state.isRecording || state.isTranslating) {
            liveFinalizeTimeoutJob?.cancel()
            liveEventsJob?.cancel()
            recordingJob?.cancel()
            translationJob?.cancel()
            geminiLiveClient.close()
            _uiState.update {
                it.copy(
                    isRecording = false,
                    isTranslating = false,
                    audioRmsLevel = 0f,
                    isSpeechDetected = false,
                    activeSourceTranscript = "",
                    activeTranslationText = "",
                    liveConnectionStatus = null
                )
            }
            return
        }

        val sessionId = state.sessionId ?: return
        viewModelScope.launch {
            interpreterRepository.clearSessionTurns(sessionId)
            _uiState.update {
                it.copy(
                    activeSourceTranscript = "",
                    activeTranslationText = "",
                    statusMessage = "Session cleared for next conversation"
                )
            }
        }
    }

    fun onAudioFileSelected(uri: Uri) {
        val state = _uiState.value
        if (state.isRecording || state.isTranslating || state.isImportingAudio) return
        viewModelScope.launch {
            val apiKey = apiKeyStore.getApiKey()?.trim().orEmpty()
            if (apiKey.isEmpty()) {
                _uiState.update {
                    it.copy(
                        statusMessage = "Add your Gemini API key in Settings to import and analyze audio files."
                    )
                }
                return@launch
            }
            val metadata = runCatching { geminiAudioFileClient.inspectAudioFile(uri) }
                .getOrElse { err ->
                    _uiState.update {
                        it.copy(statusMessage = err.message ?: "Unable to read selected audio file.")
                    }
                    return@launch
                }
            _uiState.update {
                it.copy(
                    pendingAudioImport = metadata,
                    audioAnalysisResult = null
                )
            }
        }
    }

    fun onDismissAudioImportPrompt() {
        _uiState.update { it.copy(pendingAudioImport = null) }
    }

    fun onConfirmAudioFileImport(selectedMode: InterpretationOutputMode) {
        val metadata = _uiState.value.pendingAudioImport ?: return
        val state = _uiState.value
        val targetLang = state.targetLanguage
        val sourceLang = state.sourceLanguage

        audioImportJob?.cancel()
        _uiState.update {
            it.copy(
                pendingAudioImport = null,
                isImportingAudio = true,
                audioImportStageText = AudioAnalysisStage.PREPARING.label,
                statusMessage = null
            )
        }

        audioImportJob = viewModelScope.launch {
            val activeGlossary = glossaryRepository.observeActiveEntries().first()
            val result = runCatching {
                geminiAudioFileClient.analyzeAudioFile(
                    metadata = metadata,
                    targetLanguage = targetLang,
                    outputMode = selectedMode,
                    activeGlossaryEntries = activeGlossary,
                    onStageChanged = { stage ->
                        _uiState.update { it.copy(audioImportStageText = stage.label) }
                    }
                )
            }

            result.fold(
                onSuccess = { analysis ->
                    val resolvedSessionId = state.sessionId ?: interpreterRepository.ensureActiveSession(
                        sourceLang,
                        targetLang
                    ).id
                    interpreterRepository.addTurn(
                        sessionId = resolvedSessionId,
                        sourceLanguage = sourceLang,
                        targetLanguage = targetLang,
                        sourceText = analysis.transcript,
                        translatedText = analysis.outputText,
                        translationSource = TranslationSource.CLOUD_GEMINI
                    )
                    _uiState.update {
                        it.copy(
                            isImportingAudio = false,
                            audioImportStageText = null,
                            audioAnalysisResult = analysis,
                            statusMessage = "Analyzed \"${analysis.fileName}\""
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isImportingAudio = false,
                            audioImportStageText = null,
                            statusMessage = err.message ?: "Audio analysis failed."
                        )
                    }
                }
            )
        }
    }

    fun onCancelAudioFileImport() {
        audioImportJob?.cancel()
        audioImportJob = null
        _uiState.update {
            it.copy(
                isImportingAudio = false,
                audioImportStageText = null,
                statusMessage = "Audio import cancelled"
            )
        }
    }

    fun onDismissAudioAnalysisResult() {
        _uiState.update { it.copy(audioAnalysisResult = null) }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun nextDemoUtterance(language: AppLanguage): String {
        val samples = when (language) {
            AppLanguage.ENGLISH -> listOf(
                "Please sign the informed consent form before we schedule your follow-up appointment next Tuesday.",
                "Have you noticed any dizziness when your blood pressure drops below 100?",
                "We will review your lab results together right after the nurse checks your vitals."
            )

            AppLanguage.PERSIAN -> listOf(
                "لطفاً فرم رضایت آگاهانه را امضا کنید تا نوبت پیگیری هفته آینده ثبت شود.",
                "از دیروز صبح هر وقت از جایم بلند می‌شوم سرگیجه دارم و فشارم پایین می‌آید.",
                "دکتر گفت نتیجه آزمایش CBC تا ساعت 4 آماده می‌شود و بعد درباره دارو تصمیم می‌گیریم."
            )

            AppLanguage.SPANISH -> listOf(
                "Por favor firme el formulario de consentimiento informado antes de programar su cita de seguimiento.",
                "¿Ha sentido mareos cuando su presión arterial baja por la mañana?",
                "Revisaremos sus resultados de laboratorio hoy a las 3 de la tarde."
            )
        }
        val selected = samples[demoTurnIndex % samples.size]
        demoTurnIndex++
        return selected
    }

    override fun onCleared() {
        liveFinalizeTimeoutJob?.cancel()
        liveEventsJob?.cancel()
        recordingJob?.cancel()
        translationJob?.cancel()
        audioImportJob?.cancel()
        geminiLiveClient.close()
        super.onCleared()
    }

    private data class SttLlmObserverSnapshot(
        val sttState: SttEngineState,
        val routerStatus: com.example.interpretassist.domain.stt.SttRouterStatus,
        val llmState: LlmEngineState
    )

    companion object {
        private const val LIVE_FINALIZE_TIMEOUT_MS = 12_000L
    }

    class Factory(
        private val interpreterRepository: InterpreterRepository,
        private val glossaryRepository: GlossaryRepository,
        private val translationRepository: TranslationRepository,
        private val userSettingsDataStore: UserSettingsDataStore,
        private val modelStorageManager: ModelStorageManager,
        private val pcmAudioRecorder: PcmAudioRecorder,
        private val audioInputDeviceManager: AudioInputDeviceManager,
        private val speechToTextEngine: SpeechToTextEngine,
        private val liteRtLmEngineOwner: LiteRtLmEngineOwner,
        private val deviceMemoryMonitor: DeviceMemoryMonitor,
        private val deviceCapabilityChecker: DeviceCapabilityChecker,
        private val apiKeyStore: ApiKeyStore,
        private val geminiLiveClient: GeminiLiveClient,
        private val geminiAudioFileClient: GeminiAudioFileClient,
        private val translationPromptBuilder: TranslationPromptBuilder = TranslationPromptBuilder()
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return InterpreterViewModel(
                interpreterRepository = interpreterRepository,
                glossaryRepository = glossaryRepository,
                translationRepository = translationRepository,
                userSettingsDataStore = userSettingsDataStore,
                modelStorageManager = modelStorageManager,
                pcmAudioRecorder = pcmAudioRecorder,
                audioInputDeviceManager = audioInputDeviceManager,
                speechToTextEngine = speechToTextEngine,
                liteRtLmEngineOwner = liteRtLmEngineOwner,
                deviceMemoryMonitor = deviceMemoryMonitor,
                deviceCapabilityChecker = deviceCapabilityChecker,
                apiKeyStore = apiKeyStore,
                geminiLiveClient = geminiLiveClient,
                geminiAudioFileClient = geminiAudioFileClient,
                translationPromptBuilder = translationPromptBuilder
            ) as T
        }
    }
}
