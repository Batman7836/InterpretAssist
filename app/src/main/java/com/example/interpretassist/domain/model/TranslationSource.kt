package com.example.interpretassist.domain.model

enum class TranslationSource {
    OFFLINE_LITERT,
    CLOUD_GEMINI,
    MOCK;

    companion object {
        fun fromStoredName(value: String): TranslationSource =
            entries.firstOrNull { it.name == value } ?: MOCK
    }
}
