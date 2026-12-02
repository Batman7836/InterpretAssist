package com.example.interpretassist.domain.model

enum class ModelPackId(val storageFolderName: String) {
    SILERO_VAD("silero_vad"),
    SHENAVA_RIZEH_PERSIAN("shenava-rizeh-persian"),
    SHENAVA_PERSIAN("shenava-persian"),
    WHISPER_TINY_MULTILINGUAL("whisper_tiny"),
    WHISPER_BASE_MULTILINGUAL("whisper_base"),
    WHISPER_SMALL_MULTILINGUAL("whisper_small"),
    WHISPER_LARGE_V3_TURBO("whisper_turbo"),
    QWEN_3_0_6B_LITERT_LM("litert_qwen3_0_6b"),
    GEMMA_4_LITERT_LM("litert_gemma4");

    companion object {
        fun fromName(name: String?): ModelPackId? =
            entries.firstOrNull { it.name == name }
    }
}

enum class ModelPackType {
    VAD,
    STT,
    LLM
}

enum class ModelArchiveFormat {
    SINGLE_FILE,
    MULTI_FILE,
    TAR_BZ2
}

enum class ModelRamTier {
    ANY,
    STANDARD,
    HIGH_ACCURACY
}

enum class ModelInstallStatus {
    NOT_INSTALLED,
    QUEUED,
    DOWNLOADING,
    EXTRACTING,
    VERIFYING,
    INSTALLED,
    ERROR
}

data class ModelCompanionFile(
    val fileName: String,
    val downloadUrl: String,
    val expectedBytes: Long = 0L
)

data class ModelPackSpec(
    val id: ModelPackId,
    val type: ModelPackType,
    val displayName: String,
    val description: String,
    val diskSizeLabel: String,
    val expectedBytes: Long,
    val recommendedRamLabel: String,
    val ramTier: ModelRamTier = ModelRamTier.ANY,
    val downloadUrl: String,
    val fileName: String,
    val archiveFormat: ModelArchiveFormat,
    val companionFiles: List<ModelCompanionFile> = emptyList(),
    val sha256: String? = null,
    val isDownloadSupportedNow: Boolean = true
)

data class ModelPackState(
    val spec: ModelPackSpec,
    val status: ModelInstallStatus = ModelInstallStatus.NOT_INSTALLED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = spec.expectedBytes,
    val installedSizeBytes: Long = 0L,
    val isRecommendedForDevice: Boolean = false,
    val hasHighRamWarning: Boolean = false,
    val errorMessage: String? = null
) {
    val progressFraction: Float
        get() {
            val denom = if (totalBytes > 0L) totalBytes else spec.expectedBytes
            if (denom <= 0L) return 0f
            return (downloadedBytes.toFloat() / denom.toFloat()).coerceIn(0f, 1f)
        }

    val isInstalled: Boolean
        get() = status == ModelInstallStatus.INSTALLED

    val isBusy: Boolean
        get() = status == ModelInstallStatus.QUEUED ||
            status == ModelInstallStatus.DOWNLOADING ||
            status == ModelInstallStatus.EXTRACTING ||
            status == ModelInstallStatus.VERIFYING
}
