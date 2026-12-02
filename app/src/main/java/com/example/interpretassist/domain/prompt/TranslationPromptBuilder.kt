package com.example.interpretassist.domain.prompt

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.core.model.InterpretationOutputMode
import com.example.interpretassist.domain.model.GlossaryEntry
import com.example.interpretassist.domain.model.InterpreterTurn
import com.example.interpretassist.domain.repository.TranslationRequest

data class BuiltTranslationPrompt(
    val systemInstruction: String,
    val userPrompt: String,
    val matchedGlossaryEntries: List<GlossaryEntry>
)

class TranslationPromptBuilder {

    fun build(
        request: TranslationRequest,
        maxHistoryTurns: Int = DEFAULT_HISTORY_TURNS
    ): BuiltTranslationPrompt {
        val recentWindow = request.recentTurns.takeLast(maxHistoryTurns.coerceIn(1, 3))
        val matchedGlossary = findMatchingGlossaryEntries(request, recentWindow)

        val systemInstruction = buildSystemInstruction(
            request = request,
            matchedGlossary = matchedGlossary,
            forCloudPolish = false
        )

        val userPrompt = buildString {
            appendRecentContext(recentWindow)
            appendLine("Current speaker turn (${request.sourceLanguage.displayName}):")
            appendLine(request.sourceText.trim())
            appendLine()
            if (request.outputMode == InterpretationOutputMode.ASSISTANT_NOTES) {
                append("Consecutive memory-aid bullet notes in ${request.targetLanguage.displayName}:")
            } else {
                append("Spoken ${request.targetLanguage.displayName} translation:")
            }
        }

        return BuiltTranslationPrompt(
            systemInstruction = systemInstruction,
            userPrompt = userPrompt,
            matchedGlossaryEntries = matchedGlossary
        )
    }

    fun buildCloudPolishPrompt(
        request: TranslationRequest,
        maxHistoryTurns: Int = DEFAULT_HISTORY_TURNS
    ): BuiltTranslationPrompt {
        val recentWindow = request.recentTurns.takeLast(maxHistoryTurns.coerceIn(1, 3))
        val matchedGlossary = findMatchingGlossaryEntries(request, recentWindow)

        val systemInstruction = buildSystemInstruction(
            request = request,
            matchedGlossary = matchedGlossary,
            forCloudPolish = true
        )

        val userPrompt = buildString {
            appendRecentContext(recentWindow)
            appendLine("Original speaker turn (${request.sourceLanguage.displayName}):")
            appendLine(request.sourceText.trim())
            if (!request.existingTranslation.isNullOrBlank()) {
                appendLine()
                appendLine("Initial on-device draft (${request.targetLanguage.displayName}):")
                appendLine(request.existingTranslation.trim())
            }
            appendLine()
            if (request.outputMode == InterpretationOutputMode.ASSISTANT_NOTES) {
                append("Refined consecutive memory-aid bullet notes in ${request.targetLanguage.displayName}:")
            } else {
                append("Polished spoken ${request.targetLanguage.displayName} interpretation:")
            }
        }

        return BuiltTranslationPrompt(
            systemInstruction = systemInstruction,
            userPrompt = userPrompt,
            matchedGlossaryEntries = matchedGlossary
        )
    }

