package com.example.interpretassist.data.security

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.GeneralSecurityException
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
class GeminiApiKeyStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createStore(
        scope: TestScope,
        cipher: TextAeadCipher = FakeXorAeadCipher()
    ): Pair<GeminiApiKeyStore, File> {
        val file = tempFolder.newFile("test_api_key_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope.backgroundScope,
            produceFile = { file }
        )
        val store = GeminiApiKeyStore(
            dataStore = dataStore,
            cipher = cipher,
            base64Codec = JvmBase64Codec,
            ioDispatcher = StandardTestDispatcher(scope.testScheduler)
        )
        return store to file
    }

    @Test
    fun `saveApiKey encrypts ciphertext in DataStore and round-trips cleanly`() = runTest {
        val (store, file) = createStore(this)
        val rawSecret = "AIzaSyTestSecretKeyValue987654321"

        assertFalse(store.hasKeyFlow.first())
        assertNull(store.maskedKeyHintFlow.first())
        assertNull(store.getApiKey())

        val saveResult = store.saveApiKey("  $rawSecret  ")
        assertTrue(saveResult.isSuccess)

        assertTrue(store.hasKeyFlow.first())
        assertEquals("AIza••••••4321", store.maskedKeyHintFlow.first())
        assertEquals(rawSecret, store.getApiKey())

        // Verify plaintext key does NOT appear in the persisted DataStore file bytes
        val persistedText = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(persistedText.contains(rawSecret))
        assertNotEquals(rawSecret, persistedText)
    }

    @Test
    fun `blank key is rejected without writing`() = runTest {
        val (store, _) = createStore(this)

        val result = store.saveApiKey("   ")
        assertTrue(result.isFailure)
        assertFalse(store.hasKeyFlow.first())
        assertNull(store.getApiKey())
    }

    @Test
    fun `clearApiKey removes encrypted key and hint`() = runTest {
        val (store, _) = createStore(this)
        store.saveApiKey("AIzaSyTestClearKey123456")
        assertTrue(store.hasKeyFlow.first())

        store.clearApiKey()

        assertFalse(store.hasKeyFlow.first())
        assertNull(store.maskedKeyHintFlow.first())
        assertNull(store.getApiKey())
    }

    @Test
    fun `corrupted ciphertext or invalidated keystore wipes entry safely instead of crashing`() = runTest {
        val cipher = FakeXorAeadCipher()
        val (store, _) = createStore(this, cipher = cipher)
        store.saveApiKey("AIzaSyWillCorruptKey1234")

        cipher.failDecrypt = true
        val decrypted = store.getApiKey()

        assertNull(decrypted)
        assertFalse(store.hasKeyFlow.first())
        assertNull(store.maskedKeyHintFlow.first())
    }

    private object JvmBase64Codec : Base64Codec {
        override fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
        override fun decode(encoded: String): ByteArray = Base64.getDecoder().decode(encoded)
    }

    private class FakeXorAeadCipher : TextAeadCipher {
        var failDecrypt = false
        private val xorMask: Byte = 0x5A

        override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray {
            return ByteArray(plaintext.size) { i -> (plaintext[i].toInt() xor xorMask.toInt()).toByte() }
        }

        override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray {
            if (failDecrypt) throw GeneralSecurityException("Keystore key invalidated")
            return ByteArray(ciphertext.size) { i -> (ciphertext[i].toInt() xor xorMask.toInt()).toByte() }
        }
    }
}
