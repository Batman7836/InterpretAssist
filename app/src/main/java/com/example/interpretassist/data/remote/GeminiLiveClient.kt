package com.example.interpretassist.data.remote

import android.util.Base64
import android.util.Log
import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.data.security.Base64Codec
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

data class GeminiLiveSessionConfig(
    val sourceLanguage: AppLanguage,
    val targetLanguage: AppLanguage,
    val systemInstruction: String,
    val model: String = GeminiLiveClient.DEFAULT_LIVE_MODEL
)

sealed interface GeminiLiveEvent {
    data object Connecting : GeminiLiveEvent
    data object Connected : GeminiLiveEvent
    data class InputTranscriptUpdated(val accumulatedTranscript: String) : GeminiLiveEvent
    data class TranslationDelta(val accumulatedTranslation: String) : GeminiLiveEvent
    data class TurnCompleted(
        val finalSourceTranscript: String,
        val finalTranslation: String
    ) : GeminiLiveEvent
    data class Error(
        val message: String,
        val isAuthError: Boolean = false,
        val isDisconnected: Boolean = false
    ) : GeminiLiveEvent
}

interface LiveSocketConnection {
    fun send(text: String): Boolean
    fun close(code: Int, reason: String): Boolean
    fun cancel()
}

interface LiveSocketListener {
    fun onOpen(connection: LiveSocketConnection)
    fun onTextMessage(text: String)
    fun onFailure(error: Throwable, httpCode: Int?)
    fun onClosed(code: Int, reason: String)
}

fun interface LiveSocketConnector {
    fun connect(
        url: String,
        headers: Map<String, String>,
        listener: LiveSocketListener
    ): LiveSocketConnection
}

private class OkHttpLiveSocketConnector(
    private val okHttpClient: OkHttpClient
) : LiveSocketConnector {
    override fun connect(
        url: String,
        headers: Map<String, String>,
        listener: LiveSocketListener
    ): LiveSocketConnection {
        runCatching {
            Log.d(LOG_TAG, "Step 1: Opening WebSocket...")
        }
        val request = Request.Builder()
            .url(url)
            .apply {
                headers.forEach { (key, value) ->
                    header(key, value)
                }
            }
            .build()

        val connectionRef = AtomicReference<LiveSocketConnection?>(null)
        val webSocket = okHttpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val conn = connectionRef.get() ?: OkHttpSocketConnection(webSocket).also {
                        connectionRef.compareAndSet(null, it)
                    }
                    runCatching {
                        Log.d(LOG_TAG, "Step 2: WebSocket opened, sending setup...")
                    }
                    listener.onOpen(conn)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleIncomingJsonFrame(text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    handleIncomingJsonFrame(bytes.utf8())
                }

                private fun handleIncomingJsonFrame(payload: String) {
                    runCatching {
                        Log.d(LOG_TAG, "Step 3: RX frame: ${payload.take(150)}")
                    }
                    listener.onTextMessage(payload)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    runCatching {
                        Log.e(LOG_TAG, "WS closing: code=$code, reason=$reason")
                    }
                    webSocket.close(code, reason)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    runCatching {
                        Log.e(LOG_TAG, "WS closed: code=$code, reason=$reason")
                    }
                    listener.onClosed(code, reason)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    runCatching {
                        Log.e(
                            LOG_TAG,
                            "FAILED: ${t::class.simpleName}: ${t.message} | HTTP=${response?.code}"
                        )
                    }
                    listener.onFailure(t, response?.code)
                }
            }
        )
        return connectionRef.get() ?: OkHttpSocketConnection(webSocket).also {
            connectionRef.compareAndSet(null, it)
        }
    }

    private class OkHttpSocketConnection(private val webSocket: WebSocket) : LiveSocketConnection {
        override fun send(text: String): Boolean = webSocket.send(text)
        override fun close(code: Int, reason: String): Boolean = webSocket.close(code, reason)
        override fun cancel() = webSocket.cancel()
    }

    private companion object {
        const val LOG_TAG = "GeminiLive"
    }
}

private object AndroidLiveBase64Codec : Base64Codec {
    override fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    override fun decode(encoded: String): ByteArray = Base64.decode(encoded, Base64.NO_WRAP)
}

