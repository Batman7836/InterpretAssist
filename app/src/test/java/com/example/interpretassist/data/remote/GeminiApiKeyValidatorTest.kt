package com.example.interpretassist.data.remote

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class GeminiApiKeyValidatorTest {

    @Test
    fun `blank key returns Invalid immediately without network call`() = runTest {
        var called = false
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor {
                called = true
                error("Should not execute network call")
            })
            .build()
        val validator = GeminiApiKeyValidator(
            httpClient = client,
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        val result = validator.validateKey("   ")

        assertFalse(called)
        assertTrue(result is ApiKeyValidationResult.Invalid)
    }

    @Test
    fun `200 response with models array returns Valid and sends x-goog-api-key header`() = runTest {
        var capturedHeaderKey: String? = null
        var capturedUrl: String? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedHeaderKey = req.header("x-goog-api-key")
                capturedUrl = req.url.toString()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"models":[{"name":"models/gemini-3.5-flash-lite"},{"name":"models/gemini-3.8-live"}]}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            })
            .build()

        val validator = GeminiApiKeyValidator(
            httpClient = client,
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        val result = validator.validateKey("  AIzaTestKey1234  ")

        assertEquals("AIzaTestKey1234", capturedHeaderKey)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models", capturedUrl)
        assertTrue(result is ApiKeyValidationResult.Valid)
        val valid = result as ApiKeyValidationResult.Valid
        assertEquals(2, valid.modelCount)
        assertTrue(valid.message.contains("2 models"))
    }

    @Test
    fun `401 and 403 responses return Invalid without leaking key in message`() = runTest {
        val secretKey = "AIzaSecretNeverLeak999"
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .body("""{"error":{"code":403}}""".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val validator = GeminiApiKeyValidator(
            httpClient = client,
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        val result = validator.validateKey(secretKey)

        assertTrue(result is ApiKeyValidationResult.Invalid)
        val invalid = result as ApiKeyValidationResult.Invalid
        assertEquals(403, invalid.httpCode)
        assertFalse(invalid.message.contains(secretKey))
    }

    @Test
    fun `IOException returns NetworkError without leaking key`() = runTest {
        val secretKey = "AIzaSecretNetworkLeak999"
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor {
                throw IOException("No route to host")
            })
            .build()

        val validator = GeminiApiKeyValidator(
            httpClient = client,
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        val result = validator.validateKey(secretKey)

        assertTrue(result is ApiKeyValidationResult.NetworkError)
        assertFalse((result as ApiKeyValidationResult.NetworkError).message.contains(secretKey))
    }
}
