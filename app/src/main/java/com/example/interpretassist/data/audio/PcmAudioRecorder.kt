package com.example.interpretassist.data.audio

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import com.example.interpretassist.core.model.AudioCaptureMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlin.math.sqrt

data class AudioFrame(
    val samples: FloatArray,
    val rmsLevel: Float
)

data class AudioCaptureConfig(
    val mode: AudioCaptureMode = AudioCaptureMode.CLOSE_TALK,
    val maxGain: Float = AudioDspProcessor.DEFAULT_MAX_GAIN,
    val preferredDevice: AudioDeviceInfo? = null
)

/**
 * Captures 16 kHz, 16-bit mono PCM frames strictly on [Dispatchers.IO].
 * Frame size defaults to 512 samples (32 ms) to align with Silero VAD's window size.
 */
class PcmAudioRecorder(
    private val dspProcessor: AudioDspProcessor = AudioDspProcessor()
) {

    @SuppressLint("MissingPermission")
    fun recordStream(
        config: AudioCaptureConfig = AudioCaptureConfig(),
        windowSizeSamples: Int = VAD_WINDOW_SAMPLES
    ): Flow<AudioFrame> = flow {
        val minBufferBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufferBytes <= 0) {
            throw IllegalStateException("AudioRecord unavailable on this device ($minBufferBytes)")
        }

        val frameBytes = windowSizeSamples * Short.SIZE_BYTES
        val bufferSizeBytes = maxOf(minBufferBytes * 2, frameBytes * 4)
        val audioSource = when (config.mode) {
            AudioCaptureMode.CLOSE_TALK -> MediaRecorder.AudioSource.VOICE_RECOGNITION
            AudioCaptureMode.MEETING_ROOM -> MediaRecorder.AudioSource.CAMCORDER
        }

        val recorder = AudioRecord(
            audioSource,
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSizeBytes
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("Failed to initialize 16kHz AudioRecord")
        }

        if (config.preferredDevice != null) {
            runCatching { recorder.setPreferredDevice(config.preferredDevice) }
        }

        val noiseSuppressor: NoiseSuppressor? =
            if (config.mode == AudioCaptureMode.MEETING_ROOM && NoiseSuppressor.isAvailable()) {
                runCatching {
                    NoiseSuppressor.create(recorder.audioSessionId)?.apply {
                        enabled = true
                    }
                }.getOrNull()
            } else {
                null
            }

        val pcmShortBuffer = ShortArray(windowSizeSamples)
        try {
            recorder.startRecording()
            while (currentCoroutineContext().isActive) {
                val readCount = recorder.read(
                    pcmShortBuffer,
                    0,
                    windowSizeSamples,
                    AudioRecord.READ_BLOCKING
                )
                if (readCount > 0) {
                    val floatSamples = FloatArray(readCount)
                    var sumSquares = 0.0
                    for (i in 0 until readCount) {
                        val normalized = pcmShortBuffer[i] / 32768.0f
                        floatSamples[i] = normalized
                        sumSquares += normalized * normalized
                    }
                    if (config.mode == AudioCaptureMode.MEETING_ROOM) {
                        val processed = dspProcessor.process(
                            samples = floatSamples,
                            maxGain = config.maxGain
                        )
                        emit(AudioFrame(samples = processed.samples, rmsLevel = processed.rmsLevel))
                    } else {
                        val rms = sqrt(sumSquares / readCount).toFloat().coerceIn(0f, 1f)
                        emit(AudioFrame(samples = floatSamples, rmsLevel = rms))
                    }
                } else if (readCount < 0) {
                    throw IllegalStateException("AudioRecord read error: $readCount")
                }
            }
        } finally {
            runCatching { noiseSuppressor?.release() }
            runCatching {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop()
                }
            }
            runCatching { recorder.release() }
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val VAD_WINDOW_SAMPLES = 512
    }
}
