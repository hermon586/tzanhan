@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.colonelpanic8.freefall.skydive

import android.media.MediaRecorder
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class SpeechPlaybackTest {
    @Test
    fun `stopping or failed replacement invalidates stale callbacks and releases microphone`() =
        runTest {
            val states = mutableListOf<Boolean>()
            val playback = SpeechPlayback(this, {}, states::add)
            playback.start(10) { true }
            val first = playback.activeId
            playback.finished(first)
            playback.stop()
            playback.start(5) { true }
            val next = playback.activeId
            playback.finished(first)
            advanceTimeBy(300)
            assertEquals(next, playback.activeId)
            playback.finished(next)
            advanceUntilIdle()
            assertEquals(listOf(true, false, true, false), states)
            assertNull(playback.activeId)

            val replacementStates = mutableListOf<Boolean>()
            val replacement = SpeechPlayback(this, {}, replacementStates::add)
            replacement.start(15) { true }
            val replaced = replacement.activeId
            replacement.start(5) { false }
            replacement.finished(replaced)
            advanceUntilIdle()
            assertNull(replacement.activeId)
            assertEquals(false, replacementStates.last())
            assertEquals(1, replacementStates.count { !it })
        }

    @Test
    fun `missing engine completion cannot keep the microphone gated indefinitely`() =
        runTest {
            var stops = 0
            val states = mutableListOf<Boolean>()
            val playback = SpeechPlayback(this, { stops++ }, states::add)
            playback.start(2000) { true }
            advanceTimeBy(120001)
            assertEquals(1, stops)
            assertNull(playback.activeId)
            assertEquals(listOf(true, false), states)
        }

    @Test
    fun `audio focus lease stays balanced across overlapping utterances and failures`() =
        runTest {
            var acquires = 0
            var releases = 0
            var grant = true
            val lease =
                AudioFocusLease {
                    acquires++
                    if (grant) {
                        { releases++ }
                    } else {
                        null
                    }
                }
            val playback =
                SpeechPlayback(this, {}) { speaking ->
                    if (speaking) lease.acquire() else lease.release()
                }

            // Failed focus grant does not block later retries.
            grant = false
            lease.acquire()
            assertFalse(lease.held)
            assertEquals(1, acquires)
            assertEquals(0, releases)

            // Overlapping speech keeps a single focus grant until playback completes.
            grant = true
            playback.start(10) { true }
            val first = playback.activeId
            assertTrue(lease.held)
            assertEquals(2, acquires)
            assertEquals(0, releases)

            playback.start(10) { true }
            val second = playback.activeId
            assertTrue(lease.held)
            assertEquals(2, acquires)
            assertEquals(0, releases)

            playback.finished(first)
            advanceTimeBy(300)
            assertTrue(lease.held)
            assertEquals(0, releases)

            playback.finished(second)
            advanceUntilIdle()
            assertFalse(lease.held)
            assertEquals(1, releases)

            // Extra release is a no-op; failed play immediately releases focus.
            lease.release()
            assertEquals(1, releases)

            playback.start(5) { false }
            assertFalse(lease.held)
            assertEquals(3, acquires)
            assertEquals(2, releases)
        }

    @Test
    fun `listening uses voice recognition source and selects locale by script`() {
        assertEquals(MediaRecorder.AudioSource.VOICE_RECOGNITION, LISTENING_AUDIO_SOURCE)
        assertEquals(HEBREW_SPEECH_LOCALE, selectSpeechLocale("שלום מה נשמע?", Locale.US))
        assertEquals(HEBREW_SPEECH_LOCALE, selectSpeechLocale("WhatsApp: שלחתי הודעה", Locale.US))
        assertEquals(Locale.US, selectSpeechLocale("Sent the message.", Locale.US))
        assertEquals(Locale.US, selectSpeechLocale("Sent the message.", HEBREW_SPEECH_LOCALE))
        assertEquals(Locale.UK, selectSpeechLocale("12:30!", Locale.UK))
    }
}
