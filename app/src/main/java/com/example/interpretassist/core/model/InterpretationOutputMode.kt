package com.example.interpretassist.core.model

enum class InterpretationOutputMode(
    val prefValue: String,
    val label: String,
    val subtitle: String
) {
    FULL_TRANSLATION(
        prefValue = "full_translation",
        label = "Full Translation",
        subtitle = "Complete spoken-register translation"
    ),
    ASSISTANT_NOTES(
        prefValue = "assistant_notes",
        label = "Assistant Mode",
        subtitle = "Consecutive memory-aid bullets with bolded numbers & proper nouns"
    );

    companion object {
        fun fromPrefValue(value: String?): InterpretationOutputMode {
            return entries.firstOrNull { it.prefValue == value } ?: FULL_TRANSLATION
        }
    }
}