    fun buildLiveInterpreterInstruction(
        sourceLanguage: AppLanguage,
        targetLanguage: AppLanguage,
        glossaryEntries: List<GlossaryEntry>,
        recentTurns: List<InterpreterTurn>,
        maxHistoryTurns: Int = DEFAULT_HISTORY_TURNS,
        outputMode: InterpretationOutputMode = InterpretationOutputMode.FULL_TRANSLATION
    ): String {
        val recentWindow = recentTurns.takeLast(maxHistoryTurns.coerceIn(1, 3))
        val pairGlossary = activePairGlossary(
            glossaryEntries = glossaryEntries,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage
        )

        return buildString {
            if (outputMode == InterpretationOutputMode.ASSISTANT_NOTES) {
                appendLine(
                    "You are a consecutive interpreting assistant listening to spoken " +
                        "${sourceLanguage.displayName} (${sourceLanguage.code}) audio and producing " +
                        "memory-aid notes in ${targetLanguage.displayName} (${targetLanguage.code})."
                )
                appendLine("Rules:")
                appendLine("- $ASSISTANT_MODE_RULE")
                appendLine("- Maintain pronoun, gender, and name consistency with the recent conversation context.")
            } else {
                appendLine(
                    "You are a professional consecutive interpreter listening to spoken " +
                        "${sourceLanguage.displayName} (${sourceLanguage.code}) audio and translating " +
                        "into ${targetLanguage.displayName} (${targetLanguage.code})."
                )
                appendLine("Rules:")
                appendLine("- Output ONLY the translation in natural, concise spoken-register phrasing ready to be read aloud.")
                appendLine("- Preserve all numbers, measurements, dates, medication names, and proper nouns accurately.")
                appendLine("- Do not add explanations, translator notes, quotation marks, or markdown formatting.")
                appendLine("- Maintain pronoun, gender, and name consistency with the recent conversation context.")
            }
            if (pairGlossary.isNotEmpty()) {
                appendLine("Required Terminology (use these exact target terms when heard):")
                appendGlossaryLines(pairGlossary)
            }
            if (recentWindow.isNotEmpty()) {
                appendLine("Recent conversation context (for consistency only — do NOT re-translate):")
                recentWindow.forEach { turn ->
                    appendLine(
                        "[Turn ${turn.turnIndex} | ${turn.sourceLanguage.code}->${turn.targetLanguage.code}] " +
                            "Speaker: ${turn.sourceText} | Interpreter: ${turn.displayTranslation}"
                    )
                }
            }
        }.trim()
    }

    fun buildAudioFileSystemInstruction(
        targetLanguage: AppLanguage,
        glossaryEntries: List<GlossaryEntry>,
        outputMode: InterpretationOutputMode
    ): String {
        val activeGlossary = glossaryEntries
            .filter { it.isCollectionActive && it.sourceTerm.isNotBlank() && it.targetTerm.isNotBlank() }
            .take(MAX_AUDIO_FILE_GLOSSARY_ENTRIES)

        return buildString {
            appendLine(
                "You are a professional consecutive interpreter analyzing a recorded audio file " +
                    "with target language ${targetLanguage.displayName} (${targetLanguage.code})."
            )
            appendLine("Rules:")
            if (outputMode == InterpretationOutputMode.ASSISTANT_NOTES) {
                appendLine("- First transcribe the spoken audio accurately in its original language under a `## Transcript` heading.")
                appendLine("- Then under a `## Assistant Notes` heading, follow this instruction strictly: $ASSISTANT_MODE_RULE")
            } else {
                appendLine("- First transcribe the spoken audio accurately in its original language under a `## Transcript` heading.")
                appendLine("- Then under a `## Translation` heading, provide a faithful, natural spoken-register translation in ${targetLanguage.displayName}.")
                appendLine("- Preserve all numbers, measurements, dates, medication names, and proper nouns accurately.")
            }
            if (activeGlossary.isNotEmpty()) {
                appendLine("Required Active Glossary Terminology (apply strictly):")
                appendGlossaryLines(activeGlossary)
            }
        }.trim()
    }

    private fun activePairGlossary(
        glossaryEntries: List<GlossaryEntry>,
        sourceLanguage: AppLanguage,
        targetLanguage: AppLanguage
    ): List<GlossaryEntry> {
        return glossaryEntries
            .filter { entry ->
                entry.isCollectionActive &&
                    entry.sourceTerm.isNotBlank() &&
                    entry.targetTerm.isNotBlank() &&
                    entry.sourceLanguageCode.equals(sourceLanguage.code, ignoreCase = true) &&
                    entry.targetLanguageCode.equals(targetLanguage.code, ignoreCase = true)
            }
            .take(MAX_LIVE_GLOSSARY_ENTRIES)
    }

