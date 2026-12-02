package com.example.interpretassist.data.memory

import android.app.ActivityManager
import android.content.Context
import java.util.Locale

data class DeviceMemorySnapshot(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val lowMemory: Boolean,
    val thresholdBytes: Long
) {
    val totalRamGb: Double
        get() = totalRamBytes / BYTES_PER_GB

    val availableRamGb: Double
        get() = availableRamBytes / BYTES_PER_GB

    /**
     * Devices with 6-8 GB physical RAM typically report ~5.5-8.0 GiB in ActivityManager.MemoryInfo.totalMem.
     */
    val isLowerRamDevice: Boolean
        get() = totalRamBytes in 1L..LOWER_RAM_DEVICE_MAX_BYTES

    val isMemoryPressure: Boolean
        get() = lowMemory || availableRamBytes <= LOW_AVAILABLE_RAM_BYTES || availableRamBytes <= thresholdBytes

    val summaryLabel: String
        get() = String.format(
            Locale.US,
            "%.1f GB free / %.1f GB total",
            availableRamGb,
            totalRamGb
        )

    companion object {
        private const val BYTES_PER_GB = 1024.0 * 1024.0 * 1024.0
        const val LOWER_RAM_DEVICE_MAX_BYTES = 8_600_000_000L
        const val LOW_AVAILABLE_RAM_BYTES = 1_536L * 1024L * 1024L
    }
}

class DeviceMemoryMonitor(context: Context) {

    private val activityManager =
        context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

    fun snapshot(): DeviceMemorySnapshot {
        val info = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(info)
        return DeviceMemorySnapshot(
            totalRamBytes = info.totalMem,
            availableRamBytes = info.availMem,
            lowMemory = info.lowMemory,
            thresholdBytes = info.threshold
        )
    }

    fun isMemoryPressureDetected(): Boolean = snapshot().isMemoryPressure

    fun shouldDefaultToSequentialMode(): Boolean {
        val current = snapshot()
        return current.isLowerRamDevice || current.isMemoryPressure
    }
}
