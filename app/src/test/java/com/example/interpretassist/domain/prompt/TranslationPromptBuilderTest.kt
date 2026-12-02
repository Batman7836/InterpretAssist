package com.example.interpretassist.domain.prompt

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.core.model.InterpretationOutputMode
import com.example.interpretassist.domain.model.GlossaryEntry
import com.example.interpretassist.domain.model.InterpreterTurn
import com.example.interpretassist.domain.model.TranslationSource
import com.example.interpretassist.domain.repository.TranslationRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationPromptBuilderTest {

    private val builder = TranslationPromptBuilder()

    @Test
    fun `build keeps sliding window of at most last 3 turns`() {
        val turns = (1..5).map { idx ->
            InterpreterTurn(
                id = idx.toLong(),
                sessionId = 1L,
                turnIndex = idx,
                sourceLanguage = AppLanguage.ENGLISH,
                targetLanguage = AppLanguage.PERSIAN,
                sourceText = "Speaker sentence #$idx",
                translatedText = "ترجمه شماره $idx",
                translationSource = TranslationSource.OFFLINE_LITERT,
                createdAtEpochMs = idx.toLong()
            )
        }

        val request = TranslationRequest(
            sourceText = "Current turn sentence",
            sourceLanguage = AppLanguage.ENGLISH,
            targetLanguage = AppLanguage.PERSIAN,
            recentTurns = turns,
            glossaryEntries = emptyList()
        )

        val built = builder.build(request)

        assertFalse(built.userPrompt.contains("Speaker sentence #1"))
        assertFalse(built.userPrompt.contains("Speaker sentence #2"))
        assertTrue(built.userPrompt.contains("Speaker sentence #3"))
        assertTrue(built.userPrompt.contains("Speaker sentence #4"))
        assertTrue(built.userPrompt.contains("Speaker sentence #5"))
        assertTrue(built.userPrompt.contains("Current turn sentence"))
    }

    @Test
    fun `build injects matching glossary entries case-insensitively from current and recent turns`() {
        val recentTurns = listOf(
            InterpreterTurn(
                id = 1L,
                sessionId = 1L,
                turnIndex = 1,
                sourceLanguage = AppLanguage.ENGLISH,
                targetLanguage = AppLanguage.PERSIAN,
                sourceText = "We need a Blood Pressure reading first.",
                translatedText = "ابتدا باید فشار خون را اندازه بگیریم.",
                translationSource = TranslationSource.OFFLINE_LITERT,
                createdAtEpochMs = 1L
            )
        )
        val glossary = listOf(
            GlossaryEntry(
                id = 1L,
                sourceTerm = "blood pressure",
                targetTerm = "فشار خون",
                sourceLanguageCode = "en",
                targetLanguageCode = "fa",
                notes = "Vital sign",
                createdAtEpochMs = 1L
            ),
            GlossaryEntry(
                id = 2L,
                sourceTerm = "informed consent",
                targetTerm = "رضایت آگاهانه",
                sourceLanguageCode = "en",
                targetLanguageCode = "fa",
                notes = null,
                createdAtEpochMs = 2L
            ),
            GlossaryEntry(
                id = 3L,
                sourceTerm = "cardiology",
                targetTerm = "قلب و عروق",
                sourceLanguageCode = "en",
                targetLanguageCode = "fa",
                notes = null,
                createdAtEpochMs = 3L
            )
        )

        val request = TranslationRequest(
            sourceText = "Please sign the INFORMED CONSENT form now.",
            sourceLanguage = AppLanguage.ENGLISH,
            targetLanguage = AppLanguage.PERSIAN,
            recentTurns = recentTurns,
            glossaryEntries = glossary
        )

        val built = builder.build(request)

        assertEquals(2, built.matchedGlossaryEntries.size)
        assertTrue(built.systemInstruction.contains("\"blood pressure\" -> \"فشار خون\" (Vital sign)"))
        assertTrue(built.systemInstruction.contains("\"informed consent\" -> \"رضایت آگاهانه\""))
        assertFalse(built.systemInstruction.contains("cardiology"))
    }

    @Test
    fun `build includes spoken register rules and language codes`() {
        val request = TranslationRequest(
            sourceText = "Take two tablets after dinner.",
            sourceLanguage = AppLanguage.ENGLISH,
            targetLanguage = AppLanguage.SPANISH,
            recentTurns = emptyList(),
            glossaryEntries = emptyList()
        )

        val built = builder.build(request)

        assertTrue(built.systemInstruction.contains("English (en)"))
        assertTrue(built.systemInstruction.contains("Spanish (es)"))
        assertTrue(built.systemInstruction.contains("spoken-register phrasing"))
        assertTrue(built.userPrompt.contains("Spoken Spanish translation:"))
    }

    @Test
    fun `buildCloudPolishPrompt includes existing draft translation and polish instructions`() {
        val request = TranslationRequest(
            sourceText = "Please take this medicine twice daily.",
            sourceLanguage = AppLanguage.ENGLISH,
            targetLanguage = AppLanguage.PERSIAN,
            recentTurns = emptyList(),
            glossaryEntries = emptyList(),
            preferCloudPolish = true,
            existingTranslation = "لطفاً این دارو را دو بار در روز مصرف کنید."
        )

        val built = builder.buildCloudPolishPrompt(request)

        assertTrue(built.systemInstruction.contains("Refine and polish"))
        assertTrue(built.userPrompt.contains("Initial on-device draft (Persian):"))
        assertTrue(built.userPrompt.contains("لطفاً این دارو را دو بار در روز مصرف کنید."))
        assertTrue(built.userPrompt.contains("Polished spoken Persian interpretation:"))
    }

    @Test
    fun `build and live instruction ignore glossary entries from inactive collections`() {
        val entries = listOf(
            GlossaryEntry(
                id = 1L,
                sourceTerm = "blood pressure",
                targetTerm = "فشار خون",
                sourceLanguageCode = "en",
                targetLanguageCode = "fa",
                notes = "Active",
                createdAtEpochMs = 1L,
                collectionId = 1L,
                isCollectionActive = true
            ),
            GlossaryEntry(
                id = 2L,
                sourceTerm = "cardiology",
                targetTerm = "قلب و عروق",
                sourceLanguageCode = "en",
                targetLanguageCode = "fa",
                notes = "Disabled pack",
                createdAtEpochMs = 2L,
                collectionId = 2L,
                isCollectionActive = false
            )
        )

        val request = TranslationRequest(
            sourceText = "Check blood pressure in cardiology.",
            sourceLanguage = AppLanguage.ENGLISH,
            targetLanguage = AppLanguage.PERSIAN,
            recentTurns = emptyList(),
            glossaryEntries = entries
        )

        val built = builder.build(request)
        assertEquals(1, built.matchedGlossaryEntries.size)
        assertTrue(built.systemInstruction.contains("blood pressure"))
        assertFalse(built.systemInstruction.contains("cardiology"))

        val liveInstruction = builder.buildLiveInterpreterInstruction(
            sourceLanguage = AppLanguage.ENGLISH,
            targetLanguage = AppLanguage.PERSIAN,
            glossaryEntries = entries,
            recentTurns = emptyList()
        )
        assertTrue(liveInstruction.contains("blood pressure"))
        assertFalse(liveInstruction.contains("cardiology"))
    }

    @Test
    fun `assistant mode injects consecutive bullet note and markdown bold rules across offline, live, and audio prompts`() {
        val entries = listOf(
            GlossaryEntry(
                id = 1L,
                sourceTerm = "informed consent",
                targetTerm = "رضایت آگاهانه",
                sourceLanguageCode = "en",
                targetLanguageCode = "fa",
                notes = null,
                createdAtEpochMs = 1L,
                collectionId = 1L,
                isCollectionActive = true
            )
        )

        val request = TranslationRequest(
            sourceText = "Dr. Sara scheduled 12 patients for informed consent on May 4.",
            sourceLanguage = AppLanguage.ENGLISH,
            targetLanguage = AppLanguage.PERSIAN,
            recentTurns = emptyList(),
            glossaryEntries = entries,
            outputMode = InterpretationOutputMode.ASSISTANT_NOTES
        )

        val built = builder.build(request)
        assertTrue(built.systemInstruction.contains("Do NOT write a full translation"))
        assertTrue(built.systemInstruction.contains("max 6–10 words per bullet"))
        assertTrue(built.systemInstruction.contains("**like this**"))
        assertTrue(built.systemInstruction.contains("رضایت آگاهانه"))
        assertTrue(built.userPrompt.contains("memory-aid bullet notes"))

        val liveInstruction = builder.buildLiveInterpreterInstruction(
            sourceLanguage = AppLanguage.ENGLISH,
            targetLanguage = AppLanguage.PERSIAN,
            glossaryEntries = entries,
            recentTurns = emptyList(),
            outputMode = InterpretationOutputMode.ASSISTANT_NOTES
        )
        assertTrue(liveInstruction.contains("Do NOT write a full translation"))
        assertTrue(liveInstruction.contains("**like this**"))

        val audioInstruction = builder.buildAudioFileSystemInstruction(
            targetLanguage = AppLanguage.PERSIAN,
            glossaryEntries = entries,
            outputMode = InterpretationOutputMode.ASSISTANT_NOTES
        )
        assertTrue(audioInstruction.contains("## Transcript"))
        assertTrue(audioInstruction.contains("## Assistant Notes"))
        assertTrue(audioInstruction.contains("**like this**"))
        assertTrue(audioInstruction.contains("رضایت آگاهانه"))
    }
}