/**
 * Gemini Live WebSocket (`BidiGenerateContent`) streaming client for Online Live consecutive
 * interpretation using the user's BYOK Gemini API key (`x-goog-api-key` header) and
 * `models/gemini-3.8-live`.
 *
 * Uses a dedicated IPv4-preferred OkHttp WebSocket client (`callTimeout = 0`, `readTimeout = 0`,
 * `pingInterval = 20s`), batches 16 kHz mono float samples into ~100 ms (1600-sample / 3200-byte)
 * PCM16 little-endian chunks, gates all `realtimeInput` audio on `setupComplete`, handles both
 * text and binary (`ByteString`) WebSocket frames, and parses `inputTranscription` +
 * `outputTranscription` while ignoring raw `inlineData` audio parts.
 */
class GeminiLiveClient(
    private val socketConnector: LiveSocketConnector = OkHttpLiveSocketConnector(defaultWebSocketClient()),
    private val base64Codec: Base64Codec = AndroidLiveBase64Codec,
    private val endpointUrl: String = DEFAULT_WEBSOCKET_URL
) {

    private val _events = MutableSharedFlow<GeminiLiveEvent>(
        replay = 0,
        extraBufferCapacity = 64
    )
    val events: SharedFlow<GeminiLiveEvent> = _events.asSharedFlow()

    private val lock = Any()
    private val isSetupComplete = AtomicBoolean(false)
    private var activeConnection: LiveSocketConnection? = null
    private var activeConfig: GeminiLiveSessionConfig? = null
    private var sessionToken: Long = 0L
    private var isSocketOpen = false
    private var closedByClient = false
    private var turnEndedByClient = false

    private val pcmByteBuffer = ByteArrayOutputStream(CHUNK_BYTES * 2)
    private val pendingOutboundFrames = ArrayDeque<OutboundFrame>()
    private val sourceTranscriptBuffer = StringBuilder()
    private val translationBuffer = StringBuilder()

    private data class OutboundFrame(
        val payloadJson: String,
        val pcmByteCount: Int? = null,
        val isAudioStreamEnd: Boolean = false
    )

    fun startSession(
        apiKey: String,
        config: GeminiLiveSessionConfig
    ) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            _events.tryEmit(
                GeminiLiveEvent.Error(
                    message = "Gemini API key is missing. Add your key in Settings or switch to Offline mode.",
                    isAuthError = true,
                    isDisconnected = true
                )
            )
            return
        }

        val previousConnection: LiveSocketConnection?
        val myToken: Long
        synchronized(lock) {
            previousConnection = activeConnection
            sessionToken += 1L
            myToken = sessionToken
            activeConnection = null
            activeConfig = config
            isSocketOpen = false
            isSetupComplete.set(false)
            closedByClient = false
            turnEndedByClient = false
            pcmByteBuffer.reset()
            pendingOutboundFrames.clear()
            sourceTranscriptBuffer.clear()
            translationBuffer.clear()
        }

        runCatching { previousConnection?.close(NORMAL_CLOSURE_CODE, "New session") }
        _events.tryEmit(GeminiLiveEvent.Connecting)

        val headers = mapOf("x-goog-api-key" to trimmedKey)
        val listener = object : LiveSocketListener {
            override fun onOpen(connection: LiveSocketConnection) {
                val setupPayload: String?
                synchronized(lock) {
                    if (sessionToken != myToken || closedByClient) return
                    activeConnection = connection
                    isSocketOpen = true
                    setupPayload = activeConfig?.let(::buildSetupJson)
                }
                if (setupPayload != null) {
                    runCatching {
                        Log.d(LOG_TAG, "TX setup frame (${setupPayload.length} chars)")
                    }
                    connection.send(setupPayload)
                }
            }

            override fun onTextMessage(text: String) {
                synchronized(lock) {
                    if (sessionToken != myToken || closedByClient) return
                }
                handleServerPayload(text, myToken)
            }

            override fun onFailure(error: Throwable, httpCode: Int?) {
                synchronized(lock) {
                    if (sessionToken != myToken || closedByClient) return
                    isSocketOpen = false
                    isSetupComplete.set(false)
                    activeConnection = null
                }
                val isAuth = httpCode == 401 || httpCode == 403
                val message = when (httpCode) {
                    401, 403 -> "Gemini API key rejected (HTTP $httpCode). Check your key in Settings or switch to Offline mode."
                    429 -> "Gemini API rate limit reached (HTTP 429). Try again shortly or switch to Offline mode."
                    else -> "Gemini Live connection lost${httpCode?.let { " (HTTP $it)" } ?: ""}. Switch to Offline mode to continue."
                }
                _events.tryEmit(
                    GeminiLiveEvent.Error(
                        message = message,
                        isAuthError = isAuth,
                        isDisconnected = true
                    )
                )
            }

            override fun onClosed(code: Int, reason: String) {
                val shouldEmitError: Boolean
                synchronized(lock) {
                    if (sessionToken != myToken) return
                    val wasIntentional = closedByClient
                    isSocketOpen = false
                    isSetupComplete.set(false)
                    activeConnection = null
                    shouldEmitError = !wasIntentional && code != NORMAL_CLOSURE_CODE
                }
                if (shouldEmitError) {
                    val isAuth = code == 1008 || code == 4001
                    val reasonNote = reason.trim().take(120)
                        .takeIf { it.isNotEmpty() }
                        ?.let { ": $it" }
                        .orEmpty()
                    _events.tryEmit(
                        GeminiLiveEvent.Error(
                            message = if (isAuth) {
                                "Gemini Live rejected credentials (code $code). Update your API key or switch to Offline mode."
                            } else {
                                "Gemini Live disconnected (code $code$reasonNote). Switch to Offline mode to continue."
                            },
                            isAuthError = isAuth,
                            isDisconnected = true
                        )
                    )
                }
            }
        }

        val connection = socketConnector.connect(endpointUrl, headers, listener)
        synchronized(lock) {
            if (sessionToken == myToken && !closedByClient && activeConnection == null) {
                activeConnection = connection
            }
        }
    }

    /**
     * Converts normalized 16 kHz mono float samples (`-1f..1f`) to signed 16-bit little-endian PCM
     * and dispatches ~100 ms (`CHUNK_BYTES = 3200`) base64 `realtimeInput.mediaChunks` frames,
     * gated on [isSetupComplete].
     */
    fun sendPcmChunk(samples: FloatArray) {
        if (samples.isEmpty()) return
        val framesToSend = mutableListOf<OutboundFrame>()
        var conn: LiveSocketConnection? = null

        synchronized(lock) {
            if (closedByClient || turnEndedByClient || activeConfig == null) return

            for (sample in samples) {
                val clamped = sample.coerceIn(-1.0f, 1.0f)
                val pcm16 = (clamped * 32767.0f).toInt().toShort().toInt()
                pcmByteBuffer.write(pcm16 and 0xFF)
                pcmByteBuffer.write((pcm16 ushr 8) and 0xFF)
            }

            if (pcmByteBuffer.size() >= CHUNK_BYTES) {
                val allBytes = pcmByteBuffer.toByteArray()
                var offset = 0
                while (offset + CHUNK_BYTES <= allBytes.size) {
                    val slice = allBytes.copyOfRange(offset, offset + CHUNK_BYTES)
                    val frame = OutboundFrame(
                        payloadJson = buildMediaChunkJson(base64Codec.encode(slice)),
                        pcmByteCount = slice.size
                    )
                    if (isSocketOpen && isSetupComplete.get()) {
                        framesToSend.add(frame)
                    } else if (pendingOutboundFrames.size < MAX_QUEUED_CHUNKS) {
                        pendingOutboundFrames.addLast(frame)
                    }
                    offset += CHUNK_BYTES
                }
                pcmByteBuffer.reset()
                if (offset < allBytes.size) {
                    pcmByteBuffer.write(allBytes, offset, allBytes.size - offset)
                }
            }

            if (isSocketOpen && isSetupComplete.get()) {
                conn = activeConnection
            }
        }

        val activeConn = conn ?: return
        framesToSend.forEach { sendOutboundFrame(activeConn, it) }
    }

    /**
     * Flushes any trailing buffered PCM audio (< 100 ms) and signals `audioStreamEnd: true`
     * so Gemini Live finalizes the current consecutive speaking turn.
     */
    fun finishTurn() {
        val framesToSend = mutableListOf<OutboundFrame>()
        var conn: LiveSocketConnection? = null

        synchronized(lock) {
            if (closedByClient || turnEndedByClient || activeConfig == null) return
            turnEndedByClient = true

            if (pcmByteBuffer.size() > 0) {
                val remaining = pcmByteBuffer.toByteArray()
                pcmByteBuffer.reset()
                val tailFrame = OutboundFrame(
                    payloadJson = buildMediaChunkJson(base64Codec.encode(remaining)),
                    pcmByteCount = remaining.size
                )
                if (isSocketOpen && isSetupComplete.get()) {
                    framesToSend.add(tailFrame)
                } else if (pendingOutboundFrames.size < MAX_QUEUED_CHUNKS) {
                    pendingOutboundFrames.addLast(tailFrame)
                }
            }

            val endFrame = OutboundFrame(
                payloadJson = AUDIO_STREAM_END_JSON,
                isAudioStreamEnd = true
            )
            if (isSocketOpen && isSetupComplete.get()) {
                framesToSend.add(endFrame)
                conn = activeConnection
            } else {
                pendingOutboundFrames.addLast(endFrame)
            }
        }

        val activeConn = conn ?: return
        framesToSend.forEach { sendOutboundFrame(activeConn, it) }
    }

    fun close() {
        val connToClose: LiveSocketConnection?
        synchronized(lock) {
            closedByClient = true
            isSocketOpen = false
            isSetupComplete.set(false)
            connToClose = activeConnection
            activeConnection = null
            activeConfig = null
            pcmByteBuffer.reset()
            pendingOutboundFrames.clear()
        }
        runCatching { connToClose?.close(NORMAL_CLOSURE_CODE, "Client closed") }
    }

    private fun sendOutboundFrame(conn: LiveSocketConnection, frame: OutboundFrame) {
        if (frame.pcmByteCount != null) {
            runCatching {
                Log.d(LOG_TAG, "TX audio chunk (${frame.pcmByteCount} bytes)")
            }
        } else if (frame.isAudioStreamEnd) {
            runCatching {
                Log.d(LOG_TAG, "TX audioStreamEnd")
            }
        }
        conn.send(frame.payloadJson)
    }

    private fun handleServerPayload(payloadText: String, expectedToken: Long) {
        val root = MiniJson.parseObject(payloadText)
        if (root == null) {
            runCatching {
                Log.w(LOG_TAG, "Failed to parse RX JSON (${payloadText.take(150)})")
            }
            return
        }

        val errorObj = MiniJson.asObject(root["error"])
        if (errorObj != null) {
            val code = MiniJson.asInt(errorObj["code"])
            val rawMessage = MiniJson.asString(errorObj["message"]).orEmpty()
            val isAuth = code == 401 || code == 403
            val safeMessage = when {
                isAuth -> "Gemini API key rejected (HTTP $code). Update your key in Settings or switch to Offline mode."
                rawMessage.isNotBlank() -> "Gemini Live error: ${rawMessage.take(180)}"
                else -> "Gemini Live returned an error."
            }
            _events.tryEmit(
                GeminiLiveEvent.Error(
                    message = safeMessage,
                    isAuthError = isAuth,
                    isDisconnected = false
                )
            )
            return
        }

        if (root.containsKey("setupComplete")) {
            val queuedFrames = mutableListOf<OutboundFrame>()
            var conn: LiveSocketConnection? = null
            synchronized(lock) {
                if (sessionToken != expectedToken || closedByClient) return
                isSetupComplete.set(true)
                conn = activeConnection
                while (pendingOutboundFrames.isNotEmpty()) {
                    queuedFrames.add(pendingOutboundFrames.removeFirst())
                }
            }
            _events.tryEmit(GeminiLiveEvent.Connected)
            val activeConn = conn
            if (activeConn != null) {
                queuedFrames.forEach { sendOutboundFrame(activeConn, it) }
            }
            return
        }

        val serverContent = MiniJson.asObject(root["serverContent"]) ?: return

        var updatedSource: String? = null
        var updatedTranslation: String? = null
        var completedTurn: GeminiLiveEvent.TurnCompleted? = null

        synchronized(lock) {
            if (sessionToken != expectedToken || closedByClient) return

            if (MiniJson.asBoolean(serverContent["interrupted"]) == true) {
                translationBuffer.clear()
            }

            val inputTranscription = MiniJson.asObject(serverContent["inputTranscription"])
            val inputText = MiniJson.asString(inputTranscription?.get("text")).orEmpty()
            if (inputText.isNotEmpty()) {
                appendSmartText(sourceTranscriptBuffer, inputText)
                updatedSource = sourceTranscriptBuffer.toString().trim()
            }

            val outputTranscription = MiniJson.asObject(serverContent["outputTranscription"])
            val outputText = MiniJson.asString(outputTranscription?.get("text")).orEmpty()
            if (outputText.isNotEmpty()) {
                appendSmartText(translationBuffer, outputText)
                updatedTranslation = translationBuffer.toString().trim()
            } else {
                val modelTurn = MiniJson.asObject(serverContent["modelTurn"])
                val parts = MiniJson.asArray(modelTurn?.get("parts"))
                var receivedModelTurnText = false
                parts?.forEach { item ->
                    val partMap = MiniJson.asObject(item) ?: return@forEach
                    // Safely ignore inlineData raw audio chunks when audio playback is disabled.
                    if (partMap.containsKey("inlineData")) return@forEach
                    if (MiniJson.asBoolean(partMap["thought"]) == true) return@forEach
                    val partText = MiniJson.asString(partMap["text"]).orEmpty()
                    if (partText.isNotEmpty()) {
                        receivedModelTurnText = true
                        appendSmartText(translationBuffer, partText)
                    }
                }
                if (receivedModelTurnText) {
                    updatedTranslation = translationBuffer.toString().trim()
                }
            }

            if (MiniJson.asBoolean(serverContent["turnComplete"]) == true) {
                val finalSource = sourceTranscriptBuffer.toString().trim()
                val finalTrans = translationBuffer.toString().trim()
                sourceTranscriptBuffer.clear()
                translationBuffer.clear()
                completedTurn = GeminiLiveEvent.TurnCompleted(
                    finalSourceTranscript = finalSource,
                    finalTranslation = finalTrans
                )
            }
        }

        updatedSource?.takeIf { it.isNotEmpty() }?.let { transcript ->
            _events.tryEmit(GeminiLiveEvent.InputTranscriptUpdated(transcript))
        }
        updatedTranslation?.takeIf { it.isNotEmpty() }?.let { translation ->
            _events.tryEmit(GeminiLiveEvent.TranslationDelta(translation))
        }
        completedTurn?.let { completed ->
            _events.tryEmit(completed)
        }
    }

    private fun appendSmartText(buffer: StringBuilder, incoming: String) {
        if (incoming.isEmpty()) return
        val current = buffer.toString()
        if (current.isEmpty()) {
            buffer.append(incoming)
        } else if (incoming.startsWith(current)) {
            buffer.clear()
            buffer.append(incoming)
        } else {
            buffer.append(incoming)
        }
    }

    internal fun buildSetupJson(config: GeminiLiveSessionConfig): String {
        val modelPath = if (config.model.startsWith("models/")) {
            config.model
        } else {
            "models/${config.model}"
        }
        return buildString {
            append("""{"setup":{""")
            append(""""model":${MiniJson.quote(modelPath)},""")
            append(""""generationConfig":{"responseModalities":["AUDIO"]},""")
            append(""""inputAudioTranscription":{},""")
            append(""""outputAudioTranscription":{},""")
            append(""""systemInstruction":{"parts":[{"text":${MiniJson.quote(config.systemInstruction)}}]}""")
            append("}}")
        }
    }

    private fun buildMediaChunkJson(base64Data: String): String {
        return """{"realtimeInput":{"audio":{"mimeType":"audio/pcm;rate=$SAMPLE_RATE_HZ","data":${MiniJson.quote(base64Data)}}}}"""
    }

    companion object {
        private const val LOG_TAG = "GeminiLive"
        const val DEFAULT_LIVE_MODEL = "models/gemini-3.8-live"
        const val DEFAULT_WEBSOCKET_URL =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        const val SAMPLE_RATE_HZ = 16_000
        const val CHUNK_DURATION_MS = 100
        const val CHUNK_SAMPLES = (SAMPLE_RATE_HZ * CHUNK_DURATION_MS) / 1000
        const val CHUNK_BYTES = CHUNK_SAMPLES * Short.SIZE_BYTES
        private const val MAX_QUEUED_CHUNKS = 150
        private const val NORMAL_CLOSURE_CODE = 1000
        private const val AUDIO_STREAM_END_JSON = """{"realtimeInput":{"audioStreamEnd":true}}"""

        internal fun ipv4PreferredDns(delegate: Dns = Dns.SYSTEM): Dns = Dns { hostname ->
            val allAddresses = delegate.lookup(hostname)
            val ipv4Addresses = allAddresses.filterIsInstance<Inet4Address>()
            ipv4Addresses.ifEmpty { allAddresses }
        }

        fun defaultWebSocketClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(ipv4PreferredDns())
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
}
