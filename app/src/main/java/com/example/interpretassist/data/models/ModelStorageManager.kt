package com.example.interpretassist.data.models

import android.content.Context
import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.domain.model.ModelArchiveFormat
import com.example.interpretassist.domain.model.ModelCompanionFile
import com.example.interpretassist.domain.model.ModelInstallStatus
import com.example.interpretassist.domain.model.ModelPackId
import com.example.interpretassist.domain.model.ModelPackSpec
import com.example.interpretassist.domain.model.ModelPackState
import com.example.interpretassist.domain.model.ModelPackType
import com.example.interpretassist.domain.model.ModelRamTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

data class WhisperModelFiles(
    val packId: ModelPackId,
    val displayName: String,
    val encoderFile: File,
    val decoderFile: File,
    val tokensFile: File
)

data class ShenavaModelFiles(
    val packId: ModelPackId,
    val displayName: String,
    val modelFile: File,
    val tokensFile: File
)

class ModelStorageManager(private val context: Context) {

    val catalog: List<ModelPackSpec> = listOf(
        ModelPackSpec(
            id = ModelPackId.SHENAVA_RIZEH_PERSIAN,
            type = ModelPackType.STT,
            displayName = "Shenava Persian (Rizeh 32M)",
            description = "Compact 32M Persian NeMo FastConformer CTC STT model for 6–8 GB devices.",
            diskSizeLabel = "~117 MB",
            expectedBytes = 116_700_660L,
            recommendedRamLabel = "4–6+ GB RAM (Standard Tier)",
            ramTier = ModelRamTier.STANDARD,
            downloadUrl = "https://huggingface.co/Reza2kn/Shenava-Rizeh-v1.0-sherpa-onnx/resolve/main/model.onnx",
            fileName = "model.onnx",
            archiveFormat = ModelArchiveFormat.MULTI_FILE,
            companionFiles = listOf(
                ModelCompanionFile(
                    fileName = "tokens.txt",
                    downloadUrl = "https://huggingface.co/Reza2kn/Shenava-Rizeh-v1.0-sherpa-onnx/resolve/main/tokens.txt",
                    expectedBytes = 12_236L
                )
            ),
            sha256 = null,
            isDownloadSupportedNow = true
        ),
        ModelPackSpec(
            id = ModelPackId.SHENAVA_PERSIAN,
            type = ModelPackType.STT,
            displayName = "Shenava Persian (Koochik 114M)",
            description = "Higher-accuracy 114M Persian NeMo FastConformer CTC STT model via sherpa-onnx.",
            diskSizeLabel = "~459 MB",
            expectedBytes = 458_819_249L,
            recommendedRamLabel = "7.5+ GB RAM (High-Accuracy Tier)",
            ramTier = ModelRamTier.HIGH_ACCURACY,
            downloadUrl = "https://huggingface.co/Reza2kn/Shenava-Koochik-v1.0-sherpa-onnx/resolve/main/model.onnx",
            fileName = "model.onnx",
            archiveFormat = ModelArchiveFormat.MULTI_FILE,
            companionFiles = listOf(
                ModelCompanionFile(
                    fileName = "tokens.txt",
                    downloadUrl = "https://huggingface.co/Reza2kn/Shenava-Koochik-v1.0-sherpa-onnx/resolve/main/tokens.txt",
                    expectedBytes = 12_200L
                )
            ),
            sha256 = null,
            isDownloadSupportedNow = true
        ),
        ModelPackSpec(
            id = ModelPackId.SILERO_VAD,
            type = ModelPackType.VAD,
            displayName = "Silero VAD v4 (ONNX)",
            description = "Voice activity detector for segmenting 16kHz speech turns.",
            diskSizeLabel = "644 KB",
            expectedBytes = 643_854L,
            recommendedRamLabel = "< 50 MB RAM",
            ramTier = ModelRamTier.ANY,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
            fileName = "silero_vad.onnx",
            archiveFormat = ModelArchiveFormat.SINGLE_FILE,
            sha256 = "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
            isDownloadSupportedNow = true
        ),
        ModelPackSpec(
            id = ModelPackId.WHISPER_TINY_MULTILINGUAL,
            type = ModelPackType.STT,
            displayName = "Whisper Tiny Multilingual (int8)",
            description = "Ultra-light STT for English, Spanish, and Persian fallback.",
            diskSizeLabel = "~116 MB",
            expectedBytes = 116_204_861L,
            recommendedRamLabel = "4+ GB RAM (Ultra-Compact)",
            ramTier = ModelRamTier.ANY,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2",
            fileName = "sherpa-onnx-whisper-tiny.tar.bz2",
            archiveFormat = ModelArchiveFormat.TAR_BZ2,
            sha256 = "c46116994e539aa165266d96b325252728429c12535eb9d8b6a2b10f129e66b1",
            isDownloadSupportedNow = true
        ),
        ModelPackSpec(
            id = ModelPackId.WHISPER_BASE_MULTILINGUAL,
            type = ModelPackType.STT,
            displayName = "Whisper Base Multilingual (int8)",
            description = "Fast multilingual STT for English, Spanish, and Persian fallback.",
            diskSizeLabel = "~208 MB",
            expectedBytes = 207_557_382L,
            recommendedRamLabel = "6+ GB RAM (Standard Tier)",
            ramTier = ModelRamTier.STANDARD,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-base.tar.bz2",
            fileName = "sherpa-onnx-whisper-base.tar.bz2",
            archiveFormat = ModelArchiveFormat.TAR_BZ2,
            sha256 = "911b2083efd7c0dca2ac3b358b75222660dc09fb716d64fbfc417ba6c99ff3de",
            isDownloadSupportedNow = true
        ),
        ModelPackSpec(
            id = ModelPackId.WHISPER_SMALL_MULTILINGUAL,
            type = ModelPackType.STT,
            displayName = "Whisper Small Multilingual (int8)",
            description = "Balanced far-field & multi-accent STT (encoder + decoder int8) for mid-range devices.",
            diskSizeLabel = "~375 MB",
            expectedBytes = 112_442_483L,
            recommendedRamLabel = "6–8 GB RAM (Standard Tier)",
            ramTier = ModelRamTier.STANDARD,
            downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small/resolve/main/small-encoder.int8.onnx",
            fileName = "small-encoder.int8.onnx",
            archiveFormat = ModelArchiveFormat.MULTI_FILE,
            companionFiles = listOf(
                ModelCompanionFile(
                    fileName = "small-decoder.int8.onnx",
                    downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small/resolve/main/small-decoder.int8.onnx",
                    expectedBytes = 262_226_114L
                ),
                ModelCompanionFile(
                    fileName = "small-tokens.txt",
                    downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small/resolve/main/small-tokens.txt",
                    expectedBytes = 816_730L
                )
            ),
            sha256 = null,
            isDownloadSupportedNow = true
        ),
        ModelPackSpec(
            id = ModelPackId.WHISPER_LARGE_V3_TURBO,
            type = ModelPackType.STT,
            displayName = "Whisper Large-v3-Turbo (int8)",
            description = "Maximum accuracy multilingual & meeting-room STT (int8) for flagship 8–12+ GB devices.",
            diskSizeLabel = "~1.04 GB",
            expectedBytes = 674_716_297L,
            recommendedRamLabel = "7.5+ GB RAM (High-Accuracy Tier)",
            ramTier = ModelRamTier.HIGH_ACCURACY,
            downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-turbo/resolve/main/turbo-encoder.int8.onnx",
            fileName = "turbo-encoder.int8.onnx",
            archiveFormat = ModelArchiveFormat.MULTI_FILE,
            companionFiles = listOf(
                ModelCompanionFile(
                    fileName = "turbo-decoder.int8.onnx",
                    downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-turbo/resolve/main/turbo-decoder.int8.onnx",
                    expectedBytes = 361_080_764L
                ),
                ModelCompanionFile(
                    fileName = "turbo-tokens.txt",
                    downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-turbo/resolve/main/turbo-tokens.txt",
                    expectedBytes = 816_730L
                )
            ),
            sha256 = null,
            isDownloadSupportedNow = true
        ),
        ModelPackSpec(
            id = ModelPackId.QWEN_3_0_6B_LITERT_LM,
            type = ModelPackType.LLM,
            displayName = "Qwen 3 0.6B (.litertlm)",
            description = "Compact on-device LLM for Standard Tier devices (CPU & GPU).",
            diskSizeLabel = "~600 MB",
            expectedBytes = 600_000_000L,
            recommendedRamLabel = "6+ GB RAM (Standard Tier)",
            ramTier = ModelRamTier.STANDARD,
            downloadUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
            fileName = "Qwen3-0.6B.litertlm",
            archiveFormat = ModelArchiveFormat.SINGLE_FILE,
            sha256 = null,
            isDownloadSupportedNow = true
        ),
        ModelPackSpec(
            id = ModelPackId.GEMMA_4_LITERT_LM,
            type = ModelPackType.LLM,
            displayName = "Gemma 4 E2B (.litertlm)",
            description = "High-quality on-device translation & glossary adherence (CPU & GPU).",
            diskSizeLabel = "~2.6 GB",
            expectedBytes = 2_600_000_000L,
            recommendedRamLabel = "7.5+ GB RAM (High-Accuracy Tier)",
            ramTier = ModelRamTier.HIGH_ACCURACY,
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
            fileName = "gemma-4-E2B-it.litertlm",
            archiveFormat = ModelArchiveFormat.SINGLE_FILE,
            sha256 = null,
            isDownloadSupportedNow = true
        )
    )

