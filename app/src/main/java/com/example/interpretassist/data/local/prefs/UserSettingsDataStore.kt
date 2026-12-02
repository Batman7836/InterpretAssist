package com.example.interpretassist.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.core.model.AudioCaptureMode
import com.example.interpretassist.core.model.ExecutionMode
import com.example.interpretassist.core.model.InterpretationOutputMode
import com.example.interpretassist.data.audio.AudioDspProcessor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "interpret_assist_settings"
)

data class UserSettings(
    val sourceLanguage: AppLanguage = AppLanguage.ENGLISH,
    val targetLanguage: AppLanguage = AppLanguage.PERSIAN,
    val sequentialLowRamMode: Boolean = false,
    val holdToRecordMode: Boolean = false,
    val audioCaptureMode: AudioCaptureMode = AudioCaptureMode.CLOSE_TALK,
    val micSensitivityMaxGain: Float = AudioDspProcessor.DEFAULT_MAX_GAIN,
    val preferredMicDeviceId: Int? = null,
    val executionMode: ExecutionMode = ExecutionMode.OFFLINE,
    val interpretationMode: InterpretationOutputMode = InterpretationOutputMode.FULL_TRANSLATION
)

class UserSettingsDataStore(private val context: Context) {

    private object Keys {
        val SOURCE_LANGUAGE = stringPreferencesKey("source_language_code")
        val TARGET_LANGUAGE = stringPreferencesKey("target_language_code")
        val SEQUENTIAL_LOW_RAM_MODE = booleanPreferencesKey("sequential_low_ram_mode")
        val HOLD_TO_RECORD_MODE = booleanPreferencesKey("hold_to_record_mode")
        val AUDIO_CAPTURE_MODE = stringPreferencesKey("audio_capture_mode")
        val MIC_SENSITIVITY_MAX_GAIN = floatPreferencesKey("mic_sensitivity_max_gain")
        val PREFERRED_MIC_DEVICE_ID = intPreferencesKey("preferred_mic_device_id")
        val EXECUTION_MODE = stringPreferencesKey("execution_mode")
        val INTERPRETATION_MODE = stringPreferencesKey("interpretation_output_mode")
    }

    val settingsFlow: Flow<UserSettings> = context.settingsDataStore.data.map { prefs ->
        UserSettings(
            sourceLanguage = AppLanguage.fromCode(
                prefs[Keys.SOURCE_LANGUAGE] ?: AppLanguage.ENGLISH.code
            ),
            targetLanguage = AppLanguage.fromCode(
                prefs[Keys.TARGET_LANGUAGE] ?: AppLanguage.PERSIAN.code
            ),
            sequentialLowRamMode = prefs[Keys.SEQUENTIAL_LOW_RAM_MODE] ?: false,
            holdToRecordMode = prefs[Keys.HOLD_TO_RECORD_MODE] ?: false,
            audioCaptureMode = AudioCaptureMode.fromPrefValue(prefs[Keys.AUDIO_CAPTURE_MODE]),
            micSensitivityMaxGain = (prefs[Keys.MIC_SENSITIVITY_MAX_GAIN]
                ?: AudioDspProcessor.DEFAULT_MAX_GAIN)
                .coerceIn(AudioDspProcessor.MIN_MAX_GAIN, AudioDspProcessor.MAX_MAX_GAIN),
            preferredMicDeviceId = prefs[Keys.PREFERRED_MIC_DEVICE_ID],
            executionMode = ExecutionMode.fromPrefValue(prefs[Keys.EXECUTION_MODE]),
            interpretationMode = InterpretationOutputMode.fromPrefValue(prefs[Keys.INTERPRETATION_MODE])
        )
    }

    suspend fun setLanguagePair(source: AppLanguage, target: AppLanguage) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SOURCE_LANGUAGE] = source.code
            prefs[Keys.TARGET_LANGUAGE] = target.code
        }
    }

    suspend fun setHoldToRecordMode(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.HOLD_TO_RECORD_MODE] = enabled
        }
    }

    suspend fun setSequentialLowRamMode(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SEQUENTIAL_LOW_RAM_MODE] = enabled
        }
    }

    suspend fun setAudioCaptureMode(mode: AudioCaptureMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.AUDIO_CAPTURE_MODE] = mode.prefValue
        }
    }

    suspend fun setMicSensitivityMaxGain(maxGain: Float) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.MIC_SENSITIVITY_MAX_GAIN] = maxGain.coerceIn(
                AudioDspProcessor.MIN_MAX_GAIN,
                AudioDspProcessor.MAX_MAX_GAIN
            )
        }
    }

    suspend fun setPreferredMicDeviceId(deviceId: Int?) {
        context.settingsDataStore.edit { prefs ->
            if (deviceId == null) {
                prefs.remove(Keys.PREFERRED_MIC_DEVICE_ID)
            } else {
                prefs[Keys.PREFERRED_MIC_DEVICE_ID] = deviceId
            }
        }
    }

    suspend fun setExecutionMode(mode: ExecutionMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.EXECUTION_MODE] = mode.prefValue
        }
    }

    suspend fun setInterpretationMode(mode: InterpretationOutputMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.INTERPRETATION_MODE] = mode.prefValue
        }
    }

    suspend fun initSequentialModeDefaultIfUnset(recommendedEnabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            if (!prefs.contains(Keys.SEQUENTIAL_LOW_RAM_MODE)) {
                prefs[Keys.SEQUENTIAL_LOW_RAM_MODE] = recommendedEnabled
            }
        }
    }
}
