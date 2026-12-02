package com.example.interpretassist.domain.repository

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.core.model.InterpretationOutputMode
import com.example.interpretassist.domain.model.GlossaryEntry
import com.example.interpretassist.domain.model.InterpreterTurn
import com.example.interpretassist.domain.model.TranslationSource
import kotlinx.coroutines.flow.Flow

data class TranslationRequest(
    val sourceText: String,
    val sourceLanguage: AppLanguage,
    val targetLanguage: AppLanguage,
    val recentTurns: List<InterpreterTurn>,
    val glossaryEntries: List<GlossaryEntry>,
    val preferCloudPolish: Boolean = false,
    val existingTranslation: String? = null,
    val outputMode: InterpretationOutputMode = InterpretationOutputMode.FULL_TRANSLATION
)

sealed interface TranslationEvent {
    data class Partial(val accumulatedText: String, val source: TranslationSource) : TranslationEvent
    data class Completed(val finalText: String, val source: TranslationSource) : TranslationEvent
}

interface OfflineTranslator {
    fun isModelAvailable(): Boolean
    fun translateStream(request: TranslationRequest): Flow<TranslationEvent>
}

interface CloudTranslator {
    fun isAvailable(): Boolean
    fun translateStream(request: TranslationRequest): Flow<TranslationEvent>
    suspend fun polishWithCloud(request: TranslationRequest): String
}

interface TranslationRepository {
    fun translateStream(request: TranslationRequest): Flow<TranslationEvent>
    suspend fun polishWithCloud(request: TranslationRequest): String
}
