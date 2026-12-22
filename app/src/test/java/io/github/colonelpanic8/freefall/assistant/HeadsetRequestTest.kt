package io.github.colonelpanic8.freefall.assistant

import android.bluetooth.BluetoothProfile
import android.media.AudioDeviceInfo
import io.github.colonelpanic8.freefall.assistant.HeadsetRequest.Device
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeadsetRequestTest {
    private val speaker = Device(1, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "")
    private val music = Device(2, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "AA")
    private val headset = Device(3, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "AA")
    private val other = Device(4, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "BB")
    private val le = Device(5, AudioDeviceInfo.TYPE_BLE_HEADSET, "AA")

    @Test
    fun `originating device and profile win over active route and do not fall back when absent`() {
        val devices = listOf(speaker, music, other, le, headset)
        assertEquals(headset.id, HeadsetRequest("aa", BluetoothProfile.HEADSET).choose(devices, other.id))
        assertEquals(le.id, HeadsetRequest("AA", BluetoothProfile.LE_AUDIO).choose(devices, headset.id))
        assertNull(HeadsetRequest("AA", BluetoothProfile.HEADSET).choose(listOf(speaker, music, other, le), other.id))
    }

    @Test
    fun `masked, redacted, and unspecified headset addresses match unambiguously without guessing`() {
        val request = HeadsetRequest("12:34:56:78:9A:BC", BluetoothProfile.HEADSET)
        val masked = Device(6, headset.type, "XX:XX:XX:XX:9a:bc")
        val different = Device(7, headset.type, "XX:XX:XX:XX:8A:BC")
        val exact = Device(8, headset.type, "12:34:56:78:9a:bc")
        assertEquals(masked.id, request.choose(listOf(speaker, different, masked), different.id))
        assertNull(request.choose(listOf(different, music), different.id))
        assertEquals(exact.id, request.choose(listOf(masked, exact), masked.id))

        val redacted = Device(6, headset.type, "02:00:00:00:00:00")
        val anonymous = Device(7, headset.type, "")
        assertEquals(redacted.id, request.choose(listOf(redacted, le), null))
        assertNull(request.choose(listOf(redacted, anonymous), null))
        assertEquals(anonymous.id, request.choose(listOf(redacted, anonymous), anonymous.id))

        val noExtras = HeadsetRequest(null, 0)
        assertEquals(headset.id, noExtras.choose(listOf(speaker, music, headset), speaker.id))
        assertEquals(le.id, noExtras.choose(listOf(headset, le), le.id))
        assertNull(noExtras.choose(listOf(headset, other), speaker.id))
        assertNull(noExtras.choose(listOf(speaker, music), null))
    }
}
