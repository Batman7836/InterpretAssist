package com.example.interpretassist.data.memory

import com.example.interpretassist.domain.model.ModelPackId
import com.example.interpretassist.domain.model.ModelPackSpec
import com.example.interpretassist.domain.model.ModelRamTier
import java.util.Locale

enum class RamTier(
    val label: String,
    val badgeText: String,
    val recommendedSummary: String
) {
    STANDARD_TIER(
        label = "Standard Tier (< 7.5 GB RAM)",
        badgeText = "Standard Tier",
        recommendedSummary = "Recommended: Shenava Rizeh (32M), Whisper Base / Small (int8), and Qwen 3 0.6B with sequential low-RAM guard."
    ),
    HIGH_ACCURACY_TIER(
        label = "High-Accuracy Tier (≥ 7.5 GB RAM)",
        badgeText = "High-Accuracy Tier",
        recommendedSummary = "Recommended: Shenava Koochik (114M), Whisper Large-v3-Turbo (int8), and Gemma 4 E2B."
    )
}

data class DeviceCapabilities(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val ramTier: RamTier,
    val isSequentialGuardTriggered: Boolean
) {
    val totalRamGb: Double
        get() = totalRamBytes / BYTES_PER_GIB

    val availableRamGb: Double
        get() = availableRamBytes / BYTES_PER_GIB

    val ramSummaryLabel: String
        get() = String.format(
            Locale.US,
            "%.1f GB free / %.1f GB total",
            availableRamGb,
            totalRamGb
        )

    companion object {
        private const val BYTES_PER_GIB = 1024.0 * 1024.0 * 1024.0
    }
}

class DeviceCapabilityChecker(
    private val memoryMonitor: DeviceMemoryMonitor
) {

    fun detectCapabilities(): DeviceCapabilities {
        val snapshot = memoryMonitor.snapshot()
        return evaluateCapabilities(
            totalRamBytes = snapshot.totalRamBytes,
            availableRamBytes = snapshot.availableRamBytes,
            lowMemory = snapshot.lowMemory
        )
    }

    fun shouldTriggerSequentialRelease(): Boolean {
        val snapshot = memoryMonitor.snapshot()
        return snapshot.lowMemory || snapshot.availableRamBytes < SEQUENTIAL_GUARD_AVAILABLE_RAM_BYTES
    }

    companion object {
        const val STANDARD_TIER_MAX_RAM_BYTES = 8_053_063_680L // 7.5 GiB
        const val SEQUENTIAL_GUARD_AVAILABLE_RAM_BYTES = 1_610_612_736L // 1.5 GiB

        fun evaluateCapabilities(
            totalRamBytes: Long,
            availableRamBytes: Long,
            lowMemory: Boolean = false
        ): DeviceCapabilities {
            val tier = if (totalRamBytes in 1L until STANDARD_TIER_MAX_RAM_BYTES || totalRamBytes <= 0L) {
                RamTier.STANDARD_TIER
            } else {
                RamTier.HIGH_ACCURACY_TIER
            }
            val sequentialGuard = lowMemory || availableRamBytes < SEQUENTIAL_GUARD_AVAILABLE_RAM_BYTES
            return DeviceCapabilities(
                totalRamBytes = totalRamBytes,
                availableRamBytes = availableRamBytes,
                ramTier = tier,
                isSequentialGuardTriggered = sequentialGuard
            )
        }

        fun isRecommendedForTier(spec: ModelPackSpec, tier: RamTier): Boolean {
            return when (tier) {
                RamTier.STANDARD_TIER -> when (spec.id) {
                    ModelPackId.SHENAVA_RIZEH_PERSIAN,
                    ModelPackId.WHISPER_BASE_MULTILINGUAL,
                    ModelPackId.WHISPER_SMALL_MULTILINGUAL,
                    ModelPackId.QWEN_3_0_6B_LITERT_LM,
                    ModelPackId.SILERO_VAD -> true
                    else -> false
                }

                RamTier.HIGH_ACCURACY_TIER -> when (spec.id) {
                    ModelPackId.SHENAVA_PERSIAN,
                    ModelPackId.WHISPER_LARGE_V3_TURBO,
                    ModelPackId.GEMMA_4_LITERT_LM,
                    ModelPackId.SILERO_VAD -> true
                    else -> false
                }
            }
        }

        fun hasHighRamWarning(spec: ModelPackSpec, tier: RamTier): Boolean {
            return tier == RamTier.STANDARD_TIER && spec.ramTier == ModelRamTier.HIGH_ACCURACY
        }
    }
}