    private fun findMatchingGlossaryEntries(
        request: TranslationRequest,
        recentWindow: List<InterpreterTurn>
    ): List<GlossaryEntry> {
        val combinedContext = buildString {
            recentWindow.forEach {
                append(it.sourceText)
                append(' ')
            }
            append(request.sourceText)
        }
        return request.glossaryEntries.filter { entry ->
            entry.isCollectionActive &&
                entry.sourceTerm.isNotBlank() &&
                combinedContext.contains(entry.sourceTerm, ignoreCase = true)
        }
    }

    private fun buildSystemInstruction(
        request: TranslationRequest,
        matchedGlossary: List<GlossaryEntry>,
        forCloudPolish: Boolean
    ): String = buildString {
        if (request.outputMode == InterpretationOutputMode.ASSISTANT_NOTES) {
            appendLine(
                "You are a consecutive interpreting assistant working from " +
                    "${request.sourceLanguage.displayName} (${request.sourceLanguage.code}) " +
                    "into ${request.targetLanguage.displayName} (${request.targetLanguage.code})."
            )
            appendLine("Rules:")
            appendLine("- $ASSISTANT_MODE_RULE")
            if (forCloudPolish) {
                appendLine("- Refine the memory-aid bullet points so every number, date, percentage, amount, and proper noun is wrapped in **bold** and glossary terms are strictly respected.")
            }
            appendLine("- Maintain pronoun, gender, and name consistency with the recent conversation context.")
        } else {
            appendLine(
                "You are a professional consecutive interpreter translating from " +
                    "${request.sourceLanguage.displayName} (${request.sourceLanguage.code}) " +
                    "to ${request.targetLanguage.displayName} (${request.targetLanguage.code})."
            )
            appendLine("Rules:")
            if (forCloudPolish) {
                appendLine("- Refine and polish the interpretation into natural, idiomatic, concise spoken-register phrasing ready to be read aloud.")
                appendLine("- Fix any awkward phrasing, ASR transcription artifacts, or literal idioms while staying 100% faithful to the speaker's meaning.")
            } else {
                appendLine("- Output ONLY the translation in natural, concise spoken-register phrasing ready to be read aloud.")
            }
            appendLine("- Preserve all numbers, measurements, dates, medication names, and proper nouns accurately.")
            appendLine("- Do not add explanations, translator notes, quotation marks, or markdown formatting.")
            appendLine("- Maintain pronoun, gender, and name consistency with the recent conversation context.")
        }
        if (matchedGlossary.isNotEmpty()) {
            appendLine("Required Terminology (use these exact target terms when applicable):")
            appendGlossaryLines(matchedGlossary)
        }
    }.trim()

    private fun StringBuilder.appendGlossaryLines(entries: List<GlossaryEntry>) {
        entries.forEach { entry ->
            append("- \"")
            append(entry.sourceTerm)
            append("\" -> \"")
            append(entry.targetTerm)
            append("\"")
            if (!entry.notes.isNullOrBlank()) {
                append(" (")
                append(entry.notes)
                append(")")
            }
            appendLine()
        }
    }

    private fun StringBuilder.appendRecentContext(
        recentWindow: List<InterpreterTurn>
    ) {
        if (recentWindow.isNotEmpty()) {
            appendLine("Recent conversation context (for consistency only — do NOT re-translate):")
            recentWindow.forEach { turn ->
                appendLine(
                    "[Turn ${turn.turnIndex} | ${turn.sourceLanguage.code}->${turn.targetLanguage.code}] " +
                        "Speaker: ${turn.sourceText} | Interpreter: ${turn.displayTranslation}"
                )
            }
            appendLine()
        }
    }

    companion object {
        const val DEFAULT_HISTORY_TURNS = 3
        const val MAX_LIVE_GLOSSARY_ENTRIES = 25
        const val MAX_AUDIO_FILE_GLOSSARY_ENTRIES = 40
        const val ASSISTANT_MODE_RULE =
            "Do NOT write a full translation. Output concise consecutive interpreting notes as short bullet points (max 6–10 words per bullet) in the target language. Immediately wrap ALL numbers, dates, percentages, amounts, and proper nouns (people, organizations, places) in Markdown bold (**like this**). Apply the active glossary terms strictly."
    }
}
