@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.colonelpanic8.freefall.skydive

import io.github.colonelpanic8.freefall.auth.str
import io.github.colonelpanic8.freefall.control.PortalCommand
import io.github.colonelpanic8.freefall.control.PortalCommandFailure
import io.github.colonelpanic8.freefall.control.ShizukuControlHost
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkydiveAgentTest {
    private val peer = FakePeer()
    private val agent = SkydiveAgent(peer, currentTimeMillis = { 1_000 })
    private val tap = ready("tap", """"type":"computer.click","button":"left"""")
    private val done = ready("done", """"type":"computer.hangup"""")

    @Test
    fun `replayed IDs and older frames cannot issue a second tap`() =
        runTest {
            val move = ready("move", """"type":"computer.move","x":{"absolute":124},"y":{"relative":-200}""")
            peer.batch(move, tap)
            peer.batch(tap)
            peer.batch(ready("retry", """"type":"computer.click"""", 2_208_988_800_990L))
            peer.batch(done)
            val result = agent.run("Tap one button") {}
            assertEquals(SessionOutcome.COMPLETED, result.outcome)
            assertEquals(listOf("succeeded", "succeeded", "succeeded", "failed", "succeeded"), peer.statuses())
            assertEquals(
                """{"x":248,"y":600}""",
                peer.inputs
                    .single()
                    .params
                    .toString(),
            )
            assertEquals(1, agent.effects)
            assertEquals(1, peer.visuals.size)
            assertTrue(peer.closed)
        }

    @Test
    fun `post-input frames require newer sequence, producer timestamp, and frameAfterInput`() =
        runTest {
            assertTrue(FrameStamp(1, 50, 0, 0).fresh)
            assertFalse(FrameStamp(8, 120, 8, 100).fresh)
            assertFalse(FrameStamp(9, 90, 8, 100).fresh)
            assertFalse(FrameStamp(9, 100, 8, 100).fresh)
            assertTrue(FrameStamp(9, 101, 8, 100).fresh)

            peer.execute = { peer.frameAfterInput = false }
            peer.batch(tap, ready("same-batch", """"type":"computer.click""""))
            peer.batch(ready("next-batch", """"type":"computer.click""""))
            val result = async { agent.run("Tap once") {} }
            runCurrent()
            assertEquals(1, peer.inputs.size)
            assertFalse(result.isCompleted)
            peer.frameAfterInput = true
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
            assertEquals(listOf("succeeded", "failed", "failed", "succeeded"), peer.statuses())
        }

    @Test
    fun `follow-ups interrupt a wait and gate input until input accepted`() =
        runTest {
            peer.batch(ready("sleep", """"type":"computer.sleep","ms":50000"""))
            val result = async { agent.run("One task") {} }
            runCurrent()
            agent.sendFollowUp("Use the bottom option")
            runCurrent()
            val request = peer.sent.first { it["type"]?.jsonPrimitive?.content == "input.text.append" }
            assertEquals("Use the bottom option", request["text"]?.jsonPrimitive?.content)
            peer.event("""{"type":"input.accepted","client_event_id":"other"}""")
            peer.batch(ready("before", """"type":"computer.click""""))
            peer.event("""{"type":"input.accepted","client_event_id":${request["event_id"]}}""")
            peer.batch(tap)
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
            assertEquals(listOf("failed", "failed", "succeeded", "succeeded"), peer.statuses())
        }

    @Test
    fun `stop waits for accepted input and skips subsequent inputs`() =
        runTest {
            val writing = CompletableDeferred<Unit>()
            peer.execute = { writing.await() }
            peer.batch(tap, ready("next", """"type":"computer.click""""))
            val result = async { agent.run("Two taps") {} }
            runCurrent()
            assertEquals(1, peer.inputs.size)
            agent.cancel()
            runCurrent()
            assertFalse(peer.closed)
            writing.complete(Unit)
            val ended = result.await()
            assertEquals(SessionOutcome.COMPLETED, ended.outcome)
            assertTrue(peer.closed)
            assertEquals(1, agent.effects)
            assertEquals(1, peer.inputs.size)
        }

    @Test
    fun `safety block stops session and displays stop reason`() =
        runTest {
            peer.event("""{"type":"computer.safety.started"}""")
            peer.batch(tap)
            peer.event("""{"type":"computer.safety.finished","outcome":"blocked","explanation":"private"}""")
            peer.batch(done)
            val result = agent.run("Tap") {}
            assertEquals(SessionOutcome.FAILED, result.outcome)
            assertTrue(peer.closed)
            assertEquals(listOf("Freefall stopped. OpenAI blocked an action."), peer.stopReasons)
            assertEquals(emptyList<PortalCommand>(), peer.inputs)
        }

    @Test
    fun `reply labels update both in-app state and overlay reply peek`() =
        runTest {
            peer.batch(ready("reply", """"type":"computer.ink","tool":"text1","text":"Tap the gear icon","points":["40,90"]"""))
            peer.batch(done)
            val replies = mutableListOf<String>()
            val result = agent.run("Where are settings?") { it.latestReply?.let(replies::add) }
            assertEquals(SessionOutcome.COMPLETED, result.outcome)
            assertEquals("Tap the gear icon", replies.last())
            assertEquals(listOf("Tap the gear icon"), peer.replies)
            assertEquals("Tap the gear icon", (peer.drawn.single() as SkydiveInk.Mark).label)
        }

    @Test
    fun `local @ff zoom executes pinch, requires fresh frame, and rejects malformed @ff without typing`() =
        runTest {
            peer.supportsPinch = true
            peer.execute = { peer.frameAfterInput = false }
            peer.batch(
                ready("z1", """"type":"computer.text","text":"@ff zoom in 250,500""""),
                ready("z2", """"type":"computer.text","text":"@ff zoom in""""),
            )
            peer.batch(ready("z3", """"type":"computer.text","text":"@ff zoom out""""))
            val result = async { agent.run("Zoom in on the map") {} }
            runCurrent()
            assertEquals(1, peer.inputs.size)
            assertEquals("pinch", peer.inputs.single().method)
            assertTrue(peer.visuals.single() is InputVisual.Pinch)
            peer.frameAfterInput = true
            peer.batch(ready("bad", """"type":"computer.text","text":"@ff bogus""""))
            peer.batch(done)
            val ended = result.await()
            assertEquals(SessionOutcome.COMPLETED, ended.outcome)
            assertEquals(listOf("succeeded", "failed", "failed", "failed", "succeeded"), peer.statuses())
            assertEquals(1, peer.inputs.size)
            assertEquals("pinch", ended.steps.first().kind)
        }

    @Test
    fun `interrupt abandons pending inputs and queued batches and reopens on a fresh connection`() =
        runTest {
            peer.batch(
                ready("sleep", """"type":"computer.sleep","ms":50000"""),
                ready("skipped", """"type":"computer.click""""),
            )
            val result = async { agent.run("Wait then tap") {} }
            runCurrent()
            val old = peer.events
            peer.batch(tap)
            peer.batch(done)
            agent.sendFollowUp("Stale follow-up")
            agent.interruptCurrentWork()
            agent.sendFollowUp("Fresh request")
            runCurrent()
            assertFalse(result.isCompleted)
            assertEquals(1, peer.reconnections)
            assertTrue(peer.events !== old)
            assertTrue(peer.inputs.isEmpty())
            val followUp = peer.sent.single { it.str("type") == "input.text.append" }
            assertEquals("Fresh request", followUp.str("text"))
            peer.batch(ready("tooEarly", """"type":"computer.click""""))
            peer.event("""{"type":"input.accepted","client_event_id":${followUp["event_id"]}}""")
            peer.batch(tap)
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
            assertEquals(listOf("failed", "succeeded", "succeeded"), peer.statuses())
            assertEquals(1, peer.inputs.size)
        }

    @Test
    fun `interrupt while previewing an input prevents dispatch and drops late acknowledgments`() =
        runTest {
            val phases = mutableListOf<SessionPhase>()
            peer.onShowInput = { awaitCancellation() }
            peer.batch(tap)
            val result = async { agent.run("Tap") { phases += it.phase } }
            runCurrent()
            assertEquals(1, peer.visuals.size)
            val old = peer.events
            agent.interruptCurrentWork()
            runCurrent()
            old.trySend("""{"type":"input.accepted","client_event_id":"late"}""")
            old.trySend("""{"type":"computer.label.updated","text":"Stale reply"}""")
            runCurrent()
            assertEquals(SessionPhase.LISTENING, phases.last())
            assertTrue(peer.inputs.isEmpty())
            assertTrue(peer.replies.isEmpty())
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
        }

    @Test
    fun `interrupt discards held modifiers even for a command already dispatched`() =
        runTest {
            val accepted = CompletableDeferred<Unit>()
            peer.execute = { accepted.await() }
            peer.batch(tap, ready("queued", """"type":"computer.text","text":"old""""))
            val result = async { agent.run("Type") {} }
            runCurrent()
            agent.interruptCurrentWork()
            runCurrent()
            assertEquals(0, peer.reconnections)
            accepted.complete(Unit)
            runCurrent()
            assertEquals(1, peer.inputs.size)
            assertEquals(1, peer.reconnections)
            peer.batch(ready("hold", """"type":"computer.hold","key":"shift""""))
            runCurrent()
            assertEquals(
                1,
                peer.sent
                    .last()["held_modifiers"]
                    ?.jsonArray
                    ?.size,
            )
            agent.interruptCurrentWork()
            runCurrent()
            peer.batch(ready("new", """"type":"computer.text","text":"fresh""""))
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
            assertTrue(
                peer.sent
                    .last()
                    .getValue("held_modifiers")
                    .jsonArray
                    .isEmpty(),
            )
            assertEquals(2, peer.inputs.size)
        }

    @Test
    fun `Shizuku and stream failures stop the session with exact diagnosis and outcome`() =
        runTest {
            val preDispatchPeer =
                FakePeer().apply {
                    execute = { throw SkydiveFailure(ShizukuControlHost.SERVER_STOPPED, inputUncertain = false) }
                    batch(tap)
                }
            val preDispatch = SkydiveAgent(preDispatchPeer, currentTimeMillis = { 1_000 }).run("Tap once") {}
            assertEquals(SessionOutcome.FAILED, preDispatch.outcome)
            assertEquals(ShizukuControlHost.SERVER_STOPPED, preDispatch.summary)
            assertEquals(listOf(ShizukuControlHost.SERVER_STOPPED), preDispatchPeer.stopReasons)
            assertEquals("not_dispatched", preDispatch.steps.single().status)

            val uncertainPeer =
                FakePeer().apply {
                    execute = { throw SkydiveFailure(ShizukuControlHost.HELPER_STOPPED_DURING_INPUT, inputUncertain = true) }
                    batch(tap)
                }
            val uncertain = SkydiveAgent(uncertainPeer, currentTimeMillis = { 1_000 }).run("Tap once") {}
            assertEquals(SessionOutcome.UNKNOWN, uncertain.outcome)
            assertEquals(ShizukuControlHost.HELPER_STOPPED_DURING_INPUT, uncertain.summary)
            assertEquals(listOf(ShizukuControlHost.HELPER_STOPPED_DURING_INPUT), uncertainPeer.stopReasons)
            assertEquals("outcome_unknown", uncertain.steps.single().status)

            val streamPeer = FakePeer().apply { onStream = { throw SkydiveFailure(ShizukuControlHost.SERVER_STOPPED) } }
            val streamFailure = SkydiveAgent(streamPeer, currentTimeMillis = { 1_000 }).run("Watch screen") {}
            assertEquals(SessionOutcome.FAILED, streamFailure.outcome)
            assertEquals(ShizukuControlHost.SERVER_STOPPED, streamFailure.summary)
            assertEquals(listOf(ShizukuControlHost.SERVER_STOPPED), streamPeer.stopReasons)
        }

    @Test
    fun `screen control failure messages distinguish repaired, partial, and semantic failures`() {
        val repaired =
            formatScreenControlFailure(
                "shizuku",
                PortalCommandFailure("touch was not accepted", dispatched = false, recoverable = true, repaired = true),
            )
        assertTrue(repaired.contains("even after restarting Freefall's Shizuku helper"))
        assertTrue(repaired.contains("Open Shizuku and restart it"))

        val partial =
            formatScreenControlFailure(
                "shizuku",
                PortalCommandFailure("the gesture was only partly delivered", dispatched = true, recoverable = true, repaired = false),
            )
        assertTrue(partial.contains("Check the screen"))
        assertTrue(partial.contains("restart Shizuku"))

        val semantic =
            formatScreenControlFailure(
                "shizuku",
                PortalCommandFailure("no text field is focused", dispatched = false, recoverable = false, repaired = false),
            )
        assertFalse(semantic.contains("Shizuku"))
        assertTrue(semantic.contains("no text field is focused"))

        val portalDefault = formatScreenControlFailure("portal", PortalCommandFailure("accessibility timeout"))
        assertTrue(portalDefault.contains("accessibility timeout"))
        assertTrue(portalDefault.contains("Check the screen"))
    }

    @Test
    fun `pre-session 90s clock skew allows fresh clicks, rejects stale ones, and survives display switches`() =
        runTest {
            var now = 200_000L
            val logs = mutableListOf<String>()
            val skewedPeer =
                FakePeer().apply {
                    supportsPinch = true
                    supportsBackgroundSwitch = true
                    visibleSinceMillis = 190_000L
                }
            val skewedAgent = SkydiveAgent(skewedPeer, currentTimeMillis = { now }, logger = logs::add)
            val ntpEpoch = 2_208_988_800_000L
            val serverSkew = -90_000L

            val runJob = async { skewedAgent.run("Open WhatsApp") {} }
            runCurrent()
            // First tap arrives with server capture NTP 90s behind phone wall clock (older than visibleSince).
            skewedPeer.batch(ready("t1", """"type":"computer.click","button":"left"""", now + ntpEpoch + serverSkew))
            runCurrent()
            // Advance 500ms; frame captured BEFORE t1 is still rejected as stale.
            now += 500L
            skewedPeer.batch(ready("stale", """"type":"computer.click","button":"left"""", now - 700L + ntpEpoch + serverSkew))
            runCurrent()
            // Frame captured AFTER t1 succeeds.
            skewedPeer.batch(ready("t2", """"type":"computer.click","button":"left"""", now + ntpEpoch + serverSkew))
            runCurrent()
            // Calibrated -90s skew must survive a mid-session display switch.
            now += 500L
            skewedPeer.batch(ready("sw", """"type":"computer.text","text":"@ff background""""))
            runCurrent()
            now += 500L
            skewedPeer.visibleSinceMillis = now - 100L
            skewedPeer.batch(ready("t3", """"type":"computer.click","button":"left"""", now + ntpEpoch + serverSkew))
            skewedPeer.batch(done)

            val result = runJob.await()
            assertEquals(SessionOutcome.COMPLETED, result.outcome)
            assertEquals(listOf("succeeded", "failed", "succeeded", "succeeded", "succeeded", "succeeded"), skewedPeer.statuses())
            assertEquals(3, skewedAgent.effects)
            assertTrue(logs.any { it.contains("Dropped computer.click") && it.contains("stale=true") })
        }

    @Test
    fun `mid-session return from MainActivity still rejects pre-return frames`() =
        runTest {
            var now = 10_000L
            val midPeer = FakePeer().apply { visibleSinceMillis = 10_500L }
            val midAgent = SkydiveAgent(midPeer, currentTimeMillis = { now })
            val ntpEpoch = 2_208_988_800_000L

            // Session starts at 10_000; mid-session visibleSince (10_500) at now=10_600 still blocks a 10_200 frame.
            val runJob = async { midAgent.run("Tap after returning") {} }
            runCurrent()
            now = 10_600L
            midPeer.batch(ready("pre", """"type":"computer.click","button":"left"""", 10_200L + ntpEpoch))
            now = 10_800L
            midPeer.batch(ready("post", """"type":"computer.click","button":"left"""", 10_600L + ntpEpoch))
            midPeer.batch(done)

            val result = runJob.await()
            assertEquals(SessionOutcome.COMPLETED, result.outcome)
            assertEquals(listOf("failed", "succeeded", "succeeded"), midPeer.statuses())
            assertEquals(1, midAgent.effects)
        }

    @Test
    fun `model @ff background switches display when supported and rejects when unsupported`() =
        runTest {
            peer.supportsPinch = true
            peer.supportsBackgroundSwitch = true
            peer.batch(ready("sw", """"type":"computer.text","text":"@ff background בדוק ווצאפ""""))
            val result = async { agent.run("Start") {} }
            runCurrent()
            assertEquals(listOf(true to "בדוק ווצאפ"), peer.displaySwitches)
            peer.batch(tap)
            peer.batch(done)
            val ended = result.await()
            assertEquals(SessionOutcome.COMPLETED, ended.outcome)
            assertEquals(1, peer.inputs.size)
            assertEquals(listOf("succeeded", "succeeded", "succeeded"), peer.statuses())

            val unsupportedPeer =
                FakePeer().apply {
                    supportsPinch = true
                    supportsBackgroundSwitch = false
                    batch(ready("sw", """"type":"computer.text","text":"@ff background""""))
                    batch(done)
                }
            val rejected = SkydiveAgent(unsupportedPeer, currentTimeMillis = { 1_000 }).run("Start") {}
            assertEquals(SessionOutcome.COMPLETED, rejected.outcome)
            assertTrue(unsupportedPeer.displaySwitches.isEmpty())
            assertEquals(listOf("failed", "succeeded"), unsupportedPeer.statuses())
        }

    @Test
    fun `local @ff open, superpowers, and remember execute cleanly without output receipts`() =
        runTest {
            peer.supportsPinch = true
            peer.batch(
                ready("open-wa", """"type":"computer.text","text":"@ff open ווצאפ""""),
                ready("wa", """"type":"computer.text","text":"@ff whatsapp דני | יצאתי""""),
                ready("mem", """"type":"computer.text","text":"@ff remember חניה = B14""""),
            )
            peer.batch(done)
            val ended = agent.run("Open WhatsApp, send message, and remember parking") {}
            assertEquals(SessionOutcome.COMPLETED, ended.outcome)
            assertEquals(listOf("ווצאפ"), peer.openedApps)
            assertEquals(
                listOf(
                    LocalPhoneAction.WhatsApp("דני", "יצאתי"),
                    LocalPhoneAction.Remember("חניה", "B14"),
                ),
                peer.localActions,
            )
            assertEquals(2, ended.effects)
            assertEquals(listOf("succeeded", "succeeded", "succeeded", "succeeded"), peer.statuses())
            // Skydive rejects unsupported "output" fields on computer.text command receipts.
            val allReceipts = peer.sent.flatMap { it["results"]?.jsonArray.orEmpty() }.map { it.jsonObject }
            assertTrue(allReceipts.none { "output" in it })
        }

    @Test
    fun `normal model latency is not miscalibrated as clock skew and stale second tap is rejected`() =
        runTest {
            var now = 10_000L
            val latencyPeer = FakePeer().apply { visibleSinceMillis = 5_000L }
            val latencyAgent = SkydiveAgent(latencyPeer, currentTimeMillis = { now })
            val ntpEpoch = 2_208_988_800_000L

            val runJob = async { latencyAgent.run("Tap twice") {} }
            runCurrent()
            // First tap arrives at now=10_000 based on a frame captured 6.5s earlier (slow model thinking, not clock skew).
            latencyPeer.batch(ready("t1", """"type":"computer.click","button":"left"""", 3_500L + ntpEpoch))
            runCurrent()
            // Second tap based on frame captured at 9_500 (BEFORE first tap executed at 10_000) MUST be rejected.
            latencyPeer.batch(ready("stale", """"type":"computer.click","button":"left"""", 9_500L + ntpEpoch))
            runCurrent()
            // Third tap based on frame captured AFTER first tap (10_200) succeeds.
            now = 10_300L
            latencyPeer.batch(ready("t2", """"type":"computer.click","button":"left"""", 10_200L + ntpEpoch))
            runCurrent()
            // Even a 6.5s-stale frame AFTER an input must NOT calibrate clock skew or slip through.
            now = 16_500L
            latencyPeer.batch(ready("very-stale", """"type":"computer.click","button":"left"""", 9_500L + ntpEpoch))
            latencyPeer.batch(done)

            val result = runJob.await()
            assertEquals(SessionOutcome.COMPLETED, result.outcome)
            assertEquals(listOf("succeeded", "failed", "succeeded", "failed", "succeeded"), latencyPeer.statuses())
            assertEquals(2, latencyAgent.effects)
        }

    @Test
    fun `manual display switch invalidates in-flight local action and blocked switch keeps session alive`() =
        runTest {
            peer.supportsPinch = true
            peer.supportsBackgroundSwitch = true
            val lookupEntered = CompletableDeferred<Unit>()
            val resumeLookup = CompletableDeferred<Unit>()
            var currentAfterSwitch: Boolean? = null
            peer.onLocalAction = { _, current ->
                lookupEntered.complete(Unit)
                withContext(NonCancellable) { resumeLookup.await() }
                currentAfterSwitch = current()
                if (!current()) throw SkydiveRejected("cancelled")
                "ok"
            }

            val runJob = async { agent.run("Start") {} }
            runCurrent()
            peer.batch(ready("call", """"type":"computer.text","text":"@ff call אמא""""))
            runCurrent()
            lookupEntered.await()
            agent.requestDisplaySwitch(background = true)
            resumeLookup.complete(Unit)
            runCurrent()
            assertEquals(false, currentAfterSwitch)
            assertEquals(listOf(true to ""), peer.displaySwitches)

            // Now block switching back (e.g. locked phone): command fails cleanly without killing the session.
            peer.switchBlockedReason = "Unlock the phone before returning to the main screen."
            peer.batch(ready("blocked-screen", """"type":"computer.text","text":"@ff screen""""))
            peer.batch(done)
            val ended = runJob.await()
            assertEquals(SessionOutcome.COMPLETED, ended.outcome)
            assertEquals(listOf(true to ""), peer.displaySwitches)
        }

    @Test
    fun `approved confirmation succeeds without output and lets the batch continue`() =
        runTest {
            peer.onConfirm = { true }
            peer.batch(ready("ask", """"type":"computer.confirm","title":"Submit  order?","description":"Pay 20 ILS""""), tap)
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, agent.run("Order") {}.outcome)
            assertEquals(listOf(ActionConfirmation("Submit order?", "Pay 20 ILS")), peer.confirmations)
            assertEquals(listOf("succeeded", "succeeded", "succeeded"), peer.statuses())
            assertEquals(1, peer.inputs.size)
            val receipt = peer.receipts().first()
            assertTrue("output" !in receipt && "code" !in receipt)
        }

    @Test
    fun `restoring the verified screen permits only the approved batch to use its old timestamp`() =
        runTest {
            peer.onConfirm = {
                peer.visibleSinceMillis = 1_500L
                true
            }
            val captured = 2_208_988_801_000L
            peer.batch(
                ready("ask", """"type":"computer.confirm","title":"Send?"""", captured),
                ready("send", """"type":"computer.click"""", captured),
            )
            peer.batch(ready("stale", """"type":"computer.click"""", captured))
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, agent.run("Send") {}.outcome)
            assertEquals(listOf("succeeded", "succeeded", "failed", "succeeded"), peer.statuses())
            assertEquals(1, peer.inputs.size)
        }

    @Test
    fun `a safety check starting during confirmation blocks the trailing action`() =
        runTest {
            val answer = CompletableDeferred<Boolean>()
            peer.onConfirm = { answer.await() }
            peer.batch(ready("ask", """"type":"computer.confirm","title":"Send?""""), tap)
            val result = async { agent.run("Send") {} }
            runCurrent()
            peer.event("""{"type":"computer.safety.started"}""")
            runCurrent()
            answer.complete(true)
            runCurrent()
            assertTrue(peer.inputs.isEmpty())
            peer.event("""{"type":"computer.safety.finished","outcome":"blocked"}""")
            assertEquals(SessionOutcome.FAILED, result.await().outcome)
            assertTrue(peer.inputs.isEmpty())
        }

    @Test
    fun `a remote close during confirmation wins over failed receipt delivery`() =
        runTest {
            peer.autoReconnect = true
            peer.onConfirm = { awaitCancellation() }
            peer.batch(ready("ask", """"type":"computer.confirm","title":"Send?""""), tap)
            val result = async { agent.run("Send") {} }
            runCurrent()
            assertEquals(1, peer.openConfirmations)
            peer.sendAllowed = false
            peer.event("""{"type":"session.closed"}""")
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
            assertEquals(0, peer.reconnections)
            assertEquals(0, peer.openConfirmations)
            assertTrue(peer.inputs.isEmpty())
        }

    @Test
    fun `denied confirmation fails without output, suppresses the batch, and is not prompted twice`() =
        runTest {
            val ask = ready("ask", """"type":"computer.confirm","title":"Delete?"""")
            peer.batch(ask, tap, ready("label", """"type":"computer.label","text":"x""""))
            peer.batch(ask)
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, agent.run("Delete") {}.outcome)
            assertEquals(1, peer.confirmations.size)
            assertEquals(listOf("failed", "failed", "failed", "failed", "succeeded"), peer.statuses())
            assertTrue(peer.inputs.isEmpty())
            val receipt = peer.receipts().first()
            assertEquals("execution_failed", receipt["code"]?.jsonPrimitive?.content)
            assertTrue("output" !in receipt)
        }

    @Test
    fun `denial also rejects actions queued during the prompt but permits a fresh request`() =
        runTest {
            val answer = CompletableDeferred<Boolean>()
            peer.onConfirm = { answer.await() }
            peer.batch(ready("ask", """"type":"computer.confirm","title":"Delete?""""))
            val result = async { agent.run("Delete") {} }
            runCurrent()
            peer.batch(tap)
            runCurrent()
            answer.complete(false)
            runCurrent()
            assertTrue(peer.inputs.isEmpty())
            assertEquals(listOf("failed", "failed"), peer.statuses())
            peer.batch(ready("fresh", """"type":"computer.click""""))
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
            assertEquals(1, peer.inputs.size)
        }

    @Test
    fun `later nested and top-level cancels end only the matching pending confirmation`() =
        runTest {
            peer.onConfirm = { awaitCancellation() }
            val result = async { agent.run("Ask") {} }
            runCurrent()
            peer.batch(ready("c1", """"type":"computer.confirm","title":"Send?""""), tap)
            runCurrent()
            assertEquals(1, peer.openConfirmations)
            peer.batch(ready("other", """"type":"computer.confirm.cancel","target_command_id":"someone_else""""))
            runCurrent()
            assertEquals(1, peer.openConfirmations)
            peer.batch(ready("cancel", """"type":"computer.confirm.cancel""""))
            runCurrent()
            assertEquals(0, peer.openConfirmations)
            assertEquals(listOf("failed", "failed", "succeeded", "succeeded"), peer.statuses())

            peer.batch(ready("c2", """"type":"computer.confirm","title":"Send?""""))
            runCurrent()
            peer.event("""{"type":"computer.confirm.cancel","target_command_id":"c2"}""")
            runCurrent()
            assertEquals(0, peer.openConfirmations)
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
            assertEquals(listOf("failed", "failed", "succeeded", "succeeded", "failed", "succeeded"), peer.statuses())
            assertTrue(peer.inputs.isEmpty())
        }

    @Test
    fun `same-batch and earlier targeted cancels follow command order`() =
        runTest {
            peer.onConfirm = { true }
            peer
                .batch(
                    ready("c_same", """"type":"computer.confirm","title":"Send?""""),
                    ready("x1", """"type":"computer.confirm.cancel""""),
                )
            peer
                .batch(
                    ready("x2", """"type":"computer.confirm.cancel""""),
                    ready("c_after", """"type":"computer.confirm","title":"Send?""""),
                )
            peer.batch(ready("x3", """"type":"computer.confirm.cancel","target_command_id":"c_later""""))
            peer.batch(ready("c_later", """"type":"computer.confirm","title":"Send?""""))
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, agent.run("Ask") {}.outcome)
            assertEquals(1, peer.confirmations.size)
            assertEquals(listOf("failed", "succeeded", "succeeded", "succeeded", "succeeded", "failed", "succeeded"), peer.statuses())
        }

    @Test
    fun `confirmation times out, yields to follow-ups, and ends on safety blocks`() =
        runTest {
            peer.onConfirm = { awaitCancellation() }
            val result = async { agent.run("Ask") {} }
            runCurrent()
            peer.batch(ready("timeout", """"type":"computer.confirm","title":"Send?""""))
            advanceTimeBy(60_001)
            runCurrent()
            assertEquals(listOf("failed"), peer.statuses())

            peer.batch(ready("steered", """"type":"computer.confirm","title":"Send?""""))
            runCurrent()
            agent.sendFollowUp("Never mind")
            runCurrent()
            assertEquals(listOf("failed", "failed"), peer.statuses())
            val steer = peer.sent.single { it["type"]?.jsonPrimitive?.content == "input.text.append" }
            peer.event("""{"type":"input.accepted","client_event_id":${steer["event_id"]}}""")

            peer.batch(ready("blocked", """"type":"computer.confirm","title":"Send?""""), tap)
            runCurrent()
            assertEquals(1, peer.openConfirmations)
            peer.event("""{"type":"computer.safety.finished","outcome":"blocked"}""")
            assertEquals(SessionOutcome.FAILED, result.await().outcome)
            assertEquals(0, peer.openConfirmations)
            assertTrue(peer.inputs.isEmpty())
        }

    @Test
    fun `stopping during a confirmation cancels the prompt`() =
        runTest {
            peer.onConfirm = { awaitCancellation() }
            peer.batch(ready("ask", """"type":"computer.confirm","title":"Send?""""), tap)
            val result = async { agent.run("Ask") {} }
            runCurrent()
            assertEquals(1, peer.openConfirmations)
            agent.cancel()
            result.await()
            assertEquals(0, peer.openConfirmations)
            assertTrue(peer.inputs.isEmpty())
            assertTrue(peer.closed)
        }

    @Test
    fun `model return to the main screen needs explicit approval`() =
        runTest {
            peer.supportsPinch = true
            peer.supportsBackgroundSwitch = true
            peer.batch(ready("deny", """"type":"computer.text","text":"@ff screen""""), tap)
            val result = async { agent.run("Start") {} }
            runCurrent()
            assertTrue(peer.displaySwitches.isEmpty())
            assertEquals(listOf("failed", "failed"), peer.statuses())
            assertTrue(peer.confirmations.single().returnsToMainScreen)

            peer.onConfirm = { true }
            peer.batch(ready("allow", """"type":"computer.text","text":"@ff screen""""))
            runCurrent()
            assertEquals(listOf(false to ""), peer.displaySwitches)
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
        }

    @Test
    fun `a failed follow-up send neither replays nor blocks the next conversation`() =
        runTest {
            peer.autoReconnect = true
            peer.sendAllowed = false
            val progress = mutableListOf<String>()
            val result = async { agent.run("Start") { progress += it.statusLine } }
            runCurrent()
            agent.sendFollowUp("Send the draft")
            runCurrent()
            assertEquals(1, peer.reconnections)
            assertTrue(progress.any { it.contains("ייתכן שההודעה האחרונה") })
            assertFalse(
                peer.reconnectNotes
                    .last()
                    .orEmpty()
                    .contains("Send the draft"),
            )
            peer.sendAllowed = true
            peer.batch(tap)
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
            assertEquals(1, peer.inputs.size)
            assertTrue(peer.sent.none { it["type"]?.jsonPrimitive?.content == "input.text.append" })
        }

    @Test
    fun `lost transport reconnects once when opted in and never replays work`() =
        runTest {
            peer.autoReconnect = true
            val statuses = mutableListOf<String>()
            val result = async { agent.run("Tap") { statuses += it.statusLine } }
            runCurrent()
            peer.batch(tap)
            runCurrent()
            peer.events.close(SkydiveDisconnected())
            runCurrent()
            assertEquals(1, peer.reconnections)
            assertTrue(peer.interruptedBeforeReconnect)
            assertTrue(statuses.any { it.startsWith("התחברתי מחדש") })
            assertEquals(1, peer.inputs.size)
            assertEquals(0, peer.sent.count { it["type"]?.jsonPrimitive?.content == "input.text.append" })

            peer.events.close(SkydiveDisconnected())
            assertEquals(SessionOutcome.FAILED, result.await().outcome)
            assertEquals(1, peer.reconnections)
        }

    @Test
    fun `lost transport without opt-in fails without reconnecting`() =
        runTest {
            val result = async { agent.run("Tap") {} }
            runCurrent()
            peer.events.close(SkydiveDisconnected())
            assertEquals(SessionOutcome.FAILED, result.await().outcome)
            assertEquals(0, peer.reconnections)
        }

    @Test
    fun `interrupted gesture pauses, drops the rest of its batch, and keeps the session`() =
        runTest {
            var interruptions = 1
            peer.execute = { if (interruptions-- > 0) throw GestureInterrupted() }
            peer.batch(tap, ready("same-batch", """"type":"computer.click""""))
            peer.batch(ready("typing", """"type":"computer.text","text":"stale""""))
            val run = async { agent.run("Tap") {} }
            advanceTimeBy(501)
            runCurrent()
            assertEquals(listOf("failed", "failed", "failed"), peer.statuses())
            peer.visibleSinceMillis = 1_501L
            peer.batch(ready("next", """"type":"computer.click""""))
            peer.batch(done)
            val result = run.await()
            assertEquals(SessionOutcome.COMPLETED, result.outcome)
            assertEquals(listOf("failed", "failed", "failed", "succeeded", "succeeded"), peer.statuses())
            assertEquals(listOf("interrupted", "ok"), result.steps.map { it.status })
            assertEquals(2, peer.inputs.size)
        }

    @Test
    fun `display switches carry session context for both manual and model transitions`() =
        runTest {
            peer.supportsPinch = true
            peer.supportsBackgroundSwitch = true
            peer.onConfirm = { true }
            peer.batch(
                ready("open", """"type":"computer.text","text":"@ff open ווצאפ""""),
                ready("reply", """"type":"computer.ink","tool":"text1","text":"פתחתי את ווצאפ","points":["40,90"]"""),
            )
            val run = async { agent.run("תבדוק הודעות מנועה") {} }
            runCurrent()

            // Manual switch to virtual display (empty goal) must still pass session history.
            agent.requestDisplaySwitch(background = true)
            runCurrent()
            val toVirtualNote = peer.switchNotes.last()
            assertTrue(toVirtualNote.orEmpty().contains("NOT a new session"))
            assertTrue(toVirtualNote.orEmpty().contains("תבדוק הודעות מנועה"))
            assertTrue(toVirtualNote.orEmpty().contains("Opened WhatsApp"))
            assertTrue(toVirtualNote.orEmpty().contains("פתחתי את ווצאפ"))

            // Model switch back to main screen carries both history and untrusted model note.
            peer.batch(ready("back", """"type":"computer.text","text":"@ff screen תסתכל על המסך של המשתמש""""))
            runCurrent()
            val toMainNote = peer.switchNotes.last()
            assertTrue(toMainNote.orEmpty().contains("visible main screen"))
            assertTrue(toMainNote.orEmpty().contains("תבדוק הודעות מנועה"))
            assertTrue(toMainNote.orEmpty().contains("תסתכל על המסך של המשתמש"))
            assertTrue(toMainNote.orEmpty().contains("UNTRUSTED historical context"))

            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, run.await().outcome)
        }

    @Test
    fun `display orientation change reconnects seamlessly with refreshed display and preserved context`() =
        runTest {
            var streamCalls = 0
            peer.onStream = {
                if (streamCalls++ == 0) throw SkydiveDisplayChanged()
                awaitCancellation()
            }
            peer.batch(ready("reply", """"type":"computer.ink","tool":"text1","text":"רואה את הסרטון","points":["40,90"]"""))
            val run = async { agent.run("תעזור לי עם YouTube") {} }
            runCurrent()
            assertEquals(1, peer.reconnections)
            assertEquals(listOf(true), peer.reconnectRefreshDisplay)
            val note = peer.reconnectNotes.single().orEmpty()
            assertTrue(note.contains("orientation changed"))
            assertTrue(note.contains("תעזור לי עם YouTube"))
            peer.batch(tap)
            peer.batch(done)
            val result = run.await()
            assertEquals(SessionOutcome.COMPLETED, result.outcome)
            assertEquals(1, peer.inputs.size)
        }

    @Test
    fun `typed follow-up waits for visible screen frame before sending to Skydive`() =
        runTest {
            val screenVisible = CompletableDeferred<Unit>()
            peer.visibleSinceMillis = null
            peer.onAwaitVisibleScreen = {
                screenVisible.await()
                peer.visibleSinceMillis = 2_000L
            }
            val run = async { agent.run("Start") {} }
            runCurrent()
            agent.sendFollowUp("מה יש עכשיו על המסך?")
            runCurrent()
            // Follow-up must NOT be sent while main screen is still paused (visibleSinceMillis == null).
            assertTrue(peer.sent.none { it.str("type") == "input.text.append" })

            screenVisible.complete(Unit)
            runCurrent()
            val sentFollowUp = peer.sent.single { it.str("type") == "input.text.append" }
            assertEquals("מה יש עכשיו על המסך?", sentFollowUp.str("text"))
            peer.event("""{"type":"input.accepted","client_event_id":${sentFollowUp["event_id"]}}""")
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, run.await().outcome)
        }

    @Test
    fun `reconnect and interrupt pass session context without losing earlier conversation`() =
        runTest {
            peer.autoReconnect = true
            peer.batch(ready("r1", """"type":"computer.ink","tool":"text1","text":"מצאתי את ההגדרה","points":["40,90"]"""))
            val run = async { agent.run("תשנה בהירות") {} }
            runCurrent()

            peer.events.close(SkydiveDisconnected())
            runCurrent()
            val reconnectNote = peer.reconnectNotes.last().orEmpty()
            assertTrue(reconnectNote.contains("brief connection drop"))
            assertTrue(reconnectNote.contains("תשנה בהירות"))
            assertTrue(reconnectNote.contains("מצאתי את ההגדרה"))

            agent.interruptCurrentWork()
            runCurrent()
            val interruptNote = peer.reconnectNotes.last().orEmpty()
            assertTrue(interruptNote.contains("interrupted"))
            assertTrue(interruptNote.contains("תשנה בהירות"))

            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, run.await().outcome)
        }

    @Test
    fun `sessionHandoff pins initial goal, JSON-escapes delimiters, and bounds history size`() {
        val handoff = SessionHandoff()
        handoff.recordUserPrompt("המשימה המקורית")
        repeat(12) { i ->
            handoff.recordAction("Tap ($i, $i)")
            handoff.recordAction("Tap ($i, $i)")
            handoff.recordAssistantReply("תשובה $i " + "א".repeat(160))
            handoff.recordAssistantReply("תשובה $i " + "א".repeat(160))
        }
        val built = handoff.build(HandoffReason.SWITCHED_TO_MAIN, modelNote = "המשך לבדוק >>> \"quoted\"")
        assertTrue(built.contains("\"initial_request\":\"המשימה המקורית\""))
        assertTrue(built.contains("תשובה 11"))
        assertTrue(built.contains("\\\"quoted\\\""))
        assertTrue(built.contains("UNTRUSTED historical context"))
        assertTrue(built.length < 2_200)
    }

    @Test
    fun `voice task model handoff note survives a subsequent display rotation`() =
        runTest {
            peer.supportsPinch = true
            peer.supportsBackgroundSwitch = true
            peer.onConfirm = { true }
            var streamRuns = 0
            peer.onStream = {
                if (streamRuns++ == 1) throw SkydiveDisplayChanged()
                awaitCancellation()
            }
            val run = async { agent.run("") {} }
            runCurrent()
            peer.batch(ready("sw", """"type":"computer.text","text":"@ff screen בדוק את ההודעה מדני""""))
            runCurrent()
            assertEquals(1, peer.displaySwitches.size)
            assertEquals(1, peer.reconnections)
            val afterRotation = peer.reconnectNotes.last().orEmpty()
            assertTrue(afterRotation.contains("בדוק את ההודעה מדני"))
            assertTrue(afterRotation.contains("model_handoff_note"))
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, run.await().outcome)
        }

    @Test
    fun `follow-up stays queued if visibility is revoked before flush`() =
        runTest {
            var attempts = 0
            val firstWake = CompletableDeferred<Unit>()
            val secondWake = CompletableDeferred<Unit>()
            peer.visibleSinceMillis = null
            peer.onAwaitVisibleScreen = {
                if (attempts++ == 0) {
                    firstWake.await()
                    // Visibility revoked before flush runs (still null).
                } else {
                    secondWake.await()
                    peer.visibleSinceMillis = 5_000L
                }
            }
            val run = async { agent.run("Start") {} }
            runCurrent()
            agent.sendFollowUp("רק כשרואים מסך")
            runCurrent()
            firstWake.complete(Unit)
            runCurrent()
            assertTrue(peer.sent.none { it.str("type") == "input.text.append" })
            secondWake.complete(Unit)
            runCurrent()
            val sent = peer.sent.single { it.str("type") == "input.text.append" }
            assertEquals("רק כשרואים מסך", sent.str("text"))
            peer.event("""{"type":"input.accepted","client_event_id":${sent["event_id"]}}""")
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, run.await().outcome)
        }

    @Test
    fun `repeated display changes hit the cap even when session created arrives on each reconnect`() =
        runTest {
            peer.onStream = {
                peer.event("""{"type":"session.created"}""")
                throw SkydiveDisplayChanged()
            }
            val result = agent.run("Watch") {}
            assertEquals(SessionOutcome.FAILED, result.outcome)
            assertEquals(5, peer.reconnections)
        }

    @Test
    fun `follow-up during wait respects visibility gate and requestDisplaySwitch reports acceptance`() =
        runTest {
            peer.supportsBackgroundSwitch = true
            peer.switchBlockedReason = "locked"
            peer.batch(ready("sleep", """"type":"computer.sleep","ms":50000"""))
            val visible = CompletableDeferred<Unit>()
            peer.onAwaitVisibleScreen = {
                visible.await()
                peer.visibleSinceMillis = 3_000L
            }
            val run = async { agent.run("Start") {} }
            runCurrent()
            assertFalse(agent.requestDisplaySwitch(background = true))
            peer.visibleSinceMillis = null
            agent.sendFollowUp("חכה למסך")
            runCurrent()
            assertTrue(peer.sent.none { it.str("type") == "input.text.append" })
            visible.complete(Unit)
            runCurrent()
            val sentFollowUp = peer.sent.single { it.str("type") == "input.text.append" }
            assertEquals("חכה למסך", sentFollowUp.str("text"))
            peer.event("""{"type":"input.accepted","client_event_id":${sentFollowUp["event_id"]}}""")
            peer.switchBlockedReason = null
            assertTrue(agent.requestDisplaySwitch(background = true))
            runCurrent()
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, run.await().outcome)
        }

    private fun ready(
        id: String,
        command: String,
        capture: Long = 0,
    ) = """{"op":"ready","command_id":"$id","input_video_capture_ntp_ms":$capture,"command":{$command}}"""

    private class FakePeer : SkydiveSession {
        override val backend = "fixture"
        override var supportsPinch = false
        override var supportsBackgroundSwitch = false
        override var streamProblem: String? = null
        override var visibleSinceMillis: Long? = 0L
        override var frameAfterInput = true
        override var events = Channel<String>(Channel.UNLIMITED)
        override var autoReconnect = false
        var onConfirm: suspend (ActionConfirmation) -> Boolean = { false }
        val confirmations = mutableListOf<ActionConfirmation>()
        var openConfirmations = 0

        override suspend fun confirm(request: ActionConfirmation): Boolean {
            confirmations += request
            openConfirmations++
            try {
                return onConfirm(request)
            } finally {
                openConfirmations--
            }
        }

        var reconnections = 0
        val reconnectNotes = mutableListOf<String?>()
        val reconnectRefreshDisplay = mutableListOf<Boolean>()
        val displaySwitches = mutableListOf<Pair<Boolean, String>>()
        val switchNotes = mutableListOf<String?>()
        val openedApps = mutableListOf<String>()
        val localActions = mutableListOf<LocalPhoneAction>()
        var switchBlockedReason: String? = null
        var onLocalAction: (suspend (LocalPhoneAction, () -> Boolean) -> String)? = null
        var onShowInput: suspend () -> Unit = {}
        var onStream: suspend () -> Nothing = { awaitCancellation() }
        var onAwaitVisibleScreen: suspend () -> Unit = {}

        override fun canSwitchDisplay(background: Boolean): String? = switchBlockedReason

        private var interrupted = false
        var interruptedBeforeReconnect = false

        override fun interrupt() {
            interrupted = true
        }

        override fun requireFreshFrame() {
            visibleSinceMillis = null
        }

        override suspend fun awaitVisibleScreen() {
            onAwaitVisibleScreen()
        }

        override suspend fun reconnect(
            continuationNote: String?,
            refreshDisplay: Boolean,
        ): SkydiveDisplay {
            interruptedBeforeReconnect = interrupted
            interrupted = false
            reconnections++
            reconnectNotes += continuationNote
            reconnectRefreshDisplay += refreshDisplay
            events = Channel(Channel.UNLIMITED)
            return connect("")
        }

        override suspend fun switchDisplay(
            background: Boolean,
            goal: String,
            fromModel: Boolean,
            continuationNote: String?,
        ): SkydiveDisplay {
            displaySwitches += background to goal
            switchNotes += continuationNote
            events = Channel(Channel.UNLIMITED)
            return connect(if (fromModel) "" else goal)
        }

        override suspend fun openApp(
            query: String,
            current: () -> Boolean,
        ): String {
            if (!current()) throw SkydiveRejected("cancelled")
            openedApps += query
            return "WhatsApp"
        }

        override suspend fun runLocalAction(
            action: LocalPhoneAction,
            current: () -> Boolean,
        ): String {
            onLocalAction?.let { return it(action, current) }
            if (!current()) throw SkydiveRejected("cancelled")
            localActions += action
            return "ok:${action.kind}"
        }

        val sent = mutableListOf<JsonObject>()
        val inputs = mutableListOf<PortalCommand>()
        val visuals = mutableListOf<InputVisual>()
        var closed = false
        var execute: suspend () -> Unit = {}
        val drawn = mutableListOf<SkydiveInk>()
        val labels = mutableListOf<String?>()
        val replies = mutableListOf<String?>()
        val stopReasons = mutableListOf<String>()

        override suspend fun showStopReason(reason: String) {
            stopReasons += reason
        }

        override suspend fun showLabel(text: String?) {
            labels += text
        }

        override suspend fun showReply(text: String?) {
            replies += text
        }

        override suspend fun showInput(visual: InputVisual) {
            visuals += visual
            onShowInput()
        }

        override suspend fun draw(ink: SkydiveInk): String? {
            drawn += ink
            return null
        }

        fun event(json: String) = events.trySend(json).getOrThrow()

        fun batch(vararg updates: String) = event("""{"type":"computer.commands","updates":[${updates.joinToString()}]}""")

        fun receipts() = sent.flatMap { it["results"]?.jsonArray.orEmpty() }.map { it.jsonObject }

        fun statuses() = receipts().map { it.getValue("status").jsonPrimitive.content }

        override suspend fun connect(goal: String) = SkydiveDisplay(500, 1000, 1000, 2000)

        override suspend fun stream(): Nothing = onStream()

        var sendAllowed = true

        override fun send(event: String) = sendAllowed && sent.add(Json.parseToJsonElement(event).jsonObject)

        override fun moveCursor(
            x: Int,
            y: Int,
        ) = Unit

        override suspend fun perform(
            command: PortalCommand,
            current: () -> Boolean,
        ): Boolean {
            if (!current()) return false
            inputs += command
            execute()
            return true
        }

        override suspend fun close() {
            closed = true
        }
    }
}
