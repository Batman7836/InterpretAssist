package com.example.interpretassist.domain.model

import com.example.interpretassist.core.model.AppLanguage

data class Session(
    val id: Long,
    val title: String,
    val sourceLanguage: AppLanguage,
    val targetLanguage: AppLanguage,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)
