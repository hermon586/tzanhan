package io.github.colonelpanic8.freefall.skydive

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.sin

/**
 * Holds the speech captured while a side-button session connects, then replays it through
 * WebRTC's borrowed 10 ms recorder buffer once Skydive can hear it. While replaying it keeps
 * appending live audio, keeps at most [KEEP_QUIET_SAMPLES] of each pause, and plays the rest
 * 1.25x faster with pitch-preserving overlap-add (WSOLA). Once caught up it crossfades into the
 * live frame and stops touching the buffer.
 *
 * [process] runs on the recorder thread before native delivery. Every other method may run on
 * any thread. One instance arms at most once, so audio never carries over between attempts.
 */
internal class EarlyAudio(
    private val capacity: Int = CAPACITY_SAMPLES,
    private val onCaptured: (generation: Long) -> Unit = {},
) {
    init {
        require(capacity >= 4 * FRAME) { "capacity" }
    }

    private enum class State { OFF, CAPTURING, PRIMING, DRAINING }

    private val lock = Any()

    @Volatile private var state = State.OFF
    private var generation = 0L
    private var used = false
    private var ring: ShortArray? = null
    private var write = 0L
    private var floor = 0L
    private var captured = false
    private var primingLeft = 0
    private var started = false
    private var continuation = 0L
    private var nominal = 0L
    private var quietRun = 0
    private val target = ShortArray(FRAME)
    private val window = ShortArray(FRAME + 2 * TOLERANCE)

    @Volatile var overflowed = false
        private set

    @Volatile var unsupported = false
        private set

    /** True from [arm] until the queue is discarded or has caught up with live audio. */
    val active: Boolean get() = state != State.OFF

    /** True while queued audio is held back from WebRTC. */
    val holding: Boolean get() = state == State.CAPTURING

    fun isCurrent(generation: Long): Boolean = synchronized(lock) { state != State.OFF && this.generation == generation }

    /** Starts holding live frames. Returns false when this instance already ran once. */
    fun arm(): Boolean =
        synchronized(lock) {
            if (used) return false
            used = true
            ring = ShortArray(capacity)
            write = 0L
            floor = 0L
            generation++
            state = State.CAPTURING
            true
        }

    /** Lets the queue reach WebRTC after one silent callback. Returns the queued milliseconds, or -1. */
    fun authorize(): Long =
        synchronized(lock) {
            if (state != State.CAPTURING) return -1L
            state = State.PRIMING
            primingLeft = PRIMING_CALLBACKS
            (write - floor) * 1_000L / SAMPLE_RATE
        }

    /** Discards everything queued and leaves later buffers untouched. */
    fun invalidate() {
        synchronized(lock) { clear() }
    }

    /**
     * Handles one recorder callback. [supported] tells whether the buffer is 48 kHz mono PCM16.
     * [observe] sees only fresh live audio after WebRTC may hear it, before any overwrite.
     */
    fun process(
        buffer: ByteBuffer,
        bytes: Int,
        supported: Boolean,
        observe: (ByteBuffer, Int) -> Unit,
    ) {
        if (state == State.OFF) {
            observe(buffer, bytes)
            return
        }
        var notice = -1L
        synchronized(lock) {
            val current = state
            if (current == State.OFF) {
                observe(buffer, bytes)
                return
            }
            if (!supported || buffer.capacity() < FRAME_BYTES || (bytes != 0 && bytes != FRAME_BYTES)) {
                unsupported = true
                clear()
                zero(buffer)
                return
            }
            if (current == State.DRAINING) observe(buffer, bytes)
            if (write - floor + FRAME > capacity) {
                overflowed = true
                clear()
                zero(buffer)
                return
            }
            append(buffer, real = bytes == FRAME_BYTES)
            if (bytes == FRAME_BYTES && !captured) {
                captured = true
                notice = generation
            }
            when (current) {
                State.CAPTURING -> {
                    zero(buffer)
                }

                State.PRIMING -> {
                    zero(buffer)
                    if (--primingLeft <= 0) state = State.DRAINING
                }

                else -> {
                    drain(buffer)
                }
            }
        }
        if (notice >= 0L) onCaptured(notice)
    }

    private fun clear() {
        ring?.fill(0)
        ring = null
        target.fill(0)
        window.fill(0)
        write = 0L
        floor = 0L
        started = false
        continuation = 0L
        nominal = 0L
        quietRun = 0
        primingLeft = 0
        generation++
        state = State.OFF
    }

    private fun at(index: Long): Short = checkNotNull(ring)[(index % capacity).toInt()]

    private fun append(
        buffer: ByteBuffer,
        real: Boolean,
    ) {
        val samples = checkNotNull(ring)
        var slot = (write % capacity).toInt()
        for (i in 0 until FRAME) {
            samples[slot] =
                if (real) {
                    ((buffer.get(2 * i).toInt() and 0xff) or (buffer.get(2 * i + 1).toInt() shl 8)).toShort()
                } else {
                    0
                }
            if (++slot == capacity) slot = 0
        }
        write += FRAME
    }

    private fun drain(buffer: ByteBuffer) {
        if (!started) {
            started = true
            continuation = floor
            // The first grain searches only queued audio: [floor, floor + 2 * TOLERANCE].
            nominal = floor + TOLERANCE
        }
        nominal = skipPause(nominal)
        val live = write - FRAME
        if (nominal >= write || live - continuation <= TOLERANCE) {
            crossfade(buffer, continuation, live)
            clear()
            return
        }
        // Close to live audio the search window would pass the newest sample, so the last grain
        // is taken from the newest frames and lands at most TOLERANCE before live audio.
        val latest = live - 2 * TOLERANCE
        val last = nominal - TOLERANCE > latest
        val start = if (last) latest else nominal - TOLERANCE
        for (i in 0 until FRAME) target[i] = at(continuation + i)
        for (i in window.indices) window[i] = at(start + i)
        val grain = start + bestOffset(lowest = if (last) TOLERANCE else 0)
        crossfade(buffer, continuation, grain)
        continuation = grain + FRAME
        nominal = start + TOLERANCE + STRETCH_HOP
        floor = minOf(continuation, nominal - TOLERANCE)
    }

    /**
     * Keeps the first part of a pause and jumps over the rest. Returns [write] when nothing but
     * quiet audio is left before live audio, so [drain] hands over right away.
     */
    private fun skipPause(from: Long): Long {
        if (!quiet(from)) {
            quietRun = 0
            return from
        }
        quietRun += STRETCH_HOP
        if (quietRun < KEEP_QUIET_SAMPLES) return from
        var next = from
        while (quiet(next)) next += FRAME
        val reachedLive = next + FRAME > write && (next >= write || quiet(write - FRAME))
        return if (reachedLive) write else next
    }

    private fun quiet(start: Long): Boolean {
        if (start < floor || start + FRAME > write) return false
        var energy = 0L
        var i = 0
        while (i < FRAME) {
            val sample = at(start + i).toInt()
            energy += sample * sample
            i += 2
        }
        return energy < QUIET_ENERGY
    }

    /** Finds where the next grain best continues the previous one, searching coarsely then finely. */
    private fun bestOffset(lowest: Int): Int {
        var best = TOLERANCE
        var bestScore = Long.MIN_VALUE
        var offset = lowest
        while (offset <= 2 * TOLERANCE) {
            val score = similarity(offset)
            if (score > bestScore) {
                bestScore = score
                best = offset
            }
            offset += 2
        }
        val coarse = best
        for (fine in coarse - 1..coarse + 1 step 2) {
            if (fine < lowest || fine > 2 * TOLERANCE) continue
            val score = similarity(fine)
            if (score > bestScore) {
                bestScore = score
                best = fine
            }
        }
        return best
    }

    private fun similarity(offset: Int): Long {
        var sum = 0L
        var i = 0
        while (i < FRAME) {
            sum += target[i] * window[offset + i]
            i += CORRELATION_STEP
        }
        return sum
    }

    private fun crossfade(
        buffer: ByteBuffer,
        fadeOut: Long,
        fadeIn: Long,
    ) {
        for (i in 0 until FRAME) {
            val weight = FADE[i]
            val mixed = (1f - weight) * at(fadeOut + i) + weight * at(fadeIn + i)
            val sample = mixed.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            buffer.put(2 * i, sample.toByte())
            buffer.put(2 * i + 1, (sample shr 8).toByte())
        }
    }

    private fun zero(buffer: ByteBuffer) {
        val end = minOf(FRAME_BYTES, buffer.capacity())
        for (i in 0 until end) buffer.put(i, 0)
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        const val FRAME = SAMPLE_RATE / 100
        const val FRAME_BYTES = FRAME * 2

        /** The 20 s startup deadline plus half a second of processing headroom, about 2 MB. */
        const val CAPACITY_SAMPLES = SAMPLE_RATE * 41 / 2

        /** Input consumed per 10 ms output frame: 1.25x. */
        const val STRETCH_HOP = FRAME * 5 / 4
        const val TOLERANCE = FRAME / 2
        const val KEEP_QUIET_SAMPLES = SAMPLE_RATE / 4
        const val PRIMING_CALLBACKS = 1
        private const val CORRELATION_STEP = 4
        private const val QUIET_RMS = 200L

        /** Sum of squares over every second sample of a frame. */
        private const val QUIET_ENERGY = QUIET_RMS * QUIET_RMS * FRAME / 2
        private val FADE =
            FloatArray(FRAME) { i ->
                val s = sin(PI / 2 * (i + 0.5) / FRAME)
                (s * s).toFloat()
            }
    }
}
