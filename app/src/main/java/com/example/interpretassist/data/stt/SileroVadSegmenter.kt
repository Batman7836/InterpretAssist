package com.example.interpretassist.data.stt

import com.example.interpretassist.data.audio.PcmAudioRecorder
import com.example.interpretassist.data.models.ModelStorageManager
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface SpeechSegmenter {
    fun isAvailable(): Boolean
    suspend fun prepare(meetingRoomMode: Boolean = false): Boolean
    suspend fun acceptChunk(samples: FloatArray): Pair<List<FloatArray>, Boolean>
    suspend fun flushAll(): List<FloatArray>
    suspend fun reset()
    fun release()
}

/**
 * Wraps sherpa-onnx Silero VAD for 16 kHz mono speech segmentation.
 * Falls back gracefully when `silero_vad.onnx` is not downloaded yet.
 */
class SileroVadSegmenter(
    private val storageManager: ModelStorageManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SpeechSegmenter {

    private val vadMutex = Mutex()

    @Volatile
    private var vad: Vad? = null
    private var activeMeetingRoomMode: Boolean? = null

    override fun isAvailable(): Boolean = storageManager.resolveSileroVadFile() != null

    override suspend fun prepare(meetingRoomMode: Boolean): Boolean = withContext(ioDispatcher) {
        vadMutex.withLock {
            if (vad != null && activeMeetingRoomMode == meetingRoomMode) {
                vad?.clear()
                return@withLock true
            }
            releaseLocked()
            val vadFile = storageManager.resolveSileroVadFile() ?: return@withLock false
            val threshold = if (meetingRoomMode) MEETING_ROOM_THRESHOLD else CLOSE_TALK_THRESHOLD
            val minSilenceDuration = if (meetingRoomMode) {
                MEETING_ROOM_MIN_SILENCE_SEC
            } else {
                CLOSE_TALK_MIN_SILENCE_SEC
            }
            runCatching {
                vad = Vad(
                    assetManager = null,
                    config = VadModelConfig(
                        sileroVadModelConfig = SileroVadModelConfig(
                            model = vadFile.absolutePath,
                            threshold = threshold,
                            minSilenceDuration = minSilenceDuration,
                            minSpeechDuration = 0.25f,
                            windowSize = PcmAudioRecorder.VAD_WINDOW_SAMPLES,
                            maxSpeechDuration = 15.0f
                        ),
                        sampleRate = PcmAudioRecorder.SAMPLE_RATE_HZ,
                        numThreads = 1,
                        provider = "cpu",
                        debug = false
                    )
                )
                activeMeetingRoomMode = meetingRoomMode
                true
            }.getOrElse {
                releaseLocked()
                false
            }
        }
    }

    override suspend fun acceptChunk(samples: FloatArray): Pair<List<FloatArray>, Boolean> =
        withContext(ioDispatcher) {
            vadMutex.withLock {
                val activeVad = vad ?: return@withLock emptyList<FloatArray>() to false
                activeVad.acceptWaveform(samples)
                val speechDetected = activeVad.isSpeechDetected()
                val segments = mutableListOf<FloatArray>()
                while (!activeVad.empty()) {
                    val segment = activeVad.front()
                    activeVad.pop()
                    if (segment.samples.isNotEmpty()) {
                        segments.add(segment.samples)
                    }
                }
                segments to speechDetected
            }
        }

    override suspend fun flushAll(): List<FloatArray> = withContext(ioDispatcher) {
        vadMutex.withLock {
            val activeVad = vad ?: return@withLock emptyList()
            activeVad.flush()
            val segments = mutableListOf<FloatArray>()
            while (!activeVad.empty()) {
                val segment = activeVad.front()
                activeVad.pop()
                if (segment.samples.isNotEmpty()) {
                    segments.add(segment.samples)
                }
            }
            activeVad.clear()
            segments
        }
    }

    override suspend fun reset() {
        withContext(ioDispatcher) {
            vadMutex.withLock {
                vad?.clear()
            }
        }
    }

    override fun release() {
        runBlocking {
            vadMutex.withLock {
                releaseLocked()
            }
        }
    }

    private fun releaseLocked() {
        val active = vad
        vad = null
        activeMeetingRoomMode = null
        if (active != null) {
            runCatching { active.release() }
        }
    }

    companion object {
        const val CLOSE_TALK_THRESHOLD = 0.45f
        const val CLOSE_TALK_MIN_SILENCE_SEC = 0.35f
        const val MEETING_ROOM_THRESHOLD = 0.30f
        const val MEETING_ROOM_MIN_SILENCE_SEC = 1.30f
    }
}
