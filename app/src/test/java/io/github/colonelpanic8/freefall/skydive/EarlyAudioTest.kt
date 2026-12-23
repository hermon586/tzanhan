package io.github.colonelpanic8.freefall.skydive

import io.github.colonelpanic8.freefall.skydive.EarlyAudio.Companion.FRAME
import io.github.colonelpanic8.freefall.skydive.EarlyAudio.Companion.FRAME_BYTES
import io.github.colonelpanic8.freefall.skydive.EarlyAudio.Companion.SAMPLE_RATE
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class EarlyAudioTest {
    @Test
    fun `an unarmed queue leaves every buffer untouched and observed`() {
        val audio = EarlyAudio()
        val input = tone(0)
        val buffer = buffer(input)
        var seen = 0

        audio.process(buffer, FRAME_BYTES, true) { _, _ -> seen++ }

        assertArrayEquals(input, samples(buffer))
        assertEquals(1, seen)
        assertFalse(audio.active)
    }

    @Test
    fun `holding silences WebRTC, hides audio from the level meter, and reports capture once`() {
        val notices = mutableListOf<Long>()
        val audio = EarlyAudio(onCaptured = { notices += it })
        assertTrue(audio.arm())
        var seen = 0

        repeat(3) { index ->
            val buffer = buffer(tone(index * FRAME))
            audio.process(buffer, FRAME_BYTES, true) { _, _ -> seen++ }
            assertTrue(samples(buffer).all { it == 0.toShort() })
        }

        assertEquals(0, seen)
        assertEquals(1, notices.size)
        assertTrue(audio.isCurrent(notices.single()))
        assertTrue(audio.holding)
    }

    @Test
    fun `numbered frames replay in order after one silent callback and end on live audio`() {
        val audio = EarlyAudio()
        audio.arm()
        repeat(20) { audio.process(buffer(numbered(it)), FRAME_BYTES, true) { _, _ -> } }

        assertEquals(200L, audio.authorize())
        val output = mutableListOf<Short>()
        var number = 20
        while (audio.active) {
            val buffer = buffer(numbered(number++))
            audio.process(buffer, FRAME_BYTES, true) { _, _ -> }
            output += samples(buffer).toList()
        }

        assertTrue(output.take(FRAME).all { it == 0.toShort() })
        val replay = output.drop(FRAME)
        // Float crossfades may land one step below the queued value.
        assertTrue(abs(replay.first() - numbered(0)[0]) <= 1)
        for (i in 1 until replay.size) assertTrue(replay[i] + 1 >= replay[i - 1])
        assertTrue(abs(replay.last() - numbered(number - 1)[0]) <= 1)
        val live = numbered(number)
        val after = buffer(live)
        audio.process(after, FRAME_BYTES, true) { _, _ -> }
        assertArrayEquals(live, samples(after))
    }

    @Test
    fun `continuous speech keeps playing faster until the lag is gone`() {
        for (backlog in listOf(10, 100, 300)) {
            val audio = EarlyAudio()
            audio.arm()
            var position = 0
            repeat(backlog) { audio.process(buffer(tone(FRAME * position++)), FRAME_BYTES, true) { _, _ -> } }
            audio.authorize()

            var callbacks = 0
            var loud = 0
            while (audio.active) {
                val buffer = buffer(tone(FRAME * position++))
                audio.process(buffer, FRAME_BYTES, true) { _, _ -> }
                if (loud(samples(buffer))) loud++
                callbacks++
            }

            assertTrue("backlog $backlog took $callbacks", callbacks <= backlog * 9 / 2 + 2)
            assertTrue("speech went quiet", loud >= callbacks - 2)
            val live = tone(FRAME * position)
            val after = buffer(live)
            audio.process(after, FRAME_BYTES, true) { _, _ -> }
            assertArrayEquals(live, samples(after))
        }
    }

    @Test
    fun `a long pause is shortened but the speech after it is kept`() {
        val audio = EarlyAudio()
        audio.arm()
        var position = 0
        repeat(200) {
            audio.process(buffer(ShortArray(FRAME)), FRAME_BYTES, true) { _, _ -> }
            position++
        }
        repeat(10) { audio.process(buffer(tone(FRAME * position++)), FRAME_BYTES, true) { _, _ -> } }
        audio.authorize()

        var callbacks = 0
        var quiet = 0
        while (audio.active) {
            val buffer = buffer(tone(FRAME * position++))
            audio.process(buffer, FRAME_BYTES, true) { _, _ -> }
            if (!loud(samples(buffer))) quiet++
            callbacks++
        }

        // A one-frame primer plus about 200 ms of the 2 s pause.
        assertTrue("kept $quiet quiet frames", quiet in 15..30)
        // Without skipping, 2.1 s of backlog takes about 840 callbacks.
        assertTrue("took $callbacks", callbacks < 200)
    }

    @Test
    fun `a queue that is only silence hands over to live audio quickly`() {
        val audio = EarlyAudio()
        audio.arm()
        repeat(300) { audio.process(buffer(ShortArray(FRAME)), FRAME_BYTES, true) { _, _ -> } }
        audio.authorize()

        var callbacks = 0
        while (audio.active) {
            audio.process(buffer(ShortArray(FRAME)), FRAME_BYTES, true) { _, _ -> }
            callbacks++
        }

        assertTrue("took $callbacks", callbacks < 40)
    }

    @Test
    fun `overflow discards the queue explicitly and stops touching buffers`() {
        val audio = EarlyAudio(capacity = 10 * FRAME)
        audio.arm()
        repeat(10) { audio.process(buffer(tone(FRAME * it)), FRAME_BYTES, true) { _, _ -> } }
        assertFalse(audio.overflowed)

        val buffer = buffer(tone(FRAME * 10))
        audio.process(buffer, FRAME_BYTES, true) { _, _ -> }

        assertTrue(audio.overflowed)
        assertTrue(samples(buffer).all { it == 0.toShort() })
        assertFalse(audio.active)
        assertEquals(-1L, audio.authorize())
        assertPassesThrough(audio)
    }

    @Test
    fun `a slow 19 second negotiation fits and the queue stays under 2 MB`() {
        assertTrue(EarlyAudio.CAPACITY_SAMPLES >= 20 * SAMPLE_RATE)
        assertTrue(EarlyAudio.CAPACITY_SAMPLES * 2 <= 2 * 1024 * 1024)
        val audio = EarlyAudio()
        audio.arm()
        val frame = buffer(tone(0))
        repeat(1_900) { audio.process(frame, FRAME_BYTES, true) { _, _ -> } }

        assertFalse(audio.overflowed)
        assertEquals(19_000L, audio.authorize())
    }

    @Test
    fun `invalidation while holding or replaying drops the queue for good`() {
        for (replaying in listOf(false, true)) {
            val notices = mutableListOf<Long>()
            val audio = EarlyAudio(onCaptured = { notices += it })
            audio.arm()
            repeat(50) { audio.process(buffer(tone(FRAME * it)), FRAME_BYTES, true) { _, _ -> } }
            if (replaying) {
                audio.authorize()
                repeat(3) { audio.process(buffer(tone(0)), FRAME_BYTES, true) { _, _ -> } }
                assertTrue(audio.active)
            }

            audio.invalidate()

            assertFalse(audio.active)
            assertFalse(audio.isCurrent(notices.single()))
            assertFalse(audio.arm())
            assertEquals(-1L, audio.authorize())
            assertPassesThrough(audio)
        }
    }

    @Test
    fun `synthetic zero byte callbacks keep time without counting as capture`() {
        val notices = mutableListOf<Long>()
        val audio = EarlyAudio(onCaptured = { notices += it })
        audio.arm()
        val buffer = buffer(tone(0))

        repeat(5) { audio.process(buffer, 0, true) { _, _ -> } }

        assertTrue(notices.isEmpty())
        assertTrue(samples(buffer).all { it == 0.toShort() })
        assertEquals(50L, audio.authorize())
    }

    @Test
    fun `unsupported formats and sizes disable the queue safely`() {
        for (case in 0..2) {
            val audio = EarlyAudio()
            audio.arm()
            val buffer = buffer(tone(0))
            when (case) {
                0 -> audio.process(buffer, FRAME_BYTES, false) { _, _ -> }
                1 -> audio.process(buffer, FRAME_BYTES / 2, true) { _, _ -> }
                else -> audio.process(ByteBuffer.allocateDirect(FRAME), FRAME, true) { _, _ -> }
            }

            assertTrue(audio.unsupported)
            assertFalse(audio.active)
            if (case < 2) assertTrue(samples(buffer).all { it == 0.toShort() })
            assertPassesThrough(audio)
        }
    }

    @Test
    fun `authorization happens once`() {
        val audio = EarlyAudio()
        assertEquals(-1L, audio.authorize())
        audio.arm()
        audio.process(buffer(tone(0)), FRAME_BYTES, true) { _, _ -> }

        assertEquals(10L, audio.authorize())
        assertEquals(-1L, audio.authorize())
        assertFalse(audio.holding)
        assertTrue(audio.active)
    }

    @Test
    fun `the level meter sees live audio before the replay overwrites it`() {
        val audio = EarlyAudio()
        audio.arm()
        repeat(30) { audio.process(buffer(ShortArray(FRAME) { 7 }), FRAME_BYTES, true) { _, _ -> } }
        audio.authorize()
        audio.process(buffer(ShortArray(FRAME) { 7 }), FRAME_BYTES, true) { _, _ -> }
        val observed = mutableListOf<Short>()
        val buffer = buffer(ShortArray(FRAME) { 1234 })

        audio.process(buffer, FRAME_BYTES, true) { seen, bytes ->
            assertEquals(FRAME_BYTES, bytes)
            observed += samples(seen)[0]
        }

        assertEquals(listOf<Short>(1234), observed)
        assertTrue(abs(samples(buffer)[0] - 7) <= 1)
    }

    private fun assertPassesThrough(audio: EarlyAudio) {
        val input = tone(123)
        val buffer = buffer(input)
        var seen = 0
        audio.process(buffer, FRAME_BYTES, true) { _, _ -> seen++ }
        assertArrayEquals(input, samples(buffer))
        assertEquals(1, seen)
    }

    private fun numbered(frame: Int): ShortArray = ShortArray(FRAME) { (1_000 + frame * 100).toShort() }

    private fun tone(start: Int): ShortArray =
        ShortArray(FRAME) { (8_000 * sin(2 * PI * 220 * (start + it) / SAMPLE_RATE)).toInt().toShort() }

    private fun loud(samples: ShortArray): Boolean {
        var energy = 0L
        for (i in samples.indices step 2) energy += samples[i] * samples[i]
        return energy > 200L * 200L * FRAME / 2
    }

    private fun buffer(samples: ShortArray): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(FRAME_BYTES)
        samples.forEachIndexed { i, sample ->
            buffer.put(2 * i, sample.toByte())
            buffer.put(2 * i + 1, (sample.toInt() shr 8).toByte())
        }
        return buffer
    }

    private fun samples(buffer: ByteBuffer): ShortArray =
        ShortArray(FRAME) { i ->
            ((buffer.get(2 * i).toInt() and 0xff) or (buffer.get(2 * i + 1).toInt() shl 8)).toShort()
        }
}
