package com.example.interpretassist.data.security

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val Context.apiKeyDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "gemini_api_key_store"
)

interface ApiKeyStore {
    val hasKeyFlow: Flow<Boolean>
    val maskedKeyHintFlow: Flow<String?>

    suspend fun saveApiKey(rawKey: String): Result<Unit>
    suspend fun getApiKey(): String?
    suspend fun clearApiKey()
}

interface TextAeadCipher {
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray
}

interface Base64Codec {
    fun encode(bytes: ByteArray): String
    fun decode(encoded: String): ByteArray
}

private object AndroidBase64Codec : Base64Codec {
    override fun encode(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    override fun decode(encoded: String): ByteArray =
        Base64.decode(encoded, Base64.NO_WRAP)
}

/**
 * Hardware-backed Android Keystore + Google Tink AEAD (AES256-GCM) cipher.
 * Uses [AndroidKeysetManager] with `android-keystore://interpret_assist_master_key`.
 */
class AndroidTinkAeadCipher(private val context: Context) : TextAeadCipher {

    private val lock = Any()

    @Volatile
    private var aeadPrimitive: Aead? = null

    private fun getOrInitAead(): Aead {
        aeadPrimitive?.let { return it }
        synchronized(lock) {
            aeadPrimitive?.let { return it }
            AeadConfig.register()
            val aead = try {
                buildAead()
            } catch (_: Throwable) {
                // Recover cleanly if Keystore entry or backed-up keyset is invalid.
                context.applicationContext
                    .getSharedPreferences(KEYSET_PREF_FILE, Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .apply()
                buildAead()
            }
            aeadPrimitive = aead
            return aead
        }
    }

    private fun buildAead(): Aead {
        val keysetHandle = AndroidKeysetManager.Builder()
            .withSharedPref(context.applicationContext, KEYSET_NAME, KEYSET_PREF_FILE)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
        return keysetHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray =
        getOrInitAead().encrypt(plaintext, associatedData)

    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray =
        getOrInitAead().decrypt(ciphertext, associatedData)

    companion object {
        const val KEYSET_NAME = "interpret_assist_gemini_keyset"
        const val KEYSET_PREF_FILE = "interpret_assist_tink_keyset_prefs"
        const val MASTER_KEY_URI = "android-keystore://interpret_assist_master_key"
    }
}

/**
 * Stores each user's BYOK Gemini API key encrypted via Google Tink AEAD inside Jetpack DataStore.
 * Plaintext keys are never written to disk and never logged.
 */
class GeminiApiKeyStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: TextAeadCipher,
    private val base64Codec: Base64Codec = AndroidBase64Codec,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ApiKeyStore {

    constructor(context: Context) : this(
        dataStore = context.applicationContext.apiKeyDataStore,
        cipher = AndroidTinkAeadCipher(context.applicationContext),
        base64Codec = AndroidBase64Codec,
        ioDispatcher = Dispatchers.IO
    )

    private val keyMutex = Mutex()

    private object Keys {
        val ENCRYPTED_GEMINI_KEY = stringPreferencesKey("encrypted_gemini_api_key")
        val MASKED_KEY_HINT = stringPreferencesKey("masked_gemini_key_hint")
    }

    override val hasKeyFlow: Flow<Boolean> = dataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs -> !prefs[Keys.ENCRYPTED_GEMINI_KEY].isNullOrBlank() }
        .flowOn(ioDispatcher)

    override val maskedKeyHintFlow: Flow<String?> = dataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs ->
            val hasCipher = !prefs[Keys.ENCRYPTED_GEMINI_KEY].isNullOrBlank()
            if (hasCipher) prefs[Keys.MASKED_KEY_HINT] ?: "••••" else null
        }
        .flowOn(ioDispatcher)

    override suspend fun saveApiKey(rawKey: String): Result<Unit> = withContext(ioDispatcher) {
        keyMutex.withLock {
            val trimmed = rawKey.trim()
            if (trimmed.isEmpty()) {
                return@withLock Result.failure(IllegalArgumentException("API key cannot be blank."))
            }

            runCatching {
                val ciphertext = cipher.encrypt(
                    plaintext = trimmed.toByteArray(Charsets.UTF_8),
                    associatedData = ASSOCIATED_DATA
                )
                val encoded = base64Codec.encode(ciphertext)
                val masked = maskKey(trimmed)
                dataStore.edit { prefs ->
                    prefs[Keys.ENCRYPTED_GEMINI_KEY] = encoded
                    prefs[Keys.MASKED_KEY_HINT] = masked
                }
                Unit
            }
        }
    }

    override suspend fun getApiKey(): String? = withContext(ioDispatcher) {
        keyMutex.withLock {
            val encoded = runCatching {
                dataStore.data.first()[Keys.ENCRYPTED_GEMINI_KEY]
            }.getOrNull() ?: return@withLock null

            if (encoded.isBlank()) return@withLock null

            try {
                val ciphertext = base64Codec.decode(encoded)
                val plaintext = cipher.decrypt(ciphertext, ASSOCIATED_DATA)
                String(plaintext, Charsets.UTF_8).trim().ifBlank { null }
            } catch (_: Throwable) {
                // If keystore key was invalidated, wipe unreadable ciphertext safely.
                runCatching {
                    dataStore.edit { prefs ->
                        prefs.remove(Keys.ENCRYPTED_GEMINI_KEY)
                        prefs.remove(Keys.MASKED_KEY_HINT)
                    }
                }
                null
            }
        }
    }

    override suspend fun clearApiKey() {
        withContext(ioDispatcher) {
            keyMutex.withLock {
                dataStore.edit { prefs ->
                    prefs.remove(Keys.ENCRYPTED_GEMINI_KEY)
                    prefs.remove(Keys.MASKED_KEY_HINT)
                }
            }
        }
    }

    companion object {
        private val ASSOCIATED_DATA = "interpret_assist_gemini_byok_v1".toByteArray(Charsets.UTF_8)

        fun maskKey(rawKey: String): String {
            val trimmed = rawKey.trim()
            return when {
                trimmed.length >= 10 -> "${trimmed.take(4)}••••••${trimmed.takeLast(4)}"
                trimmed.length >= 5 -> "••••${trimmed.takeLast(4)}"
                else -> "••••"
            }
        }
    }
}
