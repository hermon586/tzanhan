package io.github.colonelpanic8.freefall.assistant

import io.github.colonelpanic8.freefall.SessionLifecycle
import io.github.colonelpanic8.freefall.SessionUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantCueTrackerTest {
    private val starting = SessionUiState(lifecycle = SessionLifecycle.STARTING, assistantMode = true)
    private val running = starting.copy(lifecycle = SessionLifecycle.RUNNING)

    private fun cues(vararg states: SessionUiState): List<AssistantCue?> {
        val tracker = AssistantCueTracker()
        return states.map(tracker::next)
    }

    @Test
    fun earlyAssistantAudioSignalsOnceEvenOnTheMainDisplay() {
        val launch = starting.copy(assistantMode = false, fromAssistant = true)
        val ready = launch.copy(earlyListening = true)
        val connected = launch.copy(lifecycle = SessionLifecycle.RUNNING)
        assertEquals(
            listOf(null, AssistantCue.START, null, null, AssistantCue.STOP),
            cues(launch, ready, ready, connected, SessionUiState()),
        )
        assertEquals(listOf(null, null), cues(launch, ready.copy(micMuted = true)))
    }

    @Test
    fun `tracks assistant start and stop cues across reconnects, failures, and screen share`() {
        assertEquals(
            listOf(null, AssistantCue.START, null, null, AssistantCue.STOP, null),
            cues(starting, running, starting, running, SessionUiState(), SessionUiState()),
        )
        assertEquals(
            listOf(AssistantCue.START, AssistantCue.STOP, null),
            cues(running, running.copy(lifecycle = SessionLifecycle.STOPPING), SessionUiState()),
        )
        assertEquals(listOf(null, AssistantCue.STOP), cues(starting, SessionUiState(errorBanner = "failed")))
        val share = running.copy(assistantMode = false)
        assertEquals(listOf(null, null, null), cues(share.copy(lifecycle = SessionLifecycle.STARTING), share, SessionUiState()))
    }
}
