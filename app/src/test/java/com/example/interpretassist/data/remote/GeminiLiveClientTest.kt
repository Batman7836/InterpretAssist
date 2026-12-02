package com.example.interpretassist.data.remote

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.data.security.Base64Codec
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
class GeminiLiveClientTest {

    private object JvmBase64Codec : Base64Codec {
        override fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
        override fun decode(encoded: String): ByteArray = Base64.getDecoder().decode(encoded)
    }

    private class FakeLiveSocketConnection : LiveSocketConnection {
        val sentMessages = mutableListOf<String>()
        var closeCount = 0

        override fun send(text: String): Boolean {
            sentMessages.add(text)
            return true
        }

        override fun close(code: Int, reason: String): Boolean {
            closeCount++
            return true
        }

        override fun cancel() {
            closeCount++
        }
    }

    @Test
    fun `startSession sends AUDIO-only responseModalities with input and output audio transcription`() = runTest {
        val fakeConnection = FakeLiveSocketConnection()
        var capturedUrl: String? = null
        var capturedHeaders: Map<String, String> = emptyMap()
        var capturedListener: LiveSocketListener? = null

        val client = GeminiLiveClient(
            socketConnector = LiveSocketConnector { url, headers, listener ->
                capturedUrl = url
                capturedHeaders = headers
                capturedListener = listener
                fakeConnection
            },
            base64Codec = JvmBase64Codec
        )

        val events = mutableListOf<GeminiLiveEvent>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            client.events.collect { events.add(it) }
        }

        val apiKey = "AIzaSyLiveTestKey12345"
        val instruction = "Translate English to Persian. Keep \"CBC\" -> \"آزمایش خون\"."
        client.startSession(
            apiKey = apiKey,
            config = GeminiLiveSessionConfig(
                sourceLanguage = AppLanguage.ENGLISH,
                targetLanguage = AppLanguage.PERSIAN,
                systemInstruction = instruction,
                model = "gemini-3.8-live"
            )
        )

        assertEquals(GeminiLiveClient.DEFAULT_WEBSOCKET_URL, capturedUrl)
        assertEquals(apiKey, capturedHeaders["x-goog-api-key"])
        assertEquals(listOf(GeminiLiveEvent.Connecting), events)

        capturedListener!!.onOpen(fakeConnection)
        assertEquals(1, fakeConnection.sentMessages.size)

        val setupRoot = MiniJson.parseObject(fakeConnection.sentMessages.first())!!
        val setup = MiniJson.asObject(setupRoot["setup"])!!
        assertEquals("models/gemini-3.8-live", MiniJson.asString(setup["model"]))

        val genConfig = MiniJson.asObject(setup["generationConfig"])!!
        val modalities = MiniJson.asArray(genConfig["responseModalities"])!!
        assertEquals(listOf("AUDIO"), modalities)
        assertNotNull(MiniJson.asObject(setup["inputAudioTranscription"]))
        assertNotNull(MiniJson.asObject(setup["outputAudioTranscription"]))

        val sysInstr = MiniJson.asObject(setup["systemInstruction"])!!
        val sysParts = MiniJson.asArray(sysInstr["parts"])!!
        val sysText = MiniJson.asString(MiniJson.asObject(sysParts.first())!!["text"])!!
        assertTrue(sysText.contains("CBC"))
        assertTrue(sysText.contains("آزمایش خون"))

        capturedListener!!.onTextMessage("""{"setupComplete":{}}""")
        assertTrue(events.contains(GeminiLiveEvent.Connected))

