package com.example.interpretassist.ui.models

import com.example.interpretassist.data.llm.LlmEngineState
import com.example.interpretassist.data.memory.DeviceCapabilities
import com.example.interpretassist.data.memory.DeviceMemorySnapshot
import com.example.interpretassist.domain.model.ModelPackSpec
import com.example.interpretassist.domain.model.ModelPackState
import com.example.interpretassist.domain.stt.SttEngineState

data class ModelManagerUiState(
    val packs: List<ModelPackState> = emptyList(),
    val wifiOnly: Boolean = true,
    val sequentialLowRamMode: Boolean = false,
    val memorySnapshot: DeviceMemorySnapshot? = null,
    val deviceCapabilities: DeviceCapabilities? = null,
    val pendingHighRamConfirmPack: ModelPackSpec? = null,
    val areSttModelsReady: Boolean = false,
    val isLlmModelReady: Boolean = false,
    val sttEngineState: SttEngineState = SttEngineState.Unloaded,
    val llmEngineState: LlmEngineState = LlmEngineState.Unloaded,
    val storagePath: String = "",
    val statusMessage: String? = null
)
