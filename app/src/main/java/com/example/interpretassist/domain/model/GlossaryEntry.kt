package com.example.interpretassist.domain.model

data class GlossaryEntry(
    val id: Long,
    val sourceTerm: String,
    val targetTerm: String,
    val sourceLanguageCode: String,
    val targetLanguageCode: String,
    val notes: String? = null,
    val createdAtEpochMs: Long,
    val collectionId: Long = 1L,
    val isCollectionActive: Boolean = true
)
