package com.example.interpretassist.data.remote

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface ApiKeyValidationResult {
    data class Valid(val message: String, val modelCount: Int? = null) : ApiKeyValidationResult
    data class Invalid(val message: String, val httpCode: Int? = null) : ApiKeyValidationResult
    data class NetworkError(val message: String) : ApiKeyValidationResult
}

/**
 * Validates a user's Gemini API key against `GET /v1beta/models` using the `x-goog-api-key`
 * header so the secret never appears in URL strings or logs.
 */
class GeminiApiKeyValidator(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    suspend fun validateKey(rawApiKey: String): ApiKeyValidationResult = withContext(ioDispatcher) {
        val trimmedKey = rawApiKey.trim()
        if (trimmedKey.isEmpty()) {
            return@withContext ApiKeyValidationResult.Invalid("Enter or save a Gemini API key first.")
        }

        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/v1beta/models")
            .header("x-goog-api-key", trimmedKey)
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val code = response.code
                val bodyString = response.body.string()

                when {
                    response.isSuccessful -> {
                        val modelCount = parseModelCount(bodyString)
                        val countNote = if (modelCount != null && modelCount > 0) {
                            " ($modelCount models available)"
                        } else {
                            ""
                        }
                        ApiKeyValidationResult.Valid(
                            message = "Connected! Gemini API key verified$countNote.",
                            modelCount = modelCount
                        )
                    }

                    code == 400 || code == 401 || code == 403 -> {
                        ApiKeyValidationResult.Invalid(
                            message = "API key rejected (HTTP $code). Verify your Gemini API key.",
                            httpCode = code
                        )
                    }

                    code == 429 -> {
                        ApiKeyValidationResult.Invalid(
                            message = "Key recognized, but quota/rate limit reached (HTTP 429).",
                            httpCode = code
                        )
                    }

                    else -> {
                        ApiKeyValidationResult.Invalid(
                            message = "Gemini API returned HTTP $code.",
                            httpCode = code
                        )
                    }
                }
            }
        } catch (ioe: IOException) {
            ApiKeyValidationResult.NetworkError(
                message = "Connection failed (${ioe.javaClass.simpleName}). Check your internet connection."
            )
        }
    }

    internal fun parseModelCount(bodyString: String): Int? {
        val jsonCount = runCatching {
            JSONObject(bodyString).optJSONArray("models")?.length()
        }.getOrNull()
        if (jsonCount != null) return jsonCount
        val regexCount = MODELS_REGEX.findAll(bodyString).count()
        return regexCount.takeIf { it > 0 }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com"
        private val MODELS_REGEX = Regex(""""name"\s*:\s*"models/""")

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
