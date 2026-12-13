package com.kaushal.vmsoundbooster.audio

import android.media.AudioDeviceInfo

/** Output types the user can give their own profile. */
enum class OutputType { SPEAKER, WIRED, BLUETOOTH, USB;
    companion object { fun parse(s: String?) = entries.firstOrNull { it.name == s } }
}

object OutputDevices {
    fun typeOf(deviceType: Int): OutputType? = when (deviceType) {
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG -> OutputType.WIRED
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, 26 /* BLE_BROADCAST */ -> OutputType.BLUETOOTH
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY -> OutputType.USB
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> OutputType.SPEAKER
        else -> null
    }

    /**
     * Which output media most likely plays on, from the connected output types.
     * Android normally routes media to the newest external device; wired/USB take priority over Bluetooth.
     */
    fun pickActive(types: Collection<Int>): OutputType {
        val mapped = types.mapNotNull { typeOf(it) }.toSet()
        return when {
            OutputType.WIRED in mapped -> OutputType.WIRED
            OutputType.USB in mapped -> OutputType.USB
            OutputType.BLUETOOTH in mapped -> OutputType.BLUETOOTH
            else -> OutputType.SPEAKER
        }
    }
}
