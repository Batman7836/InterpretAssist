package com.example.interpretassist.data.repository

import com.example.interpretassist.data.llm.LiteRtLmEngineOwner
import com.example.interpretassist.data.models.ModelStorageManager
import com.example.interpretassist.domain.model.TranslationSource
import com.example.interpretassist.domain.prompt.TranslationPromptBuilder
import com.example.interpretassist.domain.repository.OfflineTranslator
import com.example.interpretassist.domain.repository.TranslationEvent
import com.example.interpretassist.domain.repository.TranslationRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class OfflineLiteRtTranslator(
    private val storageManager: ModelStorageManager,
    private val engineOwner: LiteRtLmEngineOwner,
    private val promptBuilder: TranslationPromptBuilder = TranslationPromptBuilder()
) : OfflineTranslator {
    override fun isModelAvailable(): Boolean = storageManager.isLlmModelReady()

    override fun translateStream(request: TranslationRequest): Flow<TranslationEvent> = flow {
        val modelFile = storageManager.resolveActiveLitertModelFile()
            ?: throw IllegalStateException("No .litertlm model downloaded on device")

        val built = promptBuilder.build(request)
        var lastText = ""

        engineOwner.generateStream(
            modelFile = modelFile,
            systemInstruction = built.systemInstruction,
            userPrompt = built.userPrompt
        ).collect { accumulated ->
            lastText = accumulated.trim()
            if (lastText.isNotEmpty()) {
                emit(
                    TranslationEvent.Partial(
                        accumulatedText = lastText,
                        source = TranslationSource.OFFLINE_LITERT
                    )
                )
            }
        }

        emit(
            TranslationEvent.Completed(
                finalText = lastText,
                source = TranslationSource.OFFLINE_LITERT
            )
        )
    }
}
