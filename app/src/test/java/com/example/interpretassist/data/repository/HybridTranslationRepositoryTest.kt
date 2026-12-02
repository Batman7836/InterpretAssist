package com.example.interpretassist.data.repository

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.domain.model.TranslationSource
import com.example.interpretassist.domain.repository.CloudTranslator
import com.example.interpretassist.domain.repository.OfflineTranslator
import com.example.interpretassist.domain.repository.TranslationEvent
import com.example.interpretassist.domain.repository.TranslationRepository
import com.example.interpretassist.domain.repository.TranslationRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridTranslationRepositoryTest {

    private val baseRequest = TranslationRequest(
        sourceText = "How long have you had this fever?",
        sourceLanguage = AppLanguage.ENGLISH,
        targetLanguage = AppLanguage.PERSIAN,
        recentTurns = emptyList(),
        glossaryEntries = emptyList()
    )

    @Test
    fun `translateStream prefers offline LiteRT when model is available`() = runTest {
        val offline = FakeOfflineTranslator(
            available = true,
            events = listOf(
                TranslationEvent.Partial("چند روز", TranslationSource.OFFLINE_LITERT),
                TranslationEvent.Completed("چند روز است تب دارید؟", TranslationSource.OFFLINE_LITERT)
            )
        )
        val cloud = FakeCloudTranslator(available = true)
        val mock = FakeMockRepository()

        val repo = HybridTranslationRepository(offline, cloud, mock)
        val events = repo.translateStream(baseRequest).toList()

        assertEquals(2, events.size)
        val completed = events.last() as TranslationEvent.Completed
        assertEquals(TranslationSource.OFFLINE_LITERT, completed.source)
        assertEquals("چند روز است تب دارید؟", completed.finalText)
    }

    @Test
    fun `translateStream falls back to Cloud Gemini when offline model is not downloaded`() = runTest {
        val offline = FakeOfflineTranslator(available = false)
        val cloud = FakeCloudTranslator(
            available = true,
            events = listOf(
                TranslationEvent.Completed("از چه زمانی تب دارید؟", TranslationSource.CLOUD_GEMINI)
            )
        )
        val mock = FakeMockRepository()

        val repo = HybridTranslationRepository(offline, cloud, mock)
        val events = repo.translateStream(baseRequest).toList()

        val completed = events.single() as TranslationEvent.Completed
        assertEquals(TranslationSource.CLOUD_GEMINI, completed.source)
        assertEquals("از چه زمانی تب دارید؟", completed.finalText)
    }

    @Test
    fun `translateStream falls back to Cloud Gemini if offline translator throws`() = runTest {
        val offline = FakeOfflineTranslator(
            available = true,
            shouldThrow = true
        )
        val cloud = FakeCloudTranslator(
            available = true,
            events = listOf(
                TranslationEvent.Completed("از چه زمانی تب دارید؟", TranslationSource.CLOUD_GEMINI)
            )
        )
        val mock = FakeMockRepository()

        val repo = HybridTranslationRepository(offline, cloud, mock)
        val events = repo.translateStream(baseRequest).toList()

        val completed = events.single() as TranslationEvent.Completed
        assertEquals(TranslationSource.CLOUD_GEMINI, completed.source)
    }

    @Test
    fun `translateStream falls back to Mock when both offline and cloud are unavailable`() = runTest {
        val offline = FakeOfflineTranslator(available = false)
        val cloud = FakeCloudTranslator(available = false)
        val mock = FakeMockRepository()

        val repo = HybridTranslationRepository(offline, cloud, mock)
        val events = repo.translateStream(baseRequest).toList()

        val completed = events.single() as TranslationEvent.Completed
        assertEquals(TranslationSource.MOCK, completed.source)
        assertEquals("mock-translation", completed.finalText)
    }

    @Test
    fun `translateStream routes to Cloud Gemini when preferCloudPolish is true`() = runTest {
        val offline = FakeOfflineTranslator(
            available = true,
            events = listOf(
                TranslationEvent.Completed("offline", TranslationSource.OFFLINE_LITERT)
            )
        )
        val cloud = FakeCloudTranslator(
            available = true,
            events = listOf(
                TranslationEvent.Completed("cloud", TranslationSource.CLOUD_GEMINI)
            )
        )
        val mock = FakeMockRepository()

        val repo = HybridTranslationRepository(offline, cloud, mock)
        val events = repo.translateStream(baseRequest.copy(preferCloudPolish = true)).toList()

        val completed = events.single() as TranslationEvent.Completed
        assertEquals(TranslationSource.CLOUD_GEMINI, completed.source)
        assertEquals("cloud", completed.finalText)
    }

    @Test
    fun `polishWithCloud delegates to CloudTranslator and propagates errors`() = runTest {
        val repoSuccess = HybridTranslationRepository(
            offlineTranslator = FakeOfflineTranslator(available = false),
            cloudTranslator = FakeCloudTranslator(available = true, polishResult = "متن ویرایش‌شده"),
            fallbackMockTranslator = FakeMockRepository()
        )
        assertEquals("متن ویرایش‌شده", repoSuccess.polishWithCloud(baseRequest))

        val repoFailure = HybridTranslationRepository(
            offlineTranslator = FakeOfflineTranslator(available = false),
            cloudTranslator = FakeCloudTranslator(available = false, polishThrows = true),
            fallbackMockTranslator = FakeMockRepository()
        )
        val error = runCatching { repoFailure.polishWithCloud(baseRequest) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
    }

    private class FakeOfflineTranslator(
        private val available: Boolean,
        private val events: List<TranslationEvent> = emptyList(),
        private val shouldThrow: Boolean = false
    ) : OfflineTranslator {
        override fun isModelAvailable(): Boolean = available

        override fun translateStream(request: TranslationRequest): Flow<TranslationEvent> = flow {
            if (shouldThrow) throw IllegalStateException("LiteRT init failed")
            events.forEach { emit(it) }
        }
    }

    private class FakeCloudTranslator(
        private val available: Boolean,
        private val events: List<TranslationEvent> = emptyList(),
        private val polishResult: String = "polished",
        private val polishThrows: Boolean = false
    ) : CloudTranslator {
        override fun isAvailable(): Boolean = available

        override fun translateStream(request: TranslationRequest): Flow<TranslationEvent> = flow {
            events.forEach { emit(it) }
        }

        override suspend fun polishWithCloud(request: TranslationRequest): String {
            if (polishThrows) throw IllegalStateException("Offline")
            return polishResult
        }
    }

    private class FakeMockRepository : TranslationRepository {
        override fun translateStream(request: TranslationRequest): Flow<TranslationEvent> =
            flowOf(TranslationEvent.Completed("mock-translation", TranslationSource.MOCK))

        override suspend fun polishWithCloud(request: TranslationRequest): String = "mock-polish"
    }
}