    private val _diskStates = MutableStateFlow<Map<ModelPackId, ModelPackState>>(emptyMap())
    val diskStates: StateFlow<Map<ModelPackId, ModelPackState>> = _diskStates.asStateFlow()

    init {
        refreshDiskStatesSync()
    }

    fun modelsRootDir(): File {
        val base = File(context.filesDir, "models")
        if (!base.exists()) {
            base.mkdirs()
        }
        return base
    }

    fun packDirectory(id: ModelPackId): File {
        val dir = File(modelsRootDir(), id.storageFolderName)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun legacyExternalPackDirectory(id: ModelPackId): File? {
        val extRoot = context.getExternalFilesDir("models") ?: return null
        return File(extRoot, id.storageFolderName)
    }

    private fun candidateDirectories(id: ModelPackId): List<File> =
        listOfNotNull(packDirectory(id), legacyExternalPackDirectory(id)).distinct()

    fun partialDownloadFile(id: ModelPackId): File =
        File(packDirectory(id), "download.part")

    fun resolveSileroVadFile(): File? {
        val spec = specFor(ModelPackId.SILERO_VAD)
        return candidateDirectories(ModelPackId.SILERO_VAD)
            .map { File(it, spec.fileName) }
            .firstOrNull { it.isFile && it.length() > 1024L }
    }

    fun resolveShenavaFiles(): ShenavaModelFiles? {
        // Prefer Koochik 114M when installed, otherwise compact Rizeh 32M.
        return resolveShenavaFiles(ModelPackId.SHENAVA_PERSIAN)
            ?: resolveShenavaFiles(ModelPackId.SHENAVA_RIZEH_PERSIAN)
    }

    fun resolveShenavaFiles(id: ModelPackId): ShenavaModelFiles? {
        if (id != ModelPackId.SHENAVA_PERSIAN && id != ModelPackId.SHENAVA_RIZEH_PERSIAN) {
            return null
        }
        val displayName = specFor(id).displayName
        for (dir in candidateDirectories(id)) {
            val modelFile = File(dir, "model.onnx")
            val tokensFile = File(dir, "tokens.txt")
            if (modelFile.isFile && modelFile.length() > 0L &&
                tokensFile.isFile && tokensFile.length() > 0L
            ) {
                return ShenavaModelFiles(
                    packId = id,
                    displayName = displayName,
                    modelFile = modelFile,
                    tokensFile = tokensFile
                )
            }
        }
        return null
    }

    fun resolveActiveWhisperFiles(): WhisperModelFiles? {
        // Prefer highest accuracy installed Whisper pack: Large-v3-Turbo > Small > Base > Tiny.
        return resolveWhisperFiles(ModelPackId.WHISPER_LARGE_V3_TURBO)
            ?: resolveWhisperFiles(ModelPackId.WHISPER_SMALL_MULTILINGUAL)
            ?: resolveWhisperFiles(ModelPackId.WHISPER_BASE_MULTILINGUAL)
            ?: resolveWhisperFiles(ModelPackId.WHISPER_TINY_MULTILINGUAL)
    }

    fun resolveWhisperFiles(id: ModelPackId): WhisperModelFiles? {
        if (id != ModelPackId.WHISPER_TINY_MULTILINGUAL &&
            id != ModelPackId.WHISPER_BASE_MULTILINGUAL &&
            id != ModelPackId.WHISPER_SMALL_MULTILINGUAL &&
            id != ModelPackId.WHISPER_LARGE_V3_TURBO
        ) {
            return null
        }

        val displayName = specFor(id).displayName
        for (dir in candidateDirectories(id)) {
            if (!dir.exists()) continue

            val allFiles = dir.walkTopDown()
                .filter { it.isFile && !it.name.endsWith(".part") }
                .toList()

            val encoder = allFiles.firstOrNull { it.name.endsWith("-encoder.int8.onnx") }
                ?: allFiles.firstOrNull { it.name.endsWith("-encoder.onnx") }
                ?: allFiles.firstOrNull { it.name == "encoder.int8.onnx" || it.name == "encoder.onnx" }

            val decoder = allFiles.firstOrNull { it.name.endsWith("-decoder.int8.onnx") }
                ?: allFiles.firstOrNull { it.name.endsWith("-decoder.onnx") }
                ?: allFiles.firstOrNull { it.name == "decoder.int8.onnx" || it.name == "decoder.onnx" }

            val tokens = allFiles.firstOrNull { it.name.endsWith("tokens.txt") }

            if (encoder != null && decoder != null && tokens != null &&
                encoder.length() > 0L && decoder.length() > 0L && tokens.length() > 0L
            ) {
                return WhisperModelFiles(
                    packId = id,
                    displayName = displayName,
                    encoderFile = encoder,
                    decoderFile = decoder,
                    tokensFile = tokens
                )
            }
        }
        return null
    }

    fun resolveLitertModelFile(id: ModelPackId): File? {
        if (id != ModelPackId.GEMMA_4_LITERT_LM && id != ModelPackId.QWEN_3_0_6B_LITERT_LM) {
            return null
        }
        val spec = specFor(id)
        for (dir in candidateDirectories(id)) {
            val inPackDir = File(dir, spec.fileName)
            if (inPackDir.isFile && inPackDir.length() >= MIN_LITERT_MODEL_BYTES) {
                return inPackDir
            }
        }
        // Also support sideloading via `adb push` into app filesDir per LiteRT-LM workflow.
        val inInternalFiles = File(context.filesDir, spec.fileName)
        if (inInternalFiles.isFile && inInternalFiles.length() >= MIN_LITERT_MODEL_BYTES) {
            return inInternalFiles
        }
        return null
    }

    fun resolveActiveLitertModelFile(): File? {
        // Prefer Gemma 4 E2B if installed, otherwise compact Qwen 3 0.6B, or sideloaded model.litertlm.
        resolveLitertModelFile(ModelPackId.GEMMA_4_LITERT_LM)?.let { return it }
        resolveLitertModelFile(ModelPackId.QWEN_3_0_6B_LITERT_LM)?.let { return it }
        val genericSideload = File(context.filesDir, "model.litertlm")
        return genericSideload.takeIf { it.isFile && it.length() >= MIN_LITERT_MODEL_BYTES }
    }

    fun isShenavaModelReady(): Boolean = resolveShenavaFiles() != null

    fun isWhisperModelReady(): Boolean = resolveActiveWhisperFiles() != null

    fun areSttModelsReady(): Boolean =
        isShenavaModelReady() || isWhisperModelReady()

    fun areSttModelsReadyFor(language: AppLanguage): Boolean = when (language) {
        AppLanguage.PERSIAN -> isShenavaModelReady() || isWhisperModelReady()
        else -> isWhisperModelReady()
    }

    fun isLlmModelReady(): Boolean =
        resolveActiveLitertModelFile() != null

    fun specFor(id: ModelPackId): ModelPackSpec =
        catalog.first { it.id == id }

    fun refreshDiskStatesSync() {
        _diskStates.value = catalog.associate { spec ->
            spec.id to inspectPackOnDisk(spec)
        }
    }

    suspend fun verifyPack(id: ModelPackId): Boolean = withContext(Dispatchers.IO) {
        val spec = specFor(id)
        val valid = when (id) {
            ModelPackId.SILERO_VAD -> {
                val file = resolveSileroVadFile() ?: return@withContext false
                val expectedSha = spec.sha256
                if (expectedSha != null) sha256(file).equals(expectedSha, ignoreCase = true) else true
            }

            ModelPackId.SHENAVA_RIZEH_PERSIAN,
            ModelPackId.SHENAVA_PERSIAN -> resolveShenavaFiles(id) != null

            ModelPackId.WHISPER_TINY_MULTILINGUAL,
            ModelPackId.WHISPER_BASE_MULTILINGUAL,
            ModelPackId.WHISPER_SMALL_MULTILINGUAL,
            ModelPackId.WHISPER_LARGE_V3_TURBO -> resolveWhisperFiles(id) != null

            ModelPackId.QWEN_3_0_6B_LITERT_LM,
            ModelPackId.GEMMA_4_LITERT_LM -> resolveLitertModelFile(id) != null
        }
        refreshDiskStatesSync()
        valid
    }

    suspend fun deletePack(id: ModelPackId) = withContext(Dispatchers.IO) {
        candidateDirectories(id).forEach { dir ->
            if (dir.exists()) {
                dir.deleteRecursively()
            }
        }
        refreshDiskStatesSync()
    }

    private fun inspectPackOnDisk(spec: ModelPackSpec): ModelPackState {
        val resolvedLlmFile = resolveLitertModelFile(spec.id)
        val installed = when (spec.id) {
            ModelPackId.SILERO_VAD -> resolveSileroVadFile() != null
            ModelPackId.SHENAVA_RIZEH_PERSIAN,
            ModelPackId.SHENAVA_PERSIAN -> resolveShenavaFiles(spec.id) != null
            ModelPackId.WHISPER_TINY_MULTILINGUAL,
            ModelPackId.WHISPER_BASE_MULTILINGUAL,
            ModelPackId.WHISPER_SMALL_MULTILINGUAL,
            ModelPackId.WHISPER_LARGE_V3_TURBO -> resolveWhisperFiles(spec.id) != null
            ModelPackId.QWEN_3_0_6B_LITERT_LM,
            ModelPackId.GEMMA_4_LITERT_LM -> resolvedLlmFile != null
        }
        val sizeBytes = when {
            resolvedLlmFile != null -> resolvedLlmFile.length()
            else -> candidateDirectories(spec.id).sumOf { dir ->
                if (!dir.exists()) {
                    0L
                } else {
                    dir.walkTopDown()
                        .filter { it.isFile && !it.name.endsWith(".part") }
                        .sumOf { it.length() }
                }
            }
        }

        val combinedExpectedBytes = spec.expectedBytes + spec.companionFiles.sumOf { it.expectedBytes }
        return ModelPackState(
            spec = spec,
            status = if (installed) ModelInstallStatus.INSTALLED else ModelInstallStatus.NOT_INSTALLED,
            downloadedBytes = if (installed) sizeBytes else 0L,
            totalBytes = if (installed && sizeBytes > 0L) sizeBytes else combinedExpectedBytes,
            installedSizeBytes = if (installed) sizeBytes else 0L
        )
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MIN_LITERT_MODEL_BYTES = 100L * 1024L * 1024L
    }
}
