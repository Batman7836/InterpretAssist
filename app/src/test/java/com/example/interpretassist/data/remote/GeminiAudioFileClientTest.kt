package com.example.interpretassist.data.remote

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.core.model.InterpretationOutputMode
import com.example.interpretassist.data.security.ApiKeyStore
import com.example.interpretassist.data.security.Base64Codec
import com.example.interpretassist.domain.model.GlossaryEntry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
import java.io.ByteArrayInputStream
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
class GeminiAudioFileClientTest {

    private object JvmBase64Codec : Base64Codec {
        override fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
        override fun decode(encoded: String): ByteArray = Base64.getDecoder().decode(encoded)
    }

    private class FakeApiKeyStore(private val key: String?) : ApiKeyStore {
        override val hasKeyFlow: Flow<Boolean> = MutableStateFlow(!key.isNullOrBlank())
        override val maskedKeyHintFlow: Flow<String?> = MutableStateFlow(null)
        override suspend fun saveApiKey(rawKey: String): Result<Unit> = Result.success(Unit)
        override suspend fun getApiKey(): String? = key
        override suspend fun clearApiKey() = Unit
    }

    @Test
    fun `resolveAudioMimeType uses ContentResolver type and falls back to filename extension`() {
        assertEquals("audio/wav", GeminiAudioFileClient.resolveAudioMimeType("audio/x-wav", "clip.bin"))
        assertEquals("audio/m4a", GeminiAudioFileClient.resolveAudioMimeType("audio/x-m4a", "note"))
        assertEquals("audio/mp3", GeminiAudioFileClient.resolveAudioMimeType(null, "meeting.MP3"))
        assertEquals("audio/ogg", GeminiAudioFileClient.resolveAudioMimeType("application/octet-stream", "voice.ogg"))
        assertEquals("audio/flac", GeminiAudioFileClient.resolveAudioMimeType("audio/*", "studio.flac"))
        assertEquals("audio/opus", GeminiAudioFileClient.resolveAudioMimeType(null, "call.opus"))
        assertEquals("audio/aiff", GeminiAudioFileClient.resolveAudioMimeType(null, "master.aiff"))
        assertEquals("audio/aac", GeminiAudioFileClient.resolveAudioMimeType(null, "memo.aac"))
    }

    @Test
    fun `files at or below threshold use inlineData generateContent with active glossary and assistant mode`() = runTest {
        var capturedUrl: String? = null
        var capturedKey: String? = null
        var capturedBody: String? = null

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedUrl = req.url.toString()
                capturedKey = req.header("x-goog-api-key")
                val buf = Buffer()
                req.body?.writeTo(buf)
                capturedBody = buf.readUtf8()

                val responseJson = """
                    {"candidates":[{"content":{"parts":[{"text":"## Transcript\nDr. Mina confirmed 250 mg dosage.\n\n## Assistant Notes\n- **دکتر مینا**: دوز **250 میلی‌گرم** تایید شد"}]}}]}
                """.trimIndent()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(responseJson.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val audioBytes = byteArrayOf(1, 2, 3, 4, 5, 6)
        val audioClient = GeminiAudioFileClient(
            apiKeyStore = FakeApiKeyStore("AIzaSyAudioInlineKey"),
            httpClient = client,
            base64Codec = JvmBase64Codec,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            inlineThresholdBytes = 1024L
        )

        val stages = mutableListOf<AudioAnalysisStage>()
        val result = audioClient.analyzeAudioSource(
            source = AudioInputSource(
                fileName = "visit.m4a",
                mimeType = "audio/m4a",
                sizeBytes = audioBytes.size.toLong(),
                openStream = { ByteArrayInputStream(audioBytes) }
            ),
            targetLanguage = AppLanguage.PERSIAN,
            outputMode = InterpretationOutputMode.ASSISTANT_NOTES,
            activeGlossaryEntries = listOf(
                GlossaryEntry(
                    id = 1L,
                    sourceTerm = "dosage",
                    targetTerm = "دوز",
                    sourceLanguageCode = "en",
                    targetLanguageCode = "fa",
                    notes = null,
                    createdAtEpochMs = 1L,
                    collectionId = 1L,
                    isCollectionActive = true
                ),
                GlossaryEntry(
                    id = 2L,
                    sourceTerm = "ignored_term",
                    targetTerm = "نادیده",
                    sourceLanguageCode = "en",
                    targetLanguageCode = "fa",
                    notes = null,
                    createdAtEpochMs = 2L,
                    collectionId = 2L,
                    isCollectionActive = false
                )
            ),
            onStageChanged = { stages += it }
        )

        assertFalse(result.usedFilesApi)
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
            capturedUrl
        )
        assertEquals("AIzaSyAudioInlineKey", capturedKey)
        assertTrue(capturedBody!!.contains("inlineData"))
        assertTrue(capturedBody!!.contains(JvmBase64Codec.encode(audioBytes)))
        assertTrue(capturedBody!!.contains("dosage"))
        assertFalse(capturedBody!!.contains("ignored_term"))
        assertEquals("Dr. Mina confirmed 250 mg dosage.", result.transcript)
        assertEquals("- **دکتر مینا**: دوز **250 میلی‌گرم** تایید شد", result.outputText)
        assertEquals(listOf(AudioAnalysisStage.PREPARING, AudioAnalysisStage.ANALYZING), stages)
    }

