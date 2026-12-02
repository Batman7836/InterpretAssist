package com.example.interpretassist.data.repository

import android.content.ContextWrapper
import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.data.remote.MiniJson
import com.example.interpretassist.data.security.ApiKeyStore
import com.example.interpretassist.domain.model.TranslationSource
import com.example.interpretassist.domain.repository.TranslationEvent
import com.example.interpretassist.domain.repository.TranslationRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CloudGeminiTranslatorByokTest {

    private class FakeApiKeyStore(initialKey: String?) : ApiKeyStore {
        private var currentKey: String? = initialKey
        private val hasKeyState = MutableStateFlow(!initialKey.isNullOrBlank())
        override val hasKeyFlow: Flow<Boolean> = hasKeyState
        override val maskedKeyHintFlow: Flow<String?> = MutableStateFlow(null)

        override suspend fun saveApiKey(rawKey: String): Result<Unit> {
            currentKey = rawKey
            hasKeyState.value = true
            return Result.success(Unit)
        }

        override suspend fun getApiKey(): String? = currentKey

        override suspend fun clearApiKey() {
            currentKey = null
            hasKeyState.value = false
        }
    }

    @Test
    fun `polishWithCloud calls gemini-3_5-flash-lite REST endpoint with x-goog-api-key header`() = runTest {
        var capturedUrl: String? = null
        var capturedHeader: String? = null
        var capturedBody: String? = null

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedUrl = req.url.toString()
                capturedHeader = req.header("x-goog-api-key")
                val buf = Buffer()
                req.body?.writeTo(buf)
                capturedBody = buf.readUtf8()

                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"candidates":[{"content":{"parts":[{"text":"لطفاً فرم رضایت را امضا کنید."}]}}]}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            })
            .build()

        val translator = CloudGeminiTranslator(
            context = ContextWrapper(null),
            apiKeyStore = FakeApiKeyStore("AIzaSyByokPolishKey123"),
            httpClient = client,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            isInternetValidatedOverride = { true },
            hasByokKeyOverride = { true }
        )

        assertTrue(translator.isAvailable())

        val polished = translator.polishWithCloud(
            TranslationRequest(
                sourceText = "Please sign the consent form.",
                sourceLanguage = AppLanguage.ENGLISH,
                targetLanguage = AppLanguage.PERSIAN,
                recentTurns = emptyList(),
                glossaryEntries = emptyList(),
                preferCloudPolish = true,
                existingTranslation = "لطفاً فرم رضایت را امضا نمایید."
            )
        )

        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
            capturedUrl
        )
        assertEquals("AIzaSyByokPolishKey123", capturedHeader)
        assertTrue(capturedBody!!.contains("Please sign the consent form."))
        assertEquals("لطفاً فرم رضایت را امضا کنید.", polished)
    }

    @Test
    fun `translateStream streams SSE chunks using BYOK key`() = runTest {
        val ssePayload = buildString {
            appendLine("""data: {"candidates":[{"content":{"parts":[{"text":"Buenas "}]}}]}""")
            appendLine()
            appendLine("""data: {"candidates":[{"content":{"parts":[{"text":"tardes."}]}}]}""")
            appendLine()
            appendLine("data: [DONE]")
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(ssePayload.toResponseBody("text/event-stream".toMediaType()))
                    .build()
            })
            .build()

        val translator = CloudGeminiTranslator(
            context = ContextWrapper(null),
            apiKeyStore = FakeApiKeyStore("AIzaSyByokStreamKey456"),
            httpClient = client,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            isInternetValidatedOverride = { true },
            hasByokKeyOverride = { true }
        )

        val events = translator.translateStream(
            TranslationRequest(
                sourceText = "Good afternoon.",
                sourceLanguage = AppLanguage.ENGLISH,
                targetLanguage = AppLanguage.SPANISH,
                recentTurns = emptyList(),
                glossaryEntries = emptyList()
            )
        ).toList()

        assertEquals(
            listOf(
                TranslationEvent.Partial("Buenas", TranslationSource.CLOUD_GEMINI),
                TranslationEvent.Partial("Buenas tardes.", TranslationSource.CLOUD_GEMINI),
                TranslationEvent.Completed("Buenas tardes.", TranslationSource.CLOUD_GEMINI)
            ),
            events
        )
    }

    @Test
    fun `403 error from BYOK REST endpoint throws clean message without leaking key`() = runTest {
        val secretKey = "AIzaSyNeverLeakRestKey999"
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .body("""{"error":{"code":403,"message":"API key invalid"}}""".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val translator = CloudGeminiTranslator(
            context = ContextWrapper(null),
            apiKeyStore = FakeApiKeyStore(secretKey),
            httpClient = client,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            isInternetValidatedOverride = { true },
            hasByokKeyOverride = { true }
        )

        val thrown = runCatching {
            translator.polishWithCloud(
                TranslationRequest(
                    sourceText = "Hello",
                    sourceLanguage = AppLanguage.ENGLISH,
                    targetLanguage = AppLanguage.SPANISH,
                    recentTurns = emptyList(),
                    glossaryEntries = emptyList()
                )
            )
        }.exceptionOrNull()

        assertTrue(thrown is IllegalStateException)
        val msg = thrown!!.message!!
        assertTrue(msg.contains("403"))
        assertFalse(msg.contains(secretKey))
    }

    @Test
    fun `MiniJson handles unicode escapes and nested structures cleanly`() {
        val obj = MiniJson.parseObject(
            """{"candidates":[{"content":{"parts":[{"text":"سلام \u06f1\u06f2\u06f3"}]}}]}"""
        )!!
        val candidates = MiniJson.asArray(obj["candidates"])!!
        val content = MiniJson.asObject(MiniJson.asObject(candidates.first())!!["content"])!!
        val parts = MiniJson.asArray(content["parts"])!!
        assertEquals("سلام ۱۲۳", MiniJson.asString(MiniJson.asObject(parts.first())!!["text"]))
    }
}
