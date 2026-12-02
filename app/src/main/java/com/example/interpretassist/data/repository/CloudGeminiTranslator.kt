package com.example.interpretassist.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.interpretassist.data.remote.MiniJson
import com.example.interpretassist.data.security.ApiKeyStore
import com.example.interpretassist.domain.model.TranslationSource
import com.example.interpretassist.domain.prompt.TranslationPromptBuilder
import com.example.interpretassist.domain.repository.CloudTranslator
import com.example.interpretassist.domain.repository.TranslationEvent
import com.example.interpretassist.domain.repository.TranslationRequest
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Cloud fallback & one-tap "Cloud Polish" translator.
 *
 * Uses the user's BYOK Gemini API key (`gemini-3.5-flash-lite` via direct REST with
 * `x-goog-api-key`) whenever saved, or falls back to Firebase AI Logic when Firebase is configured.
 */
class CloudGeminiTranslator(
    private val context: Context,
    private val apiKeyStore: ApiKeyStore? = null,
    private val promptBuilder: TranslationPromptBuilder = TranslationPromptBuilder(),
    private val modelName: String = DEFAULT_MODEL_NAME,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val restBaseUrl: String = DEFAULT_REST_BASE_URL,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val isInternetValidatedOverride: (() -> Boolean)? = null,
    private val hasByokKeyOverride: (() -> Boolean)? = null
) : CloudTranslator {

    private val hasByokKeyCached = AtomicBoolean(false)
    private val observerScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    init {
        if (apiKeyStore != null) {
            observerScope.launch {
                apiKeyStore.hasKeyFlow.collectLatest { hasKey ->
                    hasByokKeyCached.set(hasKey)
                }
            }
        }
    }

    override fun isAvailable(): Boolean {
        if (!hasInternetConnection()) return false
        val hasByok = hasByokKeyOverride?.invoke() ?: hasByokKeyCached.get()
        if (hasByok) return true
        return runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)
    }

    override fun translateStream(request: TranslationRequest): Flow<TranslationEvent> = flow {
        val built = promptBuilder.build(request)
        val byokKey = apiKeyStore?.getApiKey()?.trim().orEmpty()
        if (byokKey.isNotEmpty()) {
            hasByokKeyCached.set(true)
            streamWithByokRest(
                apiKey = byokKey,
                systemInstruction = built.systemInstruction,
                userPrompt = built.userPrompt,
                onPartial = { accumulated ->
                    emit(
                        TranslationEvent.Partial(
                            accumulatedText = accumulated,
                            source = TranslationSource.CLOUD_GEMINI
                        )
                    )
                },
                onCompleted = { finalText ->
                    emit(
                        TranslationEvent.Completed(
                            finalText = finalText,
                            source = TranslationSource.CLOUD_GEMINI
                        )
                    )
                }
            )
            return@flow
        }

        hasByokKeyCached.set(false)
        val model = createFirebaseModel(built.systemInstruction)
        val accumulated = StringBuilder()

        model.generateContentStream(built.userPrompt).collect { chunk ->
            val piece = chunk.text.orEmpty()
            if (piece.isNotEmpty()) {
                accumulated.append(piece)
                val current = accumulated.toString().trim()
                if (current.isNotEmpty()) {
                    emit(
                        TranslationEvent.Partial(
                            accumulatedText = current,
                            source = TranslationSource.CLOUD_GEMINI
                        )
                    )
                }
            }
        }

        val finalText = accumulated.toString().trim()
        if (finalText.isEmpty()) {
            throw IllegalStateException("Gemini returned an empty translation.")
        }
        emit(
            TranslationEvent.Completed(
                finalText = finalText,
                source = TranslationSource.CLOUD_GEMINI
            )
        )
    }.flowOn(ioDispatcher)

    override suspend fun polishWithCloud(request: TranslationRequest): String =
        withContext(ioDispatcher) {
            check(hasInternetConnection()) {
                "No validated internet connection for Cloud Polish."
            }

            val built = promptBuilder.buildCloudPolishPrompt(request)
            val byokKey = apiKeyStore?.getApiKey()?.trim().orEmpty()
            if (byokKey.isNotEmpty()) {
                hasByokKeyCached.set(true)
                return@withContext executeByokGenerateContent(
                    apiKey = byokKey,
                    systemInstruction = built.systemInstruction,
                    userPrompt = built.userPrompt
                )
            }

            hasByokKeyCached.set(false)
            val isFirebaseReady = runCatching { FirebaseApp.getApps(context).isNotEmpty() }
                .getOrDefault(false)
            check(isFirebaseReady) {
                "Save a Gemini API key in Settings (or configure Firebase AI) to use Cloud Polish."
            }

            val model = createFirebaseModel(built.systemInstruction)
            val response = model.generateContent(built.userPrompt)
            val polished = response.text?.trim().orEmpty()
            if (polished.isEmpty()) {
                throw IllegalStateException("Gemini returned an empty response.")
            }
            polished
        }

    private suspend fun streamWithByokRest(
        apiKey: String,
        systemInstruction: String,
        userPrompt: String,
        onPartial: suspend (String) -> Unit,
        onCompleted: suspend (String) -> Unit
    ) {
        val url = "${restBaseUrl.trimEnd('/')}/v1beta/models/$modelName:streamGenerateContent?alt=sse"
        val bodyJson = buildGenerateContentRequestJson(systemInstruction, userPrompt)
        val httpRequest = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(httpRequest).execute().use { response ->
            val code = response.code
            if (!response.isSuccessful) {
                val errorBody = response.body.string()
                throw IllegalStateException(mapHttpError(code, errorBody))
            }

            val body = response.body
            val reader = body.charStream().buffered()
            val accumulated = StringBuilder()
            val rawFallback = StringBuilder()
            var sawSseLine = false

            while (true) {
                val line = reader.readLine() ?: break
                if (line.startsWith("data:")) {
                    sawSseLine = true
                    val payload = line.removePrefix("data:").trim()
                    if (payload.isEmpty() || payload == "[DONE]") continue
                    val piece = extractCandidateText(payload)
                    if (piece.isNotEmpty()) {
                        accumulated.append(piece)
                        val current = accumulated.toString().trim()
                        if (current.isNotEmpty()) {
                            onPartial(current)
                        }
                    }
                } else if (!sawSseLine && line.isNotBlank()) {
                    rawFallback.append(line)
                }
            }

            if (!sawSseLine && rawFallback.isNotEmpty()) {
                val fallbackText = extractCandidateText(rawFallback.toString()).trim()
                if (fallbackText.isNotEmpty()) {
                    accumulated.append(fallbackText)
                }
            }

            val finalText = accumulated.toString().trim()
            if (finalText.isEmpty()) {
                throw IllegalStateException("Gemini returned an empty translation.")
            }
            onCompleted(finalText)
        }
    }

    private fun executeByokGenerateContent(
        apiKey: String,
        systemInstruction: String,
        userPrompt: String
    ): String {
        val url = "${restBaseUrl.trimEnd('/')}/v1beta/models/$modelName:generateContent"
        val bodyJson = buildGenerateContentRequestJson(systemInstruction, userPrompt)
        val httpRequest = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(httpRequest).execute().use { response ->
            val code = response.code
            val bodyString = response.body.string()
            if (!response.isSuccessful) {
                throw IllegalStateException(mapHttpError(code, bodyString))
            }
            val text = extractCandidateText(bodyString).trim()
            if (text.isEmpty()) {
                throw IllegalStateException("Gemini returned an empty response.")
            }
            return text
        }
    }

    private fun buildGenerateContentRequestJson(
        systemInstruction: String,
        userPrompt: String
    ): String {
        return buildString {
            append('{')
            append(""""systemInstruction":{"parts":[{"text":${MiniJson.quote(systemInstruction)}}]},""")
            append(""""contents":[{"role":"user","parts":[{"text":${MiniJson.quote(userPrompt)}}]}],""")
            append(""""generationConfig":{"temperature":0.2,"topP":0.9}""")
            append('}')
        }
    }

    internal fun extractCandidateText(jsonPayload: String): String {
        val root = MiniJson.parseObject(jsonPayload) ?: return ""
        val candidates = MiniJson.asArray(root["candidates"]) ?: return ""
        val firstCandidate = MiniJson.asObject(candidates.firstOrNull()) ?: return ""
        val content = MiniJson.asObject(firstCandidate["content"]) ?: return ""
        val parts = MiniJson.asArray(content["parts"]) ?: return ""
        return buildString {
            parts.forEach { item ->
                val part = MiniJson.asObject(item) ?: return@forEach
                if (MiniJson.asBoolean(part["thought"]) == true) return@forEach
                append(MiniJson.asString(part["text"]).orEmpty())
            }
        }
    }

    private fun mapHttpError(code: Int, errorBody: String): String {
        if (code == 401 || code == 403) {
            return "Gemini API key rejected (HTTP $code). Verify your key in Settings."
        }
        if (code == 429) {
            return "Gemini API quota/rate limit reached (HTTP 429)."
        }
        val parsedError = MiniJson.parseObject(errorBody)
            ?.let { MiniJson.asObject(it["error"]) }
            ?.let { MiniJson.asString(it["message"]) }
            ?.take(160)
        return if (!parsedError.isNullOrBlank()) {
            "Gemini API error (HTTP $code): $parsedError"
        } else {
            "Gemini API returned HTTP $code."
        }
    }

    private fun hasInternetConnection(): Boolean {
        isInternetValidatedOverride?.let { return it() }
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun createFirebaseModel(systemInstructionText: String): GenerativeModel {
        return Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                temperature = 0.2f
                topP = 0.9f
            },
            systemInstruction = content {
                text(systemInstructionText)
            }
        )
    }

    companion object {
        const val DEFAULT_MODEL_NAME = "gemini-3.5-flash-lite"
        const val DEFAULT_REST_BASE_URL = "https://generativelanguage.googleapis.com"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()
    }
}
