package com.example.interpretassist.data.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AudioDspProcessorTest {

    private val processor = AudioDspProcessor()

    @Test
    fun `noise gate leaves silent room hiss below 0_005 RMS unchanged`() {
        val quietNoise = FloatArray(512) { index ->
            if (index % 2 == 0) 0.002f else -0.002f
        }

        val result = processor.process(quietNoise, maxGain = 5.0f)

        assertSame(quietNoise, result.samples)
        assertEquals(1.0f, result.appliedGain, 0.0001f)
        assertTrue(result.rmsLevel < AudioDspProcessor.DEFAULT_NOISE_GATE_THRESHOLD)
    }

    @Test
    fun `adaptive gain boosts quiet far-field speech toward target RMS capped by maxGain`() {
        // Input RMS = 0.03f -> targetRms (0.12f) / 0.03f = 4.0x
        val distantSpeech = FloatArray(512) { index ->
            if (index % 2 == 0) 0.03f else -0.03f
        }

        val highGainResult = processor.process(distantSpeech, maxGain = 5.0f)
        assertEquals(4.0f, highGainResult.appliedGain, 0.02f)
        assertTrue(highGainResult.rmsLevel > 0.10f)

        val cappedResult = processor.process(distantSpeech, maxGain = 2.5f)
        assertEquals(2.5f, cappedResult.appliedGain, 0.0001f)
        assertTrue(cappedResult.rmsLevel < highGainResult.rmsLevel)
    }

    @Test
    fun `soft limiter prevents hard clipping on loud near-mic transients`() {
        val loudSpeech = floatArrayOf(0.05f, 0.5f, 0.95f, -0.95f)
        val result = processor.process(loudSpeech, maxGain = 4.0f)

        assertEquals(1.0f, result.appliedGain, 0.0001f)
        for (sample in result.samples) {
            assertTrue("Sample $sample exceeded (-1, 1) bounds", abs(sample) < 1.0f)
        }
        // Strictly monotonic without flat-top clipping between 0.5f and 0.95f
        assertTrue(result.samples[2] > result.samples[1])
    }

    @Test
    fun `loud peaks boosted by earlier gain still stay strictly bounded inside unit circle`() {
        val mixedChunk = FloatArray(512) { 0.02f }
        mixedChunk[10] = 0.9f
        mixedChunk[11] = -0.9f

        val result = processor.process(mixedChunk, maxGain = 5.0f)

        assertTrue(result.appliedGain > 1.0f)
        assertTrue(result.samples[10] < 1.0f && result.samples[10] > 0.9f)
        assertTrue(result.samples[11] > -1.0f && result.samples[11] < -0.9f)
    }

    @Test
    fun `empty sample chunk returns zeroed output safely`() {
        val empty = FloatArray(0)
        val result = processor.process(empty, maxGain = 3.0f)

        assertEquals(0, result.samples.size)
        assertEquals(0f, result.rmsLevel, 0.0001f)
        assertEquals(1.0f, result.appliedGain, 0.0001f)
    }
}