    @Test
    fun `files above threshold use resumable Files API upload, poll until ACTIVE, and pass fileData`() = runTest {
        val requests = mutableListOf<String>()
        var pollCount = 0
        var generateContentBody: String? = null

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val path = "${req.method} ${req.url.encodedPath}?${req.url.encodedQuery.orEmpty()}"
                requests += path

                when {
                    req.url.encodedPath.endsWith("/upload/v1beta/files") -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("X-Goog-Upload-URL", "https://generativelanguage.googleapis.com/upload/session-99")
                            .body("{}".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    req.url.encodedPath == "/upload/session-99" -> {
                        val buf = Buffer()
                        req.body?.writeTo(buf)
                        assertEquals(32, buf.size.toInt())
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(
                                """{"file":{"name":"files/audio123","uri":"https://generativelanguage.googleapis.com/v1beta/files/audio123","state":"PROCESSING"}}"""
                                    .toResponseBody("application/json".toMediaType())
                            )
                            .build()
                    }
                    req.url.encodedPath == "/v1beta/files/audio123" -> {
                        pollCount++
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(
                                """{"name":"files/audio123","uri":"https://generativelanguage.googleapis.com/v1beta/files/audio123","state":"ACTIVE"}"""
                                    .toResponseBody("application/json".toMediaType())
                            )
                            .build()
                    }
                    req.url.encodedPath.endsWith(":generateContent") -> {
                        val buf = Buffer()
                        req.body?.writeTo(buf)
                        generateContentBody = buf.readUtf8()
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(
                                """{"candidates":[{"content":{"parts":[{"text":"## Transcript\nFull recording.\n\n## Translation\nضبط کامل."}]}}]}"""
                                    .toResponseBody("application/json".toMediaType())
                            )
                            .build()
                    }
                    else -> error("Unexpected request: ${req.url}")
                }
            })
            .build()

        val largeBytes = ByteArray(32) { 7 }
        val audioClient = GeminiAudioFileClient(
            apiKeyStore = FakeApiKeyStore("AIzaSyAudioFilesKey"),
            httpClient = client,
            base64Codec = JvmBase64Codec,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            inlineThresholdBytes = 16L,
            pollIntervalMs = 1L
        )

        val stages = mutableListOf<AudioAnalysisStage>()
        val result = audioClient.analyzeAudioSource(
            source = AudioInputSource(
                fileName = "board_meeting.mp3",
                mimeType = "audio/mp3",
                sizeBytes = largeBytes.size.toLong(),
                openStream = { ByteArrayInputStream(largeBytes) }
            ),
            targetLanguage = AppLanguage.PERSIAN,
            outputMode = InterpretationOutputMode.FULL_TRANSLATION,
            activeGlossaryEntries = emptyList(),
            onStageChanged = { stages += it }
        )

        assertTrue(result.usedFilesApi)
        assertEquals(1, pollCount)
        assertEquals("Full recording.", result.transcript)
        assertEquals("ضبط کامل.", result.outputText)
        assertTrue(generateContentBody!!.contains("fileData"))
        assertTrue(generateContentBody!!.contains("https://generativelanguage.googleapis.com/v1beta/files/audio123"))
        assertEquals(
            listOf(
                AudioAnalysisStage.PREPARING,
                AudioAnalysisStage.UPLOADING,
                AudioAnalysisStage.PROCESSING,
                AudioAnalysisStage.ANALYZING
            ),
            stages
        )
    }

    @Test
    fun `missing API key fails cleanly without leaking secrets`() = runTest {
        val audioClient = GeminiAudioFileClient(
            apiKeyStore = FakeApiKeyStore(null),
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        val error = runCatching {
            audioClient.analyzeAudioSource(
                source = AudioInputSource(
                    fileName = "test.wav",
                    mimeType = "audio/wav",
                    sizeBytes = 4L,
                    openStream = { ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)) }
                ),
                targetLanguage = AppLanguage.SPANISH,
                outputMode = InterpretationOutputMode.FULL_TRANSLATION,
                activeGlossaryEntries = emptyList()
            )
        }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertTrue(error!!.message!!.contains("Gemini API key"))
    }
}
