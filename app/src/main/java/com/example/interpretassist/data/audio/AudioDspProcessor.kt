package com.example.interpretassist.data.audio

import kotlin.math.sqrt
import kotlin.math.tanh

data class ProcessedAudioChunk(
    val samples: FloatArray,
    val rmsLevel: Float,
    val appliedGain: Float
)

/**
 * Software DSP pass for far-field Meeting Room capture on normalized [-1f, 1f] 16 kHz PCM chunks:
 * 1. Noise Gate: leaves room hiss below [noiseGateThreshold] untouched.
 * 2. Adaptive Gain: amplifies quiet distant speakers toward [targetRms], capped at [maxGain].
 * 3. Soft Limiter: shapes peaks with `tanh(sample * gain)` to prevent harsh digital clipping.
 */
class AudioDspProcessor(
    private val targetRms: Float = DEFAULT_TARGET_RMS,
    private val noiseGateThreshold: Float = DEFAULT_NOISE_GATE_THRESHOLD
) {

    fun computeRms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sumSquares = 0.0
        for (sample in samples) {
            sumSquares += sample * sample
        }
        return sqrt(sumSquares / samples.size).toFloat()
    }

    fun process(
        samples: FloatArray,
        maxGain: Float = DEFAULT_MAX_GAIN
    ): ProcessedAudioChunk {
        if (samples.isEmpty()) {
            return ProcessedAudioChunk(samples = samples, rmsLevel = 0f, appliedGain = 1.0f)
        }

        val inputRms = computeRms(samples)
        if (inputRms < noiseGateThreshold) {
            return ProcessedAudioChunk(
                samples = samples,
                rmsLevel = inputRms.coerceIn(0f, 1f),
                appliedGain = 1.0f
            )
        }

        val clampedMaxGain = maxGain.coerceIn(MIN_MAX_GAIN, MAX_MAX_GAIN)
        val gain = (targetRms / inputRms).coerceIn(1.0f, clampedMaxGain)

        val processed = FloatArray(samples.size)
        var sumSquares = 0.0
        for (i in samples.indices) {
            val limited = tanh((samples[i] * gain).toDouble()).toFloat()
            processed[i] = limited
            sumSquares += limited * limited
        }
        val outputRms = sqrt(sumSquares / processed.size).toFloat().coerceIn(0f, 1f)

        return ProcessedAudioChunk(
            samples = processed,
            rmsLevel = outputRms,
            appliedGain = gain
        )
    }

    companion object {
        const val DEFAULT_NOISE_GATE_THRESHOLD = 0.005f
        const val DEFAULT_TARGET_RMS = 0.12f
        const val MIN_MAX_GAIN = 1.0f
        const val MAX_MAX_GAIN = 5.0f
        const val DEFAULT_MAX_GAIN = 3.0f
    }
}
