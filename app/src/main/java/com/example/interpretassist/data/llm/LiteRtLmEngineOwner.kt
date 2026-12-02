package com.example.interpretassist.data.llm

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

sealed interface LlmEngineState {
    data object Unloaded : LlmEngineState
    data class Loading(val modelName: String) : LlmEngineState
    data class Ready(val modelName: String, val backendName: String) : LlmEngineState
    data class Error(val message: String) : LlmEngineState
}

/**
 * Owns the LiteRT-LM [Engine] and active [Conversation] on a dedicated single-thread executor.
 * Guarantees:
 * - Initialization happens strictly off the main thread.
 * - [Engine] reference is stored only after initialize() succeeds.
 * - [Conversation] and [Engine] are closed at most once in order (Conversation first, then Engine).
 */
class LiteRtLmEngineOwner(private val context: Context) {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "LiteRtLmOwnerThread").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val ownerScope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutex = Mutex()

    private var engine: Engine? = null
    private var activeConversation: Conversation? = null
    private var loadedModelPath: String? = null
    @Volatile
    private var isStreaming = false

    private val _state = MutableStateFlow<LlmEngineState>(LlmEngineState.Unloaded)
    val state: StateFlow<LlmEngineState> = _state.asStateFlow()

    suspend fun ensureInitialized(
        modelFile: File,
        preferGpu: Boolean = true
    ): Result<Unit> = withContext(dispatcher) {
        mutex.withLock {
            val absolutePath = modelFile.absolutePath
            if (engine != null && loadedModelPath == absolutePath) {
                return@withLock Result.success(Unit)
            }

            releaseLocked()
            _state.value = LlmEngineState.Loading(modelFile.name)

            val backendsToTry = if (preferGpu) {
                listOf(Backend.GPU() to "GPU", Backend.CPU() to "CPU")
            } else {
                listOf(Backend.CPU() to "CPU")
            }

            var lastError: Throwable? = null
            for ((backend, backendLabel) in backendsToTry) {
                var candidateEngine: Engine? = null
                try {
                    val config = EngineConfig(
                        modelPath = absolutePath,
                        backend = backend,
                        cacheDir = context.cacheDir.absolutePath
                    )
                    candidateEngine = Engine(config)
                    candidateEngine.initialize()
                    // Store only after initialize() succeeds.
                    engine = candidateEngine
                    loadedModelPath = absolutePath
                    _state.value = LlmEngineState.Ready(
                        modelName = modelFile.name,
                        backendName = backendLabel
                    )
                    return@withLock Result.success(Unit)
                } catch (t: Throwable) {
                    lastError = t
                    // Do NOT call close() if initialize() threw; only clear local ref.
                    candidateEngine = null
                }
            }

            val message = lastError?.message ?: "Failed to initialize LiteRT-LM engine"
            _state.value = LlmEngineState.Error(message)
            Result.failure(lastError ?: IllegalStateException(message))
        }
    }

    fun generateStream(
        modelFile: File,
        systemInstruction: String,
        userPrompt: String,
        preferGpu: Boolean = true
    ): Flow<String> = flow {
        ensureInitialized(modelFile = modelFile, preferGpu = preferGpu).getOrThrow()

        mutex.withLock {
            val loadedEngine = checkNotNull(engine) { "LiteRT-LM engine not initialized" }
            closeActiveConversationLocked()

            val conversation = loadedEngine.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(systemInstruction),
                    samplerConfig = SamplerConfig(
                        topK = 20,
                        topP = 0.9,
                        temperature = 0.2
                    )
                )
            )
            activeConversation = conversation
            isStreaming = true

            val accumulated = StringBuilder()
            try {
                conversation.sendMessageAsync(userPrompt).collect { chunk ->
                    accumulated.append(chunk.toString())
                    emit(accumulated.toString())
                }
            } catch (ce: CancellationException) {
                runCatching { conversation.cancelProcess() }
                throw ce
            } finally {
                isStreaming = false
                closeActiveConversationLocked()
            }
        }
    }.flowOn(dispatcher)

    suspend fun release() = withContext(dispatcher) {
        mutex.withLock {
            releaseLocked()
            _state.value = LlmEngineState.Unloaded
        }
    }

    fun shutdown() {
        ownerScope.launch {
            mutex.withLock {
                releaseLocked()
                _state.value = LlmEngineState.Unloaded
            }
            executor.shutdown()
        }.invokeOnCompletion {
            ownerScope.cancel()
        }
    }

    private suspend fun releaseLocked() {
        while (isStreaming) {
            runCatching { activeConversation?.cancelProcess() }
            delay(50L)
        }
        closeActiveConversationLocked()
        val eng = engine
        engine = null
        loadedModelPath = null
        if (eng != null) {
            runCatching { eng.close() }
        }
    }

    private fun closeActiveConversationLocked() {
        val conv = activeConversation
        activeConversation = null
        if (conv != null) {
            runCatching { conv.close() }
        }
    }
}
