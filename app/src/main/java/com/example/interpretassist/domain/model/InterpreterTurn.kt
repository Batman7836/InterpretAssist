package com.example.interpretassist.domain.model

import com.example.interpretassist.core.model.AppLanguage

data class InterpreterTurn(
    val id: Long,
    val sessionId: Long,
    val turnIndex: Int,
    val sourceLanguage: AppLanguage,
    val targetLanguage: AppLanguage,
    val sourceText: String,
    val translatedText: String,
    val polishedText: String? = null,
    val translationSource: TranslationSource,
    val createdAtEpochMs: Long
) {
    val displayTranslation: String
        get() = polishedText ?: translatedText

    val isCloudPolished: Boolean
        get() = !polishedText.isNullOrBlank()
}
