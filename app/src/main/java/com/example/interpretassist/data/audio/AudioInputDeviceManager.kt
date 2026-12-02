package com.example.interpretassist.data.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

data class AudioInputDeviceOption(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val isExternal: Boolean
) {
    val displayLabel: String
        get() = if (name.isBlank()) typeLabel else "$name ($typeLabel)"
}

class AudioInputDeviceManager(context: Context) {

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    fun getAvailableInputDevices(): List<AudioInputDeviceOption> {
        val manager = audioManager ?: return emptyList()
        val devices = runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        }.getOrDefault(emptyArray())

        return devices
            .filter { isSelectableInputType(it.type) }
            .map { info ->
                val typeLabel = mapTypeLabel(info.type)
                val rawName = info.productName?.toString()?.trim().orEmpty()
                val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    info.address.trim()
                } else {
                    ""
                }
                val displayName = when {
                    rawName.isNotEmpty() && address.isNotEmpty() && info.type == AudioDeviceInfo.TYPE_BUILTIN_MIC ->
                        "$rawName (${address.replaceFirstChar { it.uppercase() }})"
                    rawName.isNotEmpty() -> rawName
                    else -> typeLabel
                }
                AudioInputDeviceOption(
                    id = info.id,
                    name = displayName,
                    typeLabel = typeLabel,
                    isExternal = isExternalInputType(info.type)
                )
            }
            .sortedWith(compareByDescending<AudioInputDeviceOption> { it.isExternal }.thenBy { it.name })
    }

    fun findAudioDeviceInfo(deviceId: Int?): AudioDeviceInfo? {
        if (deviceId == null) return null
        val manager = audioManager ?: return null
        val devices = runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        }.getOrDefault(emptyArray())
        return devices.firstOrNull { it.id == deviceId }
    }

    private fun isSelectableInputType(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_BUILTIN_MIC ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            type == AudioDeviceInfo.TYPE_USB_ACCESSORY ||
            type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
            type == AudioDeviceInfo.TYPE_LINE_DIGITAL
        ) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && type == AudioDeviceInfo.TYPE_USB_HEADSET) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && type == AudioDeviceInfo.TYPE_HEARING_AID) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET) {
            return true
        }
        return false
    }

    private fun isExternalInputType(type: Int): Boolean {
        return type != AudioDeviceInfo.TYPE_BUILTIN_MIC
    }

    private fun mapTypeLabel(type: Int): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && type == AudioDeviceInfo.TYPE_USB_HEADSET) {
            return "USB-C Headset"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET) {
            return "Bluetooth LE"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && type == AudioDeviceInfo.TYPE_HEARING_AID) {
            return "Hearing Aid"
        }
        return when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in Mic"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired Headset"
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB-C Mic"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth Mic"
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Line In"
            else -> "External Mic"
        }
    }
}
