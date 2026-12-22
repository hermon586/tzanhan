package io.github.colonelpanic8.freefall.service

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundServiceGateTest {
    private val fallback = ServiceBinding(ServiceCoverage.LONG_RUNNING, microphone = false)
    private val voice = ServiceBinding(ServiceCoverage.LONG_RUNNING, microphone = true)

    @Test
    fun `stopping waits for all delayed Android starts even out of order`() {
        val gate = ForegroundServiceGate()
        val old = gate.starting(1)
        assertFalse(gate.stop(1))
        assertTrue(old.promoted.isCancelled)
        assertFalse(gate.canStop)
        gate.delivered(1, voice)
        assertTrue(gate.canStop)
        assertNull(gate.current)

        val outOfOrder = ForegroundServiceGate()
        outOfOrder.starting(1)
        outOfOrder.starting(2)
        outOfOrder.delivered(2, voice)
        assertFalse(outOfOrder.stop(2))
        assertFalse(outOfOrder.canStop)
        outOfOrder.delivered(1, fallback)
        assertTrue(outOfOrder.canStop)
    }

    @Test
    fun `stale promotion and stop cannot change actual coverage for a replacement`() =
        runTest {
            val gate = ForegroundServiceGate()
            val old = gate.starting(1)
            val current = gate.starting(2)
            assertTrue(old.promoted.isCancelled)
            gate.delivered(1, voice)
            assertFalse(current.promoted.isCompleted)
            assertFalse(gate.stop(1))
            gate.delivered(2, fallback)
            assertEquals(fallback, current.promoted.await())
            gate.delivered(2, voice)
            assertFalse(checkNotNull(gate.current?.binding).microphone)
            assertTrue(gate.stop(2))
        }
}
