package com.example.interpretassist.data.memory

import com.example.interpretassist.domain.model.ModelArchiveFormat
import com.example.interpretassist.domain.model.ModelPackId
import com.example.interpretassist.domain.model.ModelPackSpec
import com.example.interpretassist.domain.model.ModelPackType
import com.example.interpretassist.domain.model.ModelRamTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCapabilityCheckerTest {

    private fun gib(value: Double): Long = (value * 1024.0 * 1024.0 * 1024.0).toLong()

    @Test
    fun `devices under 7_5 GB classify as Standard Tier`() {
        // Galaxy A54 6GB/8GB (~5.5-7.3 GiB reported)
        val caps6Gb = DeviceCapabilityChecker.evaluateCapabilities(
            totalRamBytes = gib(5.6),
            availableRamBytes = gib(2.1)
        )
        val caps8GbReported = DeviceCapabilityChecker.evaluateCapabilities(
            totalRamBytes = gib(7.3),
            availableRamBytes = gib(2.4)
        )

        assertEquals(RamTier.STANDARD_TIER, caps6Gb.ramTier)
        assertEquals(RamTier.STANDARD_TIER, caps8GbReported.ramTier)
        assertFalse(caps6Gb.isSequentialGuardTriggered)
    }

    @Test
    fun `devices at or above 7_5 GB classify as High-Accuracy Tier`() {
        val caps12Gb = DeviceCapabilityChecker.evaluateCapabilities(
            totalRamBytes = gib(11.2),
            availableRamBytes = gib(4.5)
        )
        val capsBoundary = DeviceCapabilityChecker.evaluateCapabilities(
            totalRamBytes = DeviceCapabilityChecker.STANDARD_TIER_MAX_RAM_BYTES,
            availableRamBytes = gib(3.0)
        )

        assertEquals(RamTier.HIGH_ACCURACY_TIER, caps12Gb.ramTier)
        assertEquals(RamTier.HIGH_ACCURACY_TIER, capsBoundary.ramTier)
    }

    @Test
    fun `available RAM below 1_5 GB triggers sequential guard`() {
        val lowAvail = DeviceCapabilityChecker.evaluateCapabilities(
            totalRamBytes = gib(11.0),
            availableRamBytes = gib(1.4)
        )
        val healthyAvail = DeviceCapabilityChecker.evaluateCapabilities(
            totalRamBytes = gib(7.3),
            availableRamBytes = gib(1.8)
        )

        assertTrue(lowAvail.isSequentialGuardTriggered)
        assertFalse(healthyAvail.isSequentialGuardTriggered)
    }

    @Test
    fun `high-accuracy packs show warning on Standard Tier and recommendations match tier`() {
        val rizeh = fakeSpec(ModelPackId.SHENAVA_RIZEH_PERSIAN, ModelRamTier.STANDARD)
        val koochik = fakeSpec(ModelPackId.SHENAVA_PERSIAN, ModelRamTier.HIGH_ACCURACY)
        val whisperSmall = fakeSpec(ModelPackId.WHISPER_SMALL_MULTILINGUAL, ModelRamTier.STANDARD)
        val whisperTurbo = fakeSpec(ModelPackId.WHISPER_LARGE_V3_TURBO, ModelRamTier.HIGH_ACCURACY)

        assertTrue(DeviceCapabilityChecker.isRecommendedForTier(rizeh, RamTier.STANDARD_TIER))
        assertTrue(DeviceCapabilityChecker.isRecommendedForTier(whisperSmall, RamTier.STANDARD_TIER))
        assertFalse(DeviceCapabilityChecker.isRecommendedForTier(whisperTurbo, RamTier.STANDARD_TIER))

        assertTrue(DeviceCapabilityChecker.hasHighRamWarning(koochik, RamTier.STANDARD_TIER))
        assertTrue(DeviceCapabilityChecker.hasHighRamWarning(whisperTurbo, RamTier.STANDARD_TIER))
        assertFalse(DeviceCapabilityChecker.hasHighRamWarning(whisperTurbo, RamTier.HIGH_ACCURACY_TIER))
        assertTrue(DeviceCapabilityChecker.isRecommendedForTier(koochik, RamTier.HIGH_ACCURACY_TIER))
        assertTrue(DeviceCapabilityChecker.isRecommendedForTier(whisperTurbo, RamTier.HIGH_ACCURACY_TIER))
    }

    private fun fakeSpec(id: ModelPackId, tier: ModelRamTier) = ModelPackSpec(
        id = id,
        type = ModelPackType.STT,
        displayName = id.name,
        description = "",
        diskSizeLabel = "",
        expectedBytes = 0L,
        recommendedRamLabel = "",
        ramTier = tier,
        downloadUrl = "",
        fileName = "",
        archiveFormat = ModelArchiveFormat.SINGLE_FILE
    )
}
