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
    fun `post input frame needs both a newer sequence and a newer producer timestamp`() {
        assertTrue(FrameStamp(1, 50, 0, 0).fresh)
        assertFalse(FrameStamp(8, 120, 8, 100).fresh)
        assertFalse(FrameStamp(9, 90, 8, 100).fresh)
        assertFalse(FrameStamp(9, 100, 8, 100).fresh)
        assertTrue(FrameStamp(9, 101, 8, 100).fresh)
    }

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
    fun `separate taps without capture timestamps need a post-input frame`() =
        runTest {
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
    fun `pre-dispatch Shizuku failure stops session with exact reason and stop notice`() =
        runTest {
            peer.execute = { throw SkydiveFailure(ShizukuControlHost.SERVER_STOPPED, inputUncertain = false) }
            peer.batch(tap)
            val result = agent.run("Tap once") {}
            assertEquals(SessionOutcome.FAILED, result.outcome)
            assertEquals(ShizukuControlHost.SERVER_STOPPED, result.summary)
            assertEquals(listOf(ShizukuControlHost.SERVER_STOPPED), peer.stopReasons)
            assertEquals("not_dispatched", result.steps.single().status)
        }

    @Test
    fun `uncertain Shizuku failure preserves diagnosis instead of generic unknown text`() =
        runTest {
            peer.execute = {
                throw SkydiveFailure(ShizukuControlHost.HELPER_STOPPED_DURING_INPUT, inputUncertain = true)
            }
            peer.batch(tap)
            val result = agent.run("Tap once") {}
            assertEquals(SessionOutcome.UNKNOWN, result.outcome)
            assertEquals(ShizukuControlHost.HELPER_STOPPED_DURING_INPUT, result.summary)
            assertEquals(listOf(ShizukuControlHost.HELPER_STOPPED_DURING_INPUT), peer.stopReasons)
            assertEquals("outcome_unknown", result.steps.single().status)
        }

    @Test
    fun `stream failure after connecting displays stop notice with exact reason`() =
        runTest {
            peer.onStream = { throw SkydiveFailure(ShizukuControlHost.SERVER_STOPPED) }
            val result = agent.run("Watch screen") {}
            assertEquals(SessionOutcome.FAILED, result.outcome)
            assertEquals(ShizukuControlHost.SERVER_STOPPED, result.summary)
            assertEquals(listOf(ShizukuControlHost.SERVER_STOPPED), peer.stopReasons)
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
    fun `pre-session backgroundSince and phone clock skew do not reject clicks`() =
        runTest {
            var now = 200_000L
            val logs = mutableListOf<String>()
            val skewedPeer = FakePeer().apply { visibleSinceMillis = 190_000L }
            val skewedAgent = SkydiveAgent(skewedPeer, currentTimeMillis = { now }, logger = logs::add)
            val ntpEpoch = 2_208_988_800_000L
            val serverSkew = -90_000L

            // First tap arrives with server capture NTP 90s behind phone wall clock (older than visibleSince).
            skewedPeer.batch(ready("t1", """"type":"computer.click","button":"left"""", now + ntpEpoch + serverSkew))
            // Advance 500ms; frame captured BEFORE t1 (at now - 200ms) is still rejected as stale.
            now += 500L
            skewedPeer.batch(ready("stale", """"type":"computer.click","button":"left"""", now - 700L + ntpEpoch + serverSkew))
            // Frame captured AFTER t1 (at now) succeeds.
            skewedPeer.batch(ready("t2", """"type":"computer.click","button":"left"""", now + ntpEpoch + serverSkew))
            skewedPeer.batch(done)

            val result = skewedAgent.run("Open WhatsApp") {}
            assertEquals(SessionOutcome.COMPLETED, result.outcome)
            assertEquals(listOf("succeeded", "failed", "succeeded", "succeeded"), skewedPeer.statuses())
            assertEquals(2, skewedAgent.effects)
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
    fun `model @ff background command switches display mid-session and continues on the new peer`() =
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
        }

    @Test
    fun `model @ff background command is rejected when background switching is unsupported`() =
        runTest {
            peer.supportsPinch = true
            peer.supportsBackgroundSwitch = false
            peer.batch(ready("sw", """"type":"computer.text","text":"@ff background""""))
            peer.batch(done)
            val ended = agent.run("Start") {}
            assertEquals(SessionOutcome.COMPLETED, ended.outcome)
            assertTrue(peer.displaySwitches.isEmpty())
            assertEquals(listOf("failed", "succeeded"), peer.statuses())
        }

    @Test
    fun `model @ff open launches app directly and manual display switch reopens on target display`() =
        runTest {
            peer.supportsPinch = true
            peer.supportsBackgroundSwitch = true
            peer.batch(ready("open-wa", """"type":"computer.text","text":"@ff open ווצאפ""""))
            val result = async { agent.run("Start") {} }
            runCurrent()
            assertEquals(listOf("ווצאפ"), peer.openedApps)
            agent.requestDisplaySwitch(background = true)
            runCurrent()
            assertEquals(listOf(true to ""), peer.displaySwitches)
            peer.batch(done)
            val ended = result.await()
            assertEquals(SessionOutcome.COMPLETED, ended.outcome)
            assertEquals(1, ended.effects)
        }

    @Test
    fun `local @ff superpowers and remember execute cleanly and report output`() =
        runTest {
            peer.supportsPinch = true
            peer.batch(
                ready("wa", """"type":"computer.text","text":"@ff whatsapp דני | יצאתי""""),
                ready("mem", """"type":"computer.text","text":"@ff remember חניה = B14""""),
            )
            peer.batch(done)
            val ended = agent.run("Send WhatsApp and remember parking") {}
            assertEquals(SessionOutcome.COMPLETED, ended.outcome)
            assertEquals(
                listOf(
                    LocalPhoneAction.WhatsApp("דני", "יצאתי"),
                    LocalPhoneAction.Remember("חניה", "B14"),
                ),
                peer.localActions,
            )
            assertEquals(1, ended.effects)
            assertEquals(listOf("succeeded", "succeeded", "succeeded"), peer.statuses())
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
    fun `calibrated 90s clock skew is preserved across display switches`() =
        runTest {
            var now = 200_000L
            val skewedPeer =
                FakePeer().apply {
                    supportsPinch = true
                    supportsBackgroundSwitch = true
                    visibleSinceMillis = 190_000L
                }
            val skewedAgent = SkydiveAgent(skewedPeer, currentTimeMillis = { now })
            val ntpEpoch = 2_208_988_800_000L
            val serverSkew = -90_000L

            val runJob = async { skewedAgent.run("Tap then switch") {} }
            runCurrent()
            skewedPeer.batch(ready("t1", """"type":"computer.click","button":"left"""", now + ntpEpoch + serverSkew))
            runCurrent()
            now += 500L
            skewedPeer.batch(ready("sw", """"type":"computer.text","text":"@ff background""""))
            runCurrent()
            now += 500L
            skewedPeer.visibleSinceMillis = now - 100L
            // Click after display switch must still use calibrated -90s skew instead of getting blocked.
            skewedPeer.batch(ready("t2", """"type":"computer.click","button":"left"""", now + ntpEpoch + serverSkew))
            skewedPeer.batch(done)

            val result = runJob.await()
            assertEquals(SessionOutcome.COMPLETED, result.outcome)
            assertEquals(listOf("succeeded", "succeeded", "succeeded", "succeeded"), skewedPeer.statuses())
            assertEquals(2, skewedAgent.effects)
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
        var reconnections = 0
        val displaySwitches = mutableListOf<Pair<Boolean, String>>()
        val openedApps = mutableListOf<String>()
        val localActions = mutableListOf<LocalPhoneAction>()
        var switchBlockedReason: String? = null
        var onLocalAction: (suspend (LocalPhoneAction, () -> Boolean) -> String)? = null
        var onShowInput: suspend () -> Unit = {}
        var onStream: suspend () -> Nothing = { awaitCancellation() }

        override fun canSwitchDisplay(background: Boolean): String? = switchBlockedReason

        override fun interrupt() = Unit

        override suspend fun reconnect(): SkydiveDisplay {
            reconnections++
            events = Channel(Channel.UNLIMITED)
            return connect("")
        }

        override suspend fun switchDisplay(
            background: Boolean,
            goal: String,
            fromModel: Boolean,
        ): SkydiveDisplay {
            displaySwitches += background to goal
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

        fun statuses() =
            sent.flatMap { it["results"]?.jsonArray.orEmpty() }.map {
                it.jsonObject
                    .getValue("status")
                    .jsonPrimitive.content
            }

        override suspend fun connect(goal: String) = SkydiveDisplay(500, 1000, 1000, 2000)

        override suspend fun stream(): Nothing = onStream()

        override fun send(event: String) = sent.add(Json.parseToJsonElement(event).jsonObject)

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
