package com.example.interpretassist.ui.models

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.interpretassist.data.download.ModelDownloadManager
import com.example.interpretassist.data.llm.LiteRtLmEngineOwner
import com.example.interpretassist.data.local.prefs.UserSettingsDataStore
import com.example.interpretassist.data.memory.DeviceCapabilityChecker
import com.example.interpretassist.data.memory.DeviceMemoryMonitor
import com.example.interpretassist.data.models.ModelStorageManager
import com.example.interpretassist.domain.model.ModelPackId
import com.example.interpretassist.domain.model.ModelPackState
import com.example.interpretassist.domain.stt.SpeechToTextEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ModelManagerViewModel(
    private val storageManager: ModelStorageManager,
    private val downloadManager: ModelDownloadManager,
    private val speechToTextEngine: SpeechToTextEngine,
    private val liteRtLmEngineOwner: LiteRtLmEngineOwner,
    private val deviceMemoryMonitor: DeviceMemoryMonitor,
    private val deviceCapabilityChecker: DeviceCapabilityChecker,
    private val userSettingsDataStore: UserSettingsDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ModelManagerUiState(
            storagePath = storageManager.modelsRootDir().absolutePath,
            memorySnapshot = deviceMemoryMonitor.snapshot(),
            deviceCapabilities = deviceCapabilityChecker.detectCapabilities(),
            areSttModelsReady = storageManager.areSttModelsReady(),
            isLlmModelReady = storageManager.isLlmModelReady()
        )
    )
    val uiState: StateFlow<ModelManagerUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            storageManager.refreshDiskStatesSync()
            userSettingsDataStore.initSequentialModeDefaultIfUnset(
                deviceMemoryMonitor.shouldDefaultToSequentialMode()
            )
            combine(
                downloadManager.observeAllPackStates(),
                speechToTextEngine.state,
                liteRtLmEngineOwner.state,
                userSettingsDataStore.settingsFlow
            ) { packs, sttState, llmState, settings ->
                ModelCombineResult(
                    packs = packs,
                    sttState = sttState,
                    llmState = llmState,
                    sequentialLowRamMode = settings.sequentialLowRamMode
                )
            }.collectLatest { result ->
                val capabilities = deviceCapabilityChecker.detectCapabilities()
                val enrichedPacks = result.packs.map { pack ->
                    pack.copy(
                        isRecommendedForDevice = DeviceCapabilityChecker.isRecommendedForTier(
                            spec = pack.spec,
                            tier = capabilities.ramTier
                        ),
                        hasHighRamWarning = DeviceCapabilityChecker.hasHighRamWarning(
                            spec = pack.spec,
                            tier = capabilities.ramTier
                        )
                    )
                }
                _uiState.update {
                    it.copy(
                        packs = enrichedPacks,
                        sequentialLowRamMode = result.sequentialLowRamMode,
                        memorySnapshot = deviceMemoryMonitor.snapshot(),
                        deviceCapabilities = capabilities,
                        areSttModelsReady = storageManager.areSttModelsReady(),
                        isLlmModelReady = storageManager.isLlmModelReady(),
                        sttEngineState = result.sttState,
                        llmEngineState = result.llmState
                    )
                }
            }
        }
    }

    fun setWifiOnly(enabled: Boolean) {
        _uiState.update { it.copy(wifiOnly = enabled) }
    }

    fun setSequentialLowRamMode(enabled: Boolean) {
        viewModelScope.launch {
            userSettingsDataStore.setSequentialLowRamMode(enabled)
        }
    }

    fun onDownloadPack(id: ModelPackId) {
        val spec = storageManager.specFor(id)
        val caps = deviceCapabilityChecker.detectCapabilities()
        if (DeviceCapabilityChecker.hasHighRamWarning(spec, caps.ramTier)) {
            _uiState.update { it.copy(pendingHighRamConfirmPack = spec) }
            return
        }
        downloadManager.enqueueDownload(id = id, wifiOnly = _uiState.value.wifiOnly)
    }

    fun onConfirmHighRamDownload() {
        val pending = _uiState.value.pendingHighRamConfirmPack ?: return
        _uiState.update { it.copy(pendingHighRamConfirmPack = null) }
        downloadManager.enqueueDownload(id = pending.id, wifiOnly = _uiState.value.wifiOnly)
    }

    fun onDismissHighRamDownload() {
        _uiState.update { it.copy(pendingHighRamConfirmPack = null) }
    }

    fun onCancelDownload(id: ModelPackId) {
        downloadManager.cancelDownload(id)
    }

    fun onVerifyPack(id: ModelPackId) {
        viewModelScope.launch {
            val ok = storageManager.verifyPack(id)
            _uiState.update {
                it.copy(
                    areSttModelsReady = storageManager.areSttModelsReady(),
                    isLlmModelReady = storageManager.isLlmModelReady(),
                    statusMessage = if (ok) "Model files verified on disk" else "Verification failed — file missing or corrupt"
                )
            }
        }
    }

    fun onDeletePack(id: ModelPackId) {
        viewModelScope.launch {
            when (id) {
                ModelPackId.SILERO_VAD,
                ModelPackId.SHENAVA_RIZEH_PERSIAN,
                ModelPackId.SHENAVA_PERSIAN,
                ModelPackId.WHISPER_TINY_MULTILINGUAL,
                ModelPackId.WHISPER_BASE_MULTILINGUAL,
                ModelPackId.WHISPER_SMALL_MULTILINGUAL,
                ModelPackId.WHISPER_LARGE_V3_TURBO -> speechToTextEngine.release()

                ModelPackId.QWEN_3_0_6B_LITERT_LM,
                ModelPackId.GEMMA_4_LITERT_LM -> liteRtLmEngineOwner.release()
            }
            storageManager.deletePack(id)
            _uiState.update {
                it.copy(
                    areSttModelsReady = storageManager.areSttModelsReady(),
                    isLlmModelReady = storageManager.isLlmModelReady(),
                    statusMessage = "Deleted model files"
                )
            }
        }
    }

    fun onLoadSttEngine() {
        viewModelScope.launch {
            val result = speechToTextEngine.loadFromDisk(forceReload = true)
            _uiState.update {
                it.copy(
                    memorySnapshot = deviceMemoryMonitor.snapshot(),
                    deviceCapabilities = deviceCapabilityChecker.detectCapabilities(),
                    statusMessage = result.fold(
                        onSuccess = { "STT engine loaded and ready" },
                        onFailure = { err -> err.message ?: "Failed to load STT engine" }
                    )
                )
            }
        }
    }

    fun onLoadLlmEngine() {
        viewModelScope.launch {
            val modelFile = storageManager.resolveActiveLitertModelFile()
            if (modelFile == null) {
                _uiState.update { it.copy(statusMessage = "Download a .litertlm pack first") }
                return@launch
            }
            if (_uiState.value.sequentialLowRamMode || deviceCapabilityChecker.shouldTriggerSequentialRelease()) {
                speechToTextEngine.releaseActiveEngine()
            }
            val result = liteRtLmEngineOwner.ensureInitialized(modelFile = modelFile, preferGpu = true)
            _uiState.update {
                it.copy(
                    memorySnapshot = deviceMemoryMonitor.snapshot(),
                    deviceCapabilities = deviceCapabilityChecker.detectCapabilities(),
                    statusMessage = result.fold(
                        onSuccess = { "LiteRT-LM engine initialized (${modelFile.name})" },
                        onFailure = { err -> err.message ?: "Failed to initialize LiteRT-LM" }
                    )
                )
            }
        }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private data class ModelCombineResult(
        val packs: List<ModelPackState>,
        val sttState: com.example.interpretassist.domain.stt.SttEngineState,
        val llmState: com.example.interpretassist.data.llm.LlmEngineState,
        val sequentialLowRamMode: Boolean
    )

    class Factory(
        private val storageManager: ModelStorageManager,
        private val downloadManager: ModelDownloadManager,
        private val speechToTextEngine: SpeechToTextEngine,
        private val liteRtLmEngineOwner: LiteRtLmEngineOwner,
        private val deviceMemoryMonitor: DeviceMemoryMonitor,
        private val deviceCapabilityChecker: DeviceCapabilityChecker,
        private val userSettingsDataStore: UserSettingsDataStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ModelManagerViewModel(
                storageManager = storageManager,
                downloadManager = downloadManager,
                speechToTextEngine = speechToTextEngine,
                liteRtLmEngineOwner = liteRtLmEngineOwner,
                deviceMemoryMonitor = deviceMemoryMonitor,
                deviceCapabilityChecker = deviceCapabilityChecker,
                userSettingsDataStore = userSettingsDataStore
            ) as T
        }
    }
}