        collectJob.cancel()
        client.close()
    }

    @Test
    fun `realtimeInput audio chunks are gated until setupComplete is received`() = runTest {
        val fakeConnection = FakeLiveSocketConnection()
        var capturedListener: LiveSocketListener? = null

        val client = GeminiLiveClient(
            socketConnector = LiveSocketConnector { _, _, listener ->
                capturedListener = listener
                fakeConnection
            },
            base64Codec = JvmBase64Codec
        )

        client.startSession(
            apiKey = "AIzaSySetupGateKey",
            config = GeminiLiveSessionConfig(
                sourceLanguage = AppLanguage.ENGLISH,
                targetLanguage = AppLanguage.SPANISH,
                systemInstruction = "Consecutive interpreter"
            )
        )
        capturedListener!!.onOpen(fakeConnection)

        // Send 2048 samples BEFORE setupComplete -> must NOT transmit realtimeInput yet.
        val frame512 = FloatArray(512) { 0.25f }
        repeat(4) { client.sendPcmChunk(frame512) }
        assertEquals(1, fakeConnection.sentMessages.size) // only setup message sent

        // Now setupComplete arrives -> queued 3200-byte chunk is flushed.
        capturedListener!!.onTextMessage("""{"setupComplete":{}}""")
        assertEquals(2, fakeConnection.sentMessages.size)
        val flushedJson = MiniJson.parseObject(fakeConnection.sentMessages[1])!!
        assertNotNull(MiniJson.asObject(flushedJson["realtimeInput"]))

        client.close()
    }

    @Test
    fun `sendPcmChunk batches 16kHz float samples into 100ms 3200-byte PCM16 frames and flushes tail on finishTurn`() = runTest {
        val fakeConnection = FakeLiveSocketConnection()
        var capturedListener: LiveSocketListener? = null

        val client = GeminiLiveClient(
            socketConnector = LiveSocketConnector { _, _, listener ->
                capturedListener = listener
                fakeConnection
            },
            base64Codec = JvmBase64Codec
        )

        client.startSession(
            apiKey = "AIzaSyLiveChunkKey",
            config = GeminiLiveSessionConfig(
                sourceLanguage = AppLanguage.ENGLISH,
                targetLanguage = AppLanguage.SPANISH,
                systemInstruction = "Consecutive interpreter"
            )
        )
        capturedListener!!.onOpen(fakeConnection)
        capturedListener!!.onTextMessage("""{"setupComplete":{}}""")

        // Send 3 * 512 = 1536 samples (< 1600 samples = 3072 bytes): buffered, not sent yet.
        val frame512 = FloatArray(512) { 0.25f }
        client.sendPcmChunk(frame512)
        client.sendPcmChunk(frame512)
        client.sendPcmChunk(frame512)
        assertEquals(1, fakeConnection.sentMessages.size)

        // Send 4th 512-sample frame -> total 2048 samples -> emits one 3200-byte (1600-sample) chunk.
        client.sendPcmChunk(frame512)
        assertEquals(2, fakeConnection.sentMessages.size)

        val firstChunkJson = MiniJson.parseObject(fakeConnection.sentMessages[1])!!
        val firstAudio = MiniJson.asObject(
            MiniJson.asObject(firstChunkJson["realtimeInput"])!!["audio"]
        )!!
        assertEquals("audio/pcm;rate=16000", MiniJson.asString(firstAudio["mimeType"]))
        val decodedFirstBytes = JvmBase64Codec.decode(MiniJson.asString(firstAudio["data"])!!)
        assertEquals(3200, decodedFirstBytes.size)

        // finishTurn flushes remaining 896 bytes + sends audioStreamEnd: true.
        client.finishTurn()
        assertEquals(4, fakeConnection.sentMessages.size)

        val tailJson = MiniJson.parseObject(fakeConnection.sentMessages[2])!!
        val tailAudio = MiniJson.asObject(
            MiniJson.asObject(tailJson["realtimeInput"])!!["audio"]
        )!!
        val tailDecoded = JvmBase64Codec.decode(MiniJson.asString(tailAudio["data"])!!)
        assertEquals(896, tailDecoded.size)

        val endJson = MiniJson.parseObject(fakeConnection.sentMessages[3])!!
        assertEquals(
            true,
            MiniJson.asBoolean(MiniJson.asObject(endJson["realtimeInput"])!!["audioStreamEnd"])
        )

        client.close()
    }

    @Test
    fun `serverContent parses inputTranscription and outputTranscription while ignoring inlineData audio`() = runTest {
        val fakeConnection = FakeLiveSocketConnection()
        var capturedListener: LiveSocketListener? = null

        val client = GeminiLiveClient(
            socketConnector = LiveSocketConnector { _, _, listener ->
                capturedListener = listener
                fakeConnection
            },
            base64Codec = JvmBase64Codec
        )

        val events = mutableListOf<GeminiLiveEvent>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            client.events.collect { events.add(it) }
        }

        client.startSession(
            apiKey = "AIzaSyStreamTest",
            config = GeminiLiveSessionConfig(
                sourceLanguage = AppLanguage.ENGLISH,
                targetLanguage = AppLanguage.PERSIAN,
                systemInstruction = "Translate"
            )
        )
        capturedListener!!.onOpen(fakeConnection)
        capturedListener!!.onTextMessage("""{"setupComplete":{}}""")

        capturedListener!!.onTextMessage(
            """{"serverContent":{"inputTranscription":{"text":"Good morning, "}}}"""
        )
        // Incoming inlineData audio alongside outputTranscription must be safely ignored.
        capturedListener!!.onTextMessage(
            """{"serverContent":{"inputTranscription":{"text":"how are you?"},"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm;rate=24000","data":"AAAA"}}]},"outputTranscription":{"text":"صبح بخیر، "}}}"""
        )
        capturedListener!!.onTextMessage(
            """{"serverContent":{"outputTranscription":{"text":"حالتان چطور است؟"},"turnComplete":true}}"""
        )

        assertTrue(
            events.contains(GeminiLiveEvent.InputTranscriptUpdated("Good morning,"))
        )
        assertTrue(
            events.contains(GeminiLiveEvent.InputTranscriptUpdated("Good morning, how are you?"))
        )
        assertTrue(
            events.contains(GeminiLiveEvent.TranslationDelta("صبح بخیر،"))
        )
        assertTrue(
            events.contains(GeminiLiveEvent.TranslationDelta("صبح بخیر، حالتان چطور است؟"))
        )
        assertTrue(
            events.contains(
                GeminiLiveEvent.TurnCompleted(
                    finalSourceTranscript = "Good morning, how are you?",
                    finalTranslation = "صبح بخیر، حالتان چطور است؟"
                )
            )
        )

        collectJob.cancel()
        client.close()
    }

    @Test
    fun `401 failure and 1007 close emit error without leaking API key`() = runTest {
        val fakeConnection = FakeLiveSocketConnection()
        var capturedListener: LiveSocketListener? = null
        val secretKey = "AIzaSyDoNotLeakInErrors999"

        val client = GeminiLiveClient(
            socketConnector = LiveSocketConnector { _, _, listener ->
                capturedListener = listener
                fakeConnection
            },
            base64Codec = JvmBase64Codec
        )

        val events = mutableListOf<GeminiLiveEvent>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            client.events.collect { events.add(it) }
        }

        client.startSession(
            apiKey = secretKey,
            config = GeminiLiveSessionConfig(
                sourceLanguage = AppLanguage.ENGLISH,
                targetLanguage = AppLanguage.SPANISH,
                systemInstruction = "Translate"
            )
        )
        capturedListener!!.onFailure(RuntimeException("Unauthorized"), 401)
        capturedListener!!.onClosed(1007, "Invalid payload")

        val errors = events.filterIsInstance<GeminiLiveEvent.Error>()
        assertEquals(2, errors.size)
        assertTrue(errors[0].isAuthError)
        assertTrue(errors[0].message.contains("401"))
        assertFalse(errors[0].message.contains(secretKey))

        assertFalse(errors[1].isAuthError)
        assertTrue(errors[1].message.contains("1007"))
        assertTrue(errors[1].message.contains("Invalid payload"))
        assertFalse(errors[1].message.contains(secretKey))

        collectJob.cancel()
        client.close()
    }

    @Test
    fun `defaultWebSocketClient sets IPv4 DNS preference and disables call and read timeouts`() {
        val v6 = InetAddress.getByAddress("generativelanguage.googleapis.com", ByteArray(16).apply { this[15] = 1 })
        val v4 = InetAddress.getByAddress("generativelanguage.googleapis.com", byteArrayOf(142.toByte(), 250.toByte(), 1, 1))

        val mixedDns = GeminiLiveClient.ipv4PreferredDns(Dns { listOf(v6, v4) })
        assertEquals(listOf(v4), mixedDns.lookup("generativelanguage.googleapis.com"))

        val v6OnlyDns = GeminiLiveClient.ipv4PreferredDns(Dns { listOf(v6) })
        assertEquals(listOf(v6), v6OnlyDns.lookup("generativelanguage.googleapis.com"))

        val wsClient = GeminiLiveClient.defaultWebSocketClient()
        assertEquals(15_000, wsClient.connectTimeoutMillis)
        assertEquals(0, wsClient.readTimeoutMillis)
        assertEquals(15_000, wsClient.writeTimeoutMillis)
        assertEquals(0, wsClient.callTimeoutMillis)
        assertEquals(20_000, wsClient.pingIntervalMillis)
    }
}
