package io.github.colonelpanic8.freefall.skydive

import java.nio.ByteBuffer
import kotlin.math.sqrt

/** Retain only the smoothed level and whether the current recording saw nonzero samples. */
internal class MicrophoneLevel {
    @Volatile var failed = false

    @Volatile var sampleCount = 0L
        private set

    @Volatile var level = 0f
        private set

    @Volatile var hasSignal = false
        private set

    @Volatile var computeLevel = true

    fun reset() {
        level = 0f
        hasSignal = false
    }

    fun observePcm16(
        buffer: ByteBuffer,
        bytes: Int,
    ) {
        val end = minOf(bytes, buffer.limit())
        if (end < 2) return
        if (!computeLevel) {
            sampleCount++
            level = 0f
            if (!hasSignal) {
                var index = 0
                while (index + 1 < end) {
                    if (buffer.get(index).toInt() != 0 || buffer.get(index + 1).toInt() != 0) {
                        hasSignal = true
                        break
                    }
                    index += 2
                }
            }
            return
        }
        var power = 0.0
        var index = 0
        while (index + 1 < end) {
            val sample = (buffer.get(index).toInt() and 255) or (buffer.get(index + 1).toInt() shl 8)
            power += sample * sample
            index += 2
        }
        if (index > 0) {
            sampleCount++
            if (power > 0) hasSignal = true
            val rms = sqrt(power / (index / 2))
            level = maxOf(level * 0.91f, sqrt(rms / 4000.0).toFloat().coerceAtMost(1f))
        }
    }
}
