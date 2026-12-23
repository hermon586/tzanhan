package io.github.colonelpanic8.freefall.control

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DoubleVolumePressTest {
    @Test
    fun onlyTwoDistinctQuickPressesInterruptOnce() {
        val key = DoubleVolumePress()
        assertFalse(key.press(100, repeated = false))
        assertFalse(key.press(250, repeated = true))
        assertFalse(key.press(400, repeated = false))
        assertFalse(key.press(950, repeated = false))
        assertTrue(key.press(1100, repeated = false))
        assertFalse(key.press(1200, repeated = false))
    }
}
