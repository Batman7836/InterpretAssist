package com.example.interpretassist.data.stt

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.domain.stt.SttEngine
import com.example.interpretassist.domain.stt.SttEngineKind
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartSttRouterTest {

    private val samplePcm = FloatArray(1600) { 0.05f }

    @Test
    fun `fa and fa-IR route to Shenava when installed`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val shenava = FakeSttEngine(
            kind = SttEngineKind.SHENAVA,
            displayName = "Shenava Persian (Koochik v1.0)",
            available = true,
            transcriptPrefix = "shenava"
        )
        val whisper = FakeSttEngine(
            kind = SttEngineKind.WHISPER,
            displayName = "Whisper Base (int8)",
            available = true,
            transcriptPrefix = "whisper"
        )

        val router = SmartSttRouter(
            shenavaEngine = shenava,
            whisperEngine = whisper,
            isConstrainedMemory = { false },
            ioDispatcher = testDispatcher
        )

        val faResult = router.transcribe(samplePcm, "fa")
        val faIrResult = router.transcribe(samplePcm, "fa-IR")
        val persianResult = router.transcribe(samplePcm, "persian")

        assertEquals("shenava:fa", faResult)
        assertEquals("shenava:fa", faIrResult)
        assertEquals("shenava:fa", persianResult)
        assertEquals(listOf("fa", "fa", "fa"), shenava.transcribedLanguages)
        assertTrue(whisper.transcribedLanguages.isEmpty())
        assertEquals(SttEngineKind.SHENAVA, router.routerStatus.value.activeEngine)
        assertFalse(router.routerStatus.value.shouldPromptShenavaDownload)
    }

    @Test
    fun `fa falls back to Whisper with language forced to fa when Shenava is missing`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val shenava = FakeSttEngine(
            kind = SttEngineKind.SHENAVA,
            displayName = "Shenava Persian (Koochik v1.0)",
            available = false
        )
        val whisper = FakeSttEngine(
            kind = SttEngineKind.WHISPER,
            displayName = "Whisper Base (int8)",
            available = true,
            transcriptPrefix = "whisper"
        )

        val router = SmartSttRouter(
            shenavaEngine = shenava,
            whisperEngine = whisper,
            isConstrainedMemory = { false },
            ioDispatcher = testDispatcher
        )

        router.refreshRoutingStatus(AppLanguage.PERSIAN)
        assertTrue(router.routerStatus.value.shouldPromptShenavaDownload)
        assertEquals(SttEngineKind.WHISPER, router.routerStatus.value.activeEngine)

        val result = router.transcribe(samplePcm, "fa-IR")

        assertEquals("whisper:fa", result)
        assertEquals(listOf("fa"), whisper.transcribedLanguages)
        assertTrue(shenava.transcribedLanguages.isEmpty())
        assertTrue(router.routerStatus.value.shouldPromptShenavaDownload)
    }

    @Test
    fun `en and es always route to Whisper even when Shenava is installed`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val shenava = FakeSttEngine(
            kind = SttEngineKind.SHENAVA,
            displayName = "Shenava Persian (Koochik v1.0)",
            available = true
        )
        val whisper = FakeSttEngine(
            kind = SttEngineKind.WHISPER,
            displayName = "Whisper Base (int8)",
            available = true,
            transcriptPrefix = "whisper"
        )

        val router = SmartSttRouter(
            shenavaEngine = shenava,
            whisperEngine = whisper,
            isConstrainedMemory = { false },
            ioDispatcher = testDispatcher
        )

        val enResult = router.transcribe(samplePcm, "en")
        val esResult = router.transcribe(samplePcm, "es-MX")

        assertEquals("whisper:en", enResult)
        assertEquals("whisper:es", esResult)
        assertEquals(listOf("en", "es"), whisper.transcribedLanguages)
        assertTrue(shenava.transcribedLanguages.isEmpty())
        assertEquals(SttEngineKind.WHISPER, router.routerStatus.value.activeEngine)
        assertFalse(router.routerStatus.value.shouldPromptShenavaDownload)
    }

    @Test
    fun `switching languages releases previous engine under low-RAM mode`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val shenava = FakeSttEngine(
            kind = SttEngineKind.SHENAVA,
            displayName = "Shenava Persian (Koochik v1.0)",
            available = true
        )
        val whisper = FakeSttEngine(
            kind = SttEngineKind.WHISPER,
            displayName = "Whisper Base (int8)",
            available = true
        )

        val router = SmartSttRouter(
            shenavaEngine = shenava,
            whisperEngine = whisper,
            isConstrainedMemory = { true },
            ioDispatcher = testDispatcher
        )

        // Turn 1: Persian -> loads Shenava
        router.transcribe(samplePcm, "fa")
        assertTrue(shenava.isLoaded)
        assertFalse(whisper.isLoaded)
        assertEquals(0, shenava.releaseCount)

        // Turn 2: English -> releases Shenava before loading Whisper
        router.transcribe(samplePcm, "en")
        assertFalse(shenava.isLoaded)
        assertTrue(whisper.isLoaded)
        assertEquals(1, shenava.releaseCount)

        // Turn 3: Persian again -> releases Whisper before reloading Shenava
        router.transcribe(samplePcm, "fa-IR")
        assertTrue(shenava.isLoaded)
        assertFalse(whisper.isLoaded)
        assertEquals(1, whisper.releaseCount)

        // Explicit router release closes active engine once
        router.release()
        router.release()
        assertFalse(shenava.isLoaded)
        assertFalse(whisper.isLoaded)
        assertEquals(2, shenava.releaseCount)
        assertEquals(1, whisper.releaseCount)
    }

    @Test
    fun `releaseActiveEngine unloads STT before LLM and lazy-reloads on next turn`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val shenava = FakeSttEngine(
            kind = SttEngineKind.SHENAVA,
            displayName = "Shenava Persian (Rizeh 32M)",
            available = true
        )
        val whisper = FakeSttEngine(
            kind = SttEngineKind.WHISPER,
            displayName = "Whisper Small (int8)",
            available = true
        )

        val router = SmartSttRouter(
            shenavaEngine = shenava,
            whisperEngine = whisper,
            isConstrainedMemory = { false },
            ioDispatcher = testDispatcher
        )

        router.transcribe(samplePcm, "en")
        assertTrue(whisper.isLoaded)

        router.releaseActiveEngine()
        assertFalse(whisper.isLoaded)
        assertEquals(1, whisper.releaseCount)
        assertEquals(null, router.routerStatus.value.loadedModelName)

        // Subsequent turn lazy-reloads Whisper automatically
        val reloadedResult = router.transcribe(samplePcm, "en")
        assertEquals("whisper:en", reloadedResult)
        assertTrue(whisper.isLoaded)
    }

    private class FakeSttEngine(
        override val kind: SttEngineKind,
        override val displayName: String,
        private val available: Boolean,
        private val transcriptPrefix: String = kind.name.lowercase()
    ) : SttEngine {

        override var isLoaded: Boolean = false
            private set

        val transcribedLanguages = mutableListOf<String>()
        var releaseCount: Int = 0
            private set

        override fun isModelAvailable(): Boolean = available

        override suspend fun ensureLoaded(languageCode: String): Result<Unit> {
            if (!available) {
                return Result.failure(IllegalStateException("$displayName not installed"))
            }
            isLoaded = true
            return Result.success(Unit)
        }

        override suspend fun transcribe(pcm16kSamples: FloatArray, languageCode: String): String {
            ensureLoaded(languageCode).getOrThrow()
            transcribedLanguages.add(languageCode)
            return "$transcriptPrefix:$languageCode"
        }

        override fun release() {
            if (isLoaded) {
                isLoaded = false
                releaseCount++
            }
        }
    }
}
