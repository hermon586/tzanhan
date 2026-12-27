package io.github.colonelpanic8.freefall.skydive

import io.github.colonelpanic8.freefall.auth.obj
import io.github.colonelpanic8.freefall.auth.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.UUID
import kotlin.math.abs

enum class SessionPhase {
    CONNECTING,
    LISTENING,
    ACTING,
    THINKING,
}

enum class SessionOutcome {
    COMPLETED,
    CANCELLED,
    FAILED,
    UNKNOWN,
}

data class PhoneActionStep(
    val number: Int,
    val kind: String,
    val detail: String,
    val status: String,
    val durationMs: Long = 0L,
    val backend: String = "",
)

data class SessionProgress(
    val phase: SessionPhase,
    val statusLine: String,
    val latestReply: String? = null,
    val steps: List<PhoneActionStep> = emptyList(),
    val effects: Int = 0,
)

data class SessionResult(
    val outcome: SessionOutcome,
    val summary: String,
    val effects: Int,
    val steps: List<PhoneActionStep>,
    val latestReply: String? = null,
)

/**
 * Runs one live Skydive session: stays open for spoken and typed follow-ups until the user,
 * the model (`hangup`), or the service ends it. Screen capture runs concurrently with command delivery.
 */
class SkydiveAgent(
    private val session: SkydiveSession,
    private val nanoTime: () -> Long = System::nanoTime,
    private val currentTimeMillis: () -> Long = System::currentTimeMillis,
    private val logger: (String) -> Unit = {},
) {
    private val control = Any()

    private data class Correction(
        val revision: Long,
        val text: String,
    )

    private data class DisplaySwitchRequest(
        val background: Boolean,
        val task: String,
        val fromModel: Boolean,
    )

    private val corrections = Channel<Correction>(Channel.UNLIMITED)
    private val unsentCorrections = ArrayDeque<Correction>()
    private val handoff = SessionHandoff()
    private var exchange: Job? = null

    @Volatile private var interrupted = false
    private var pendingDisplaySwitch: DisplaySwitchRequest? = null
    private var interruptedRevision = 0L
    private var execution: Job? = null
    private var consecutiveDisplayChanges = 0

    @Volatile var isStopped = false
        private set

    @Volatile var revision = 0L
        private set

    private val steps = mutableListOf<PhoneActionStep>()
    var effects = 0
        private set

    private val inputSummary get() = if (effects == 1) "1 phone input" else "$effects phone inputs"
    private val idle get() = session.microphoneProblem?.let { "Watching the screen. $it" } ?: "Listening and watching"
    private var uncertain = false
    private var uncertainReason: String? = null
    private val acknowledged = mutableMapOf<String, JsonObject>()
    private val pending = mutableMapOf<String, String>()
    private var sentRevision = 0L
    private var checking = false
    private var unsupported = 0
    private var serviceLabels = 0
    private var answers = 0
    private var drawings = 0
    private var skippedDrawings = 0
    private var latestReply: String? = null
    private var startNanos = 0L
    private var sessionStartedMillis = 0L
    private var lastInputWallMillis = 0L
    private var serverClockOffsetMillis: Long? = null
    private var lastVisibleSince: Long? = null

    /** Events read while a confirmation was open, replayed in order before reading new ones. */
    private val deferred = ArrayDeque<JsonObject>()
    private var denyDeferred = false
    private val canceledConfirmations = mutableSetOf<String>()
    private var autoReconnected = false
    private var resumeNotice: String? = null

    @Volatile private var connected = false
    private lateinit var commands: SkydiveCommands
    private lateinit var report: (SessionProgress) -> Unit

    fun sendFollowUp(text: String) {
        require(text.isNotBlank())
        synchronized(control) {
            if (isStopped) return
            revision++
            corrections.trySend(Correction(revision, text))
        }
    }

    /** The protocol has no voice turn ID. Only a fresh peer can safely accept more commands. */
    fun interruptCurrentWork() {
        val old =
            synchronized(control) {
                val job = exchange ?: return
                if (isStopped || interrupted) return
                interrupted = true
                interruptedRevision = revision
                unsentCorrections.clear()
                while (corrections.tryReceive().isSuccess) {
                    // Drop messages belonging to the interrupted conversation.
                }
                job
            }
        session.interrupt()
        old.cancel()
    }

    /** Manually switch between the main screen and private background virtual display mid-session. */
    fun requestDisplaySwitch(
        background: Boolean,
        task: String = "",
    ): Boolean {
        if (!session.supportsBackgroundSwitch) return false
        if (session.canSwitchDisplay(background) != null) return false
        val old =
            synchronized(control) {
                val job = exchange ?: return false
                if (isStopped) return false
                pendingDisplaySwitch = DisplaySwitchRequest(background, task, fromModel = false)
                job
            }
        session.interrupt()
        old.cancel()
        return true
    }

    fun cancel() {
        synchronized(control) {
            isStopped = true
            execution?.cancel()
        }
    }

    suspend fun run(
        goal: String,
        onProgress: (SessionProgress) -> Unit,
    ): SessionResult =
        supervisorScope {
            val work =
                async(start = CoroutineStart.LAZY) {
                    report = onProgress
                    startNanos = nanoTime()
                    progress(SessionPhase.CONNECTING, "Connecting to the phone screen…")
                    runExchanges(goal)
                }
            synchronized(control) {
                check(execution == null)
                execution = work
                if (isStopped) work.cancel()
            }
            try {
                work.await()
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
                when {
                    !isStopped -> failure("The Skydive connection timed out.")
                    connected -> result(SessionOutcome.COMPLETED, "Session ended after $inputSummary.")
                    else -> result(SessionOutcome.CANCELLED, "Stopped Freefall.")
                }
            } catch (_: SkydiveDisconnected) {
                disconnected()
            } catch (_: ClosedReceiveChannelException) {
                disconnected()
            } catch (error: SkydiveFailure) {
                val failed = failure(checkNotNull(error.message))
                if (connected) {
                    withContext(NonCancellable) {
                        withTimeoutOrNull(SHUTDOWN_TIMEOUT_MILLIS) { session.showStopReason(failed.summary) }
                    }
                }
                failed
            } catch (_: Exception) {
                failure("The Skydive screen connection failed. Check the network and screen control setup.")
            } finally {
                corrections.close()
                withContext(NonCancellable) {
                    withTimeoutOrNull(SHUTDOWN_TIMEOUT_MILLIS) { work.cancelAndJoin() }
                    withTimeoutOrNull(SHUTDOWN_TIMEOUT_MILLIS) { session.close() }
                }
            }
        }

    private suspend fun runExchanges(goal: String): SessionResult {
        if (goal.isNotBlank()) handoff.recordUserPrompt(goal)
        var display = session.connect(goal)
        serverClockOffsetMillis = null
        while (true) {
            commands =
                SkydiveCommands(
                    display,
                    supportsPinch = session.supportsPinch,
                    supportsBackgroundSwitch = session.supportsBackgroundSwitch,
                )
            sessionStartedMillis = currentTimeMillis()
            lastInputWallMillis = 0L
            connected = true
            var lost = false
            var displayChanged = false
            try {
                return receiveCommands()
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
                if (!interrupted && pendingDisplaySwitch == null) throw cancelled
            } catch (closed: ClosedReceiveChannelException) {
                if (!interrupted && pendingDisplaySwitch == null) throw closed
            } catch (changed: SkydiveDisplayChanged) {
                if (!interrupted && pendingDisplaySwitch == null) {
                    if (currentTimeMillis() - sessionStartedMillis >= DISPLAY_STABLE_MILLIS) {
                        consecutiveDisplayChanges = 0
                    }
                    if (++consecutiveDisplayChanges > MAX_CONSECUTIVE_DISPLAY_CHANGES) {
                        throw SkydiveFailure("The display size changed. Start a new Freefall session.")
                    }
                    displayChanged = true
                }
            } catch (disconnected: SkydiveDisconnected) {
                if (!interrupted && pendingDisplaySwitch == null) {
                    if (!canAutoReconnect()) throw disconnected
                    lost = true
                }
            } finally {
                synchronized(control) { exchange = null }
                commands.releaseModifiers()
                commands.discardDrag()
            }
            val switchRequest = synchronized(control) { pendingDisplaySwitch.also { pendingDisplaySwitch = null } }
            val unconfirmedMessage = pending.isNotEmpty()
            pending.clear()
            acknowledged.clear()
            deferred.clear()
            canceledConfirmations.clear()
            checking = false
            // After a lost transport or display resize, unsent follow-ups stay queued and nothing already sent is resent.
            sentRevision =
                if (switchRequest != null) {
                    revision
                } else if (lost || displayChanged) {
                    sentRevision
                } else {
                    interruptedRevision
                }
            if ((!displayChanged && switchRequest == null) || unconfirmedMessage) {
                latestReply = null
            }
            answers = 0
            unsupported = 0
            lastVisibleSince = null
            lastInputWallMillis = 0L
            display =
                if (switchRequest != null) {
                    consecutiveDisplayChanges = 0
                    val label =
                        if (switchRequest.background) {
                            "עובר למסך ברקע עם הקראה קולית…"
                        } else {
                            "חוזר למסך הראשי…"
                        }
                    val reason =
                        if (switchRequest.background) {
                            HandoffReason.SWITCHED_TO_VIRTUAL
                        } else {
                            HandoffReason.SWITCHED_TO_MAIN
                        }
                    val modelNote = switchRequest.task.takeIf { switchRequest.fromModel && it.isNotBlank() }
                    modelNote?.let(handoff::recordModelNote)
                    val continuation =
                        handoff.build(
                            reason = reason,
                            modelNote = modelNote,
                        )
                    if (unconfirmedMessage) {
                        resumeNotice = "המסך התחלף. ייתכן שההודעה האחרונה שלך לא התקבלה. בדוק מה בוצע לפני שתמשיך."
                    }
                    progress(SessionPhase.CONNECTING, label)
                    session.switchDisplay(
                        background = switchRequest.background,
                        goal = switchRequest.task,
                        fromModel = switchRequest.fromModel,
                        continuationNote = continuation,
                    )
                } else if (displayChanged) {
                    session.interrupt()
                    if (unconfirmedMessage) {
                        resumeNotice = "גודל המסך השתנה. ייתכן שההודעה האחרונה שלך לא התקבלה. בדוק מה בוצע לפני שתמשיך."
                    }
                    progress(SessionPhase.CONNECTING, "גודל המסך השתנה. מתחבר מחדש…")
                    session.reconnect(
                        continuationNote = handoff.build(HandoffReason.DISPLAY_CHANGED),
                        refreshDisplay = true,
                    )
                } else if (lost) {
                    consecutiveDisplayChanges = 0
                    autoReconnected = true
                    session.interrupt()
                    progress(SessionPhase.CONNECTING, "החיבור ל-Skydive נותק. מתחבר מחדש…")
                    session
                        .reconnect(
                            continuationNote = handoff.build(HandoffReason.RECONNECTED),
                            refreshDisplay = false,
                        ).also {
                            resumeNotice =
                                if (unconfirmedMessage) {
                                    "התחברתי מחדש. ייתכן שההודעה האחרונה שלך לא התקבלה. בדוק מה בוצע לפני שתמשיך."
                                } else {
                                    "התחברתי מחדש עם ההקשר האחרון. הבקשה הקודמת לא נשלחה שוב, אמור לי איך להמשיך."
                                }
                        }
                } else {
                    consecutiveDisplayChanges = 0
                    progress(SessionPhase.CONNECTING, "נעצר. מתחבר מחדש לבקשה הבאה…")
                    session.reconnect(
                        continuationNote = handoff.build(HandoffReason.INTERRUPTED),
                        refreshDisplay = false,
                    )
                }
        }
    }

    private suspend fun receiveCommands(): SessionResult =
        coroutineScope {
            val job = checkNotNull(coroutineContext[Job])
            synchronized(control) {
                interrupted = false
                exchange = job
            }
            progress(SessionPhase.LISTENING, resumeNotice ?: idle)
            resumeNotice = null
            val video =
                launch {
                    session.stream()
                    throw SkydiveFailure("Freefall stopped receiving screen frames.")
                }
            var waitVisible: kotlinx.coroutines.Deferred<Unit>? = null
            try {
                var terminal: SessionResult? = null
                while (terminal == null) {
                    currentCoroutineContext().ensureActive()
                    val next = deferred.removeFirstOrNull()
                    terminal =
                        if (next != null) {
                            receive(next, denyDeferred)
                        } else {
                            denyDeferred = false
                            val hasUnsent = synchronized(control) { unsentCorrections.isNotEmpty() }
                            if (hasUnsent && session.hasVisibleFrame) {
                                waitVisible?.cancel()
                                waitVisible = null
                                flushUnsentCorrections()
                                null
                            } else if (hasUnsent) {
                                val waiting =
                                    waitVisible ?: async { session.awaitVisibleScreen() }.also {
                                        waitVisible = it
                                        progress(SessionPhase.THINKING, "ממתין לחזרה למסך המשותף…")
                                    }
                                select {
                                    waiting.onAwait {
                                        waitVisible = null
                                        flushUnsentCorrections()
                                        null
                                    }
                                    corrections.onReceive { correction ->
                                        synchronized(control) { unsentCorrections.addLast(correction) }
                                        null
                                    }
                                    session.events.onReceive { receive(Json.parseToJsonElement(it).jsonObject) }
                                }
                            } else {
                                select {
                                    corrections.onReceive { correction ->
                                        enqueueOrSteer(correction)
                                        null
                                    }
                                    session.events.onReceive { receive(Json.parseToJsonElement(it).jsonObject) }
                                }
                            }
                        }
                }
                terminal
            } finally {
                waitVisible?.cancel()
                video.cancel()
            }
        }

    private fun enqueueOrSteer(correction: Correction) {
        if (interrupted || isStopped) return
        if (session.hasVisibleFrame) {
            steer(correction)
        } else {
            synchronized(control) { unsentCorrections.addLast(correction) }
        }
    }

    private fun flushUnsentCorrections() {
        while (session.hasVisibleFrame) {
            val next = synchronized(control) { unsentCorrections.removeFirstOrNull() } ?: break
            steer(next)
        }
    }

    private fun result(
        outcome: SessionOutcome,
        summary: String,
    ) = if (uncertain) {
        SessionResult(
            SessionOutcome.UNKNOWN,
            uncertainReason ?: "Freefall lost the result of a phone input. Check the screen before retrying.",
            effects,
            steps.toList(),
            latestReply,
        )
    } else if (outcome == SessionOutcome.COMPLETED && effects == 0 && answers == 0 && serviceLabels == 0 && drawings == 0) {
        val detail =
            session.streamProblem?.let { "$it." } ?: if (skippedDrawings > 0) "No drawings could be shown." else "No reply received."
        SessionResult(outcome, "$summary $detail", effects, steps.toList(), latestReply)
    } else {
        SessionResult(outcome, summary, effects, steps.toList(), latestReply)
    }

    /** Real transports retry once, and never after an input whose outcome is unknown. */
    private fun canAutoReconnect() = session.autoReconnect && !autoReconnected && !isStopped && !uncertain

    private fun failure(reason: String) =
        result(
            SessionOutcome.FAILED,
            if (effects > 0) "$reason Earlier inputs ($effects) may have changed the phone." else reason,
        )

    private fun disconnected(event: JsonObject? = null): SessionResult {
        val reason = event?.code("reason")
        return when {
            event == null -> failure("Skydive disconnected.")
            reason?.endsWith("_error") == true -> failure("Skydive closed the session ($reason).")
            else -> result(SessionOutcome.COMPLETED, "Skydive closed the session${reason?.let { " ($it)" }.orEmpty()} after $inputSummary.")
        }
    }

    private fun JsonObject.code(vararg keys: String): String? {
        val source = obj("error") ?: this
        return keys.firstNotNullOfOrNull { key -> source.str(key)?.takeIf { it != "error" && CODE.matches(it) } }
    }

    private fun progress(
        phase: SessionPhase,
        message: String,
    ) = report(SessionProgress(phase, message, latestReply, steps.toList(), effects))

    private fun send(
        type: String,
        pendingText: String? = null,
        fields: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ) {
        val eventId = "evt_" + UUID.randomUUID().toString().replace("-", "")
        val event =
            buildJsonObject {
                put("event_id", eventId)
                put("type", type)
                fields()
            }.toString()
        if (event.length > 16_384 && event.toByteArray().size > 65536) {
            throw SkydiveFailure("The Skydive message exceeded its 64 KiB protocol limit.")
        }
        if (type == "input.text.append") pending[eventId] = pendingText.orEmpty()
        if (!session.send(event)) throw SkydiveDisconnected()
    }

    private fun steer(correction: Correction) {
        if (interrupted || isStopped) return
        commands.discardDrag()
        commands.releaseModifiers()
        // Once dequeued, even a failed send must not block the next conversation or be replayed.
        sentRevision = correction.revision
        send("input.text.append", pendingText = correction.text) {
            put("text", correction.text)
            put("source", "typed")
            put("submission_id", UUID.randomUUID().toString())
        }
        progress(SessionPhase.THINKING, "Sending your message…")
    }

    private suspend fun receive(
        event: JsonObject,
        denyInput: Boolean = false,
    ): SessionResult? {
        currentCoroutineContext().ensureActive()
        if (interrupted || isStopped) return null
        when (event.str("type")) {
            "input.accepted" -> {
                val accepted = pending.remove(event.str("client_event_id"))
                if (accepted != null) {
                    consecutiveDisplayChanges = 0
                    handoff.recordUserPrompt(accepted)
                    if (pending.isEmpty()) {
                        progress(SessionPhase.THINKING, "Message received")
                    }
                }
            }

            "computer.safety.started" -> {
                checking = true
                progress(SessionPhase.THINKING, "Checking the action…")
            }

            "computer.safety.finished" -> {
                if (event.str("outcome") == "blocked") {
                    val reason = "Freefall stopped. OpenAI blocked an action."
                    session.showStopReason(reason)
                    return failure(reason)
                }
                checking = false
            }

            "computer.commands" -> {
                val updates = event["updates"] as? JsonArray ?: return failure("Skydive sent an invalid command batch.")
                return batch(updates, denyInput)
            }

            "annotations.clear" -> {
                session.draw(commands.clearInk().ink)
            }

            "computer.label.updated" -> {
                val text = event.displayText() ?: event.obj("label")?.displayText()
                if (text != null) serviceLabels++
                if (session.overlayProblem == null) session.showLabel(text)
                if (answers == 0 && text != null) {
                    latestReply = text
                    handoff.recordAssistantReply(text)
                    session.showReply(text)
                }
                spoken(text)
            }

            CONFIRM_CANCEL -> {
                event.confirmCancelTarget()?.let { canceledConfirmations += it }
            }

            "error" -> {
                val code = event.code("code", "type", "reason")
                return failure("Skydive reported a session error${code?.let { " ($it)" }.orEmpty()}.")
            }

            "session.closed" -> {
                return disconnected(event)
            }
        }
        return null
    }

    private suspend fun batch(
        updates: JsonArray,
        denyInput: Boolean,
    ): SessionResult? {
        val results = mutableListOf<JsonObject>()
        var terminal: SessionResult? = null
        val precedingInputWall = lastInputWallMillis
        val previousEffects = effects
        val fresh = session.frameAfterInput
        var broken = false
        var denied = denyInput
        var approvedVisibility: Long? = null
        var originalVisibility: Long? = null
        val cancels =
            updates.mapIndexedNotNull { index, update ->
                val command = (update as? JsonObject)?.takeIf { it.str("op") == "ready" }?.obj("command")
                if (command != null && command.str("type") == CONFIRM_CANCEL) index to command.confirmCancelTarget() else null
            }
        for ((index, update) in updates.withIndex()) {
            currentCoroutineContext().ensureActive()
            val item = update.jsonObject
            if (item.str("op") != "ready") continue
            val id = item.str("command_id")?.takeIf(String::isNotBlank) ?: return failure("Skydive sent a command without an ID.")
            val previous = acknowledged[id]
            if (previous != null) {
                results += previous
                if (previous.str("status") != "succeeded") broken = true
                continue
            }
            val command = item.obj("command") ?: return failure("Skydive sent a command without a body.")
            val capture = (item["input_video_capture_ntp_ms"] as? JsonPrimitive)?.longOrNull ?: 0L
            val visibleSince = session.visibleSinceMillis
            if (lastVisibleSince != visibleSince) {
                commands.discardDrag()
                lastVisibleSince = visibleSince
            }
            val floorNtp =
                if (visibleSince == null) {
                    null
                } else {
                    if (capture > 0L && serverClockOffsetMillis == null && effects == 0 && precedingInputWall == 0L) {
                        val sampleOffset = capture - (currentTimeMillis() + NTP_EPOCH_MILLIS)
                        if (abs(sampleOffset) > LARGE_CLOCK_SKEW_MILLIS) {
                            serverClockOffsetMillis = sampleOffset
                        }
                    }
                    val offset = serverClockOffsetMillis ?: 0L
                    val inputFloor = if (precedingInputWall > 0L) precedingInputWall + NTP_EPOCH_MILLIS + offset else 0L
                    // Only this approved batch may reuse the pre-dialog timestamp, on the verified screen.
                    val since = originalVisibility?.takeIf { visibleSince == approvedVisibility } ?: visibleSince
                    val visibleFloor = if (since > sessionStartedMillis) since + NTP_EPOCH_MILLIS + offset else 0L
                    maxOf(inputFloor, visibleFloor)
                }
            val stale = floorNtp == null || (capture > 0L && floorNtp > 0L && capture < floorNtp)
            var output: String? = null
            var succeeded = false
            val type = command.str("type").orEmpty()
            val needsFrame = type in POINTER_COMMANDS || commands.isLocalGesture(command)
            val ready = !needsFrame || (fresh && previousEffects == effects)
            val drawing = type.isSkydiveDrawing()
            val current =
                if (denied) {
                    type in AFTER_DENIAL
                } else if (drawing) {
                    visibleSince != null || command.displayText() != null || session.overlayProblem == null
                } else {
                    !broken && ready && !stale
                }
            if (type == CONFIRM_CANCEL ||
                (current && !checking && pending.isEmpty() && sentRevision == revision && !interrupted)
            ) {
                try {
                    val action = commands.parse(command)
                    succeeded = true
                    when (action) {
                        is ScreenCommand.Draw -> {
                            deliver(action.ink)
                        }

                        is ScreenCommand.Input -> {
                            session.moveCursor(commands.x, commands.y)
                            repeat(action.count) {
                                if (succeeded) succeeded = perform(action, type)
                            }
                        }

                        is ScreenCommand.Wait -> {
                            progress(SessionPhase.ACTING, "Waiting…")
                            val correction = withTimeoutOrNull(action.millis) { corrections.receive() }
                            if (correction != null) {
                                enqueueOrSteer(correction)
                                succeeded = false
                            } else {
                                progress(SessionPhase.LISTENING, idle)
                            }
                        }

                        ScreenCommand.Move -> {
                            session.moveCursor(commands.x, commands.y)
                        }

                        ScreenCommand.Inspect -> {
                            output = "Android (${commands.x}, ${commands.y})"
                        }

                        ScreenCommand.Finished -> {
                            commands.releaseModifiers()
                            commands.discardDrag()
                        }

                        ScreenCommand.Hangup -> {
                            terminal = result(SessionOutcome.COMPLETED, "Skydive ended the session after $inputSummary.")
                        }

                        is ScreenCommand.Confirm -> {
                            val canceled = cancels.any { (at, target) -> if (target == null) at > index else target == id }
                            succeeded = !canceled && confirmAction(id, action.request)
                            if (succeeded) {
                                originalVisibility = visibleSince
                                approvedVisibility = session.visibleSinceMillis
                            }
                        }

                        is ScreenCommand.ConfirmCancel -> {
                            action.target?.takeIf { it !in acknowledged }?.let { canceledConfirmations += it }
                        }

                        is ScreenCommand.SwitchDisplay -> {
                            if (!session.supportsBackgroundSwitch) {
                                throw SkydiveRejected("background display switching is unavailable")
                            }
                            session.canSwitchDisplay(action.background)?.let { throw SkydiveRejected(it) }
                            // Sharing the main screen again is the user's call, not the model's.
                            if (!action.background && !confirmAction(id, returnToMainScreen(action.task))) {
                                denied = true
                                throw SkydiveRejected("החזרה למסך הראשי לא אושרה")
                            }
                            synchronized(control) {
                                pendingDisplaySwitch = DisplaySwitchRequest(action.background, action.task, fromModel = true)
                            }
                            handoff.recordAction(
                                if (action.background) "Switched to background display" else "Switched to main screen",
                            )
                            steps +=
                                PhoneActionStep(
                                    number = steps.size + 1,
                                    kind = if (action.background) "background" else "screen",
                                    detail = if (action.background) "מעבר למסך ברקע" else "חזרה למסך הראשי",
                                    status = "ok",
                                    backend = session.backend,
                                )
                        }

                        is ScreenCommand.OpenApp -> {
                            val rev = sentRevision
                            val activeExchange = synchronized(control) { exchange }
                            val before = nanoTime()
                            val stillCurrent = {
                                !isStopped &&
                                    !interrupted &&
                                    pendingDisplaySwitch == null &&
                                    (activeExchange?.isActive != false) &&
                                    rev == revision &&
                                    session.visibleSinceMillis != null
                            }
                            val opened = session.openApp(action.query, stillCurrent)
                            lastInputWallMillis = currentTimeMillis()
                            effects++
                            handoff.recordAction("Opened $opened")
                            steps +=
                                PhoneActionStep(
                                    number = steps.size + 1,
                                    kind = "open",
                                    detail = "פתיחת $opened",
                                    status = "ok",
                                    durationMs = (nanoTime() - before) / 1_000_000,
                                    backend = session.backend,
                                )
                        }

                        is ScreenCommand.LocalAction -> {
                            val rev = sentRevision
                            val activeExchange = synchronized(control) { exchange }
                            val before = nanoTime()
                            val stillCurrent = {
                                !isStopped &&
                                    !interrupted &&
                                    pendingDisplaySwitch == null &&
                                    (activeExchange?.isActive != false) &&
                                    rev == revision &&
                                    session.visibleSinceMillis != null
                            }
                            val summary = session.runLocalAction(action.action, stillCurrent)
                            if (action.action !is LocalPhoneAction.Remember && action.action !is LocalPhoneAction.Forget) {
                                lastInputWallMillis = currentTimeMillis()
                                effects++
                            }
                            handoff.recordAction(summary)
                            steps +=
                                PhoneActionStep(
                                    number = steps.size + 1,
                                    kind = action.action.kind,
                                    detail = summary,
                                    status = "ok",
                                    durationMs = (nanoTime() - before) / 1_000_000,
                                    backend = session.backend,
                                )
                        }
                    }
                } catch (error: SkydiveFailure) {
                    if (error is SkydiveDisconnected && canAutoReconnect()) throw error
                    succeeded = false
                    val failed = failure(checkNotNull(error.message))
                    if (connected) session.showStopReason(failed.summary)
                    terminal = failed
                } catch (error: IllegalArgumentException) {
                    succeeded = false
                    commands.discardDrag()
                    val kind = type.removePrefix("computer.").takeIf(CODE::matches) ?: "unrecognized"
                    val skipped = "Skipped $kind" + (error as? SkydiveRejected)?.let { ": ${it.reason}" }.orEmpty()
                    if (drawing) skippedDrawings++
                    steps += PhoneActionStep(steps.size + 1, kind, skipped, "unsupported")
                    if (++unsupported >= UNSUPPORTED_LIMIT) {
                        terminal = failure("Skydive sent $UNSUPPORTED_LIMIT inputs in a row that this phone cannot perform.")
                    } else if (!drawing || command.displayText() == null) {
                        progress(SessionPhase.LISTENING, skipped)
                    }
                }
                if (succeeded) unsupported = 0
            } else {
                commands.discardDrag()
                if (drawing) {
                    skippedDrawings++
                } else {
                    logger(
                        "Dropped $type stale=$stale ready=$ready fresh=$fresh broken=$broken " +
                            "checking=$checking pending=${pending.size} rev=$sentRevision/$revision " +
                            "capture=$capture floor=$floorNtp visibleSince=$visibleSince offset=$serverClockOffsetMillis",
                    )
                }
            }
            if (!succeeded) broken = true
            if (type == CONFIRM && !succeeded) denied = true
            val receipt =
                buildJsonObject {
                    put("command_id", id)
                    put("status", if (succeeded) "succeeded" else "failed")
                    put("timestamp", (nanoTime() - startNanos) / 1000)
                    if (succeeded) {
                        output?.let { put("output", it) }
                    } else {
                        put("code", "execution_failed")
                    }
                }
            acknowledged[id] = receipt
            results += receipt
            if (terminal != null || pendingDisplaySwitch != null) break
        }
        currentCoroutineContext().ensureActive()
        // A close or safety block already read takes precedence over sending receipts on a dying channel.
        deferred.lastOrNull()?.takeIf { it.endsSession() }?.let { return receive(it) }
        if (results.isNotEmpty()) {
            send("computer.command.results") {
                put("results", JsonArray(results))
                put("held_modifiers", JsonArray(commands.heldModifiers.map(::JsonPrimitive)))
            }
        }
        if (pendingDisplaySwitch != null && terminal == null) {
            val activeExchange = synchronized(control) { exchange }
            session.interrupt()
            activeExchange?.cancel()
            currentCoroutineContext().ensureActive()
        }
        return terminal
    }

    /**
     * Waits for the user's answer while still reading the session, so a matching cancel, a follow-up,
     * a safety block, or a closed session ends the prompt. Read events are replayed afterwards.
     */
    private suspend fun confirmAction(
        commandId: String,
        request: ActionConfirmation,
    ): Boolean {
        if (canceledConfirmations.remove(commandId)) return false
        commands.releaseModifiers()
        commands.discardDrag()
        progress(SessionPhase.THINKING, "ממתין לאישור שלך")
        var correction: Correction? = null
        val approved =
            coroutineScope {
                val answer =
                    async {
                        try {
                            withTimeoutOrNull(CONFIRM_TIMEOUT_MILLIS) { session.confirm(request) } == true
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            false // A prompt that cannot be shown is a denial.
                        }
                    }
                try {
                    var decision: Boolean? = null
                    while (decision == null) {
                        decision =
                            select<Boolean?> {
                                answer.onAwait { it }
                                corrections.onReceive {
                                    correction = it
                                    false
                                }
                                session.events.onReceive { raw ->
                                    val event = Json.parseToJsonElement(raw).jsonObject
                                    deferred.addLast(event)
                                    if (endsConfirmation(event, commandId)) false else null
                                }
                            }
                    }
                    checkNotNull(decision)
                } finally {
                    answer.cancel()
                }
            }
        // Pipelined inputs sent before the decision cannot be a reaction to a refusal.
        if (!approved || checking) denyDeferred = true
        correction?.let(::enqueueOrSteer)
        if (!approved && correction == null) progress(SessionPhase.LISTENING, "הפעולה לא אושרה")
        return approved && !checking
    }

    private fun JsonObject.endsSession(): Boolean =
        when (str("type")) {
            "session.closed", "error" -> true
            "computer.safety.finished" -> str("outcome") == "blocked"
            else -> false
        }

    private fun endsConfirmation(
        event: JsonObject,
        commandId: String,
    ): Boolean =
        when (event.str("type")) {
            "computer.safety.started", "computer.safety.finished" -> {
                checking = event.str("type") == "computer.safety.started"
                event.endsSession()
            }

            CONFIRM_CANCEL -> {
                cancels(event, commandId)
            }

            "computer.commands" -> {
                (event["updates"] as? JsonArray).orEmpty().any { update ->
                    val command = (update as? JsonObject)?.takeIf { it.str("op") == "ready" }?.obj("command")
                    command != null && command.str("type") == CONFIRM_CANCEL && cancels(command, commandId)
                }
            }

            else -> {
                event.endsSession()
            }
        }

    /** Untargeted cancels hit the open prompt; other targets are remembered for later prompts. */
    private fun cancels(
        command: JsonObject,
        commandId: String,
    ): Boolean {
        val target = command.confirmCancelTarget() ?: return true
        if (target == commandId) return true
        canceledConfirmations += target
        return false
    }

    private fun returnToMainScreen(task: String) =
        ActionConfirmation(
            title = "לחזור למסך הראשי?",
            returnsToMainScreen = true,
            detail =
                "Skydive ביקש לעבור מהמסך הפרטי ברקע למסך הראשי. באישור הוא יראה וישלוט במסך הראשי שלך." +
                    task
                        .trim()
                        .takeIf(String::isNotEmpty)
                        ?.let { "\nהמשימה: $it" }
                        .orEmpty(),
        )

    private suspend fun deliver(ink: SkydiveInk) {
        val mark = ink as? SkydiveInk.Mark
        mark?.label?.let {
            answers++
            consecutiveDisplayChanges = 0
            latestReply = it
            handoff.recordAssistantReply(it)
            session.showReply(it)
            spoken(it)
        }
        if (mark != null) {
            session.overlayProblem?.let {
                if (mark.label != null) return
                throw SkydiveRejected(it)
            }
        }
        session.draw(ink)?.let { throw SkydiveRejected(it) }
        if (mark != null) drawings++
    }

    private suspend fun perform(
        action: ScreenCommand.Input,
        type: String,
    ): Boolean {
        currentCoroutineContext().ensureActive()
        val rev = sentRevision
        progress(SessionPhase.ACTING, action.detail)
        val before = nanoTime()
        var status = "outcome_unknown"
        var gestureInterrupted = false
        try {
            fun current() = !isStopped && !interrupted && rev == revision && session.visibleSinceMillis != null
            if (!current()) {
                status = "not_dispatched"
                return false
            }
            action.visual?.let { session.showInput(it) }
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                if (!current()) {
                    status = "not_dispatched"
                    return@withContext
                }
                uncertain = true
                uncertainReason = null
                val sent =
                    try {
                        session.perform(action.command, ::current)
                    } catch (_: GestureInterrupted) {
                        gestureInterrupted = true
                        false
                    }
                uncertain = false
                if (gestureInterrupted) {
                    // The cancelled gesture may have partly landed. Later input needs a frame from after it.
                    lastInputWallMillis = currentTimeMillis()
                    effects++
                    status = "interrupted"
                    return@withContext
                }
                if (!sent) {
                    status = "not_dispatched"
                    logger("Input $type not dispatched (visibleSince=${session.visibleSinceMillis})")
                    return@withContext
                }
                lastInputWallMillis = currentTimeMillis()
                effects++
                consecutiveDisplayChanges = 0
                status = "ok"
                handoff.recordAction(action.detail)
            }
            if (gestureInterrupted) {
                commands.discardDrag()
                commands.releaseModifiers()
                progress(SessionPhase.ACTING, "המחווה נקטעה. ממתין למסך עדכני…")
                delay(GESTURE_INTERRUPT_PAUSE_MILLIS)
                session.requireFreshFrame()
                lastInputWallMillis = currentTimeMillis()
            }
            return status == "ok"
        } catch (error: SkydiveFailure) {
            uncertain = error.inputUncertain
            uncertainReason = error.message?.takeIf { error.inputUncertain && it.isNotBlank() }
            status = if (error.inputUncertain) "outcome_unknown" else "not_dispatched"
            throw error
        } finally {
            steps +=
                PhoneActionStep(
                    number = steps.size + 1,
                    kind = action.kind ?: type.removePrefix("computer."),
                    detail = action.detail,
                    status = status,
                    durationMs = (nanoTime() - before) / 1_000_000,
                    backend = session.backend,
                )
            if (!interrupted && !isStopped) progress(SessionPhase.LISTENING, idle)
        }
    }

    private fun spoken(text: String?) {
        val line = text?.replace(WHITESPACE, " ")?.trim()?.takeIf { it.isNotEmpty() } ?: return
        progress(SessionPhase.LISTENING, if (line.length > SPOKEN_LIMIT) line.take(SPOKEN_LIMIT - 1) + "…" else line)
    }

    private companion object {
        const val NTP_EPOCH_MILLIS = 2_208_988_800_000L
        const val LARGE_CLOCK_SKEW_MILLIS = 30_000L
        const val UNSUPPORTED_LIMIT = 20
        const val SPOKEN_LIMIT = 160
        const val SHUTDOWN_TIMEOUT_MILLIS = 3_000L
        const val CONFIRM_TIMEOUT_MILLIS = 60_000L
        const val GESTURE_INTERRUPT_PAUSE_MILLIS = 500L
        const val MAX_CONSECUTIVE_DISPLAY_CHANGES = 5
        const val DISPLAY_STABLE_MILLIS = 5_000L
        val AFTER_DENIAL = setOf(CONFIRM_CANCEL, "computer.stop", "computer.hangup")
        val POINTER_COMMANDS = setOf("computer.click", "computer.scroll", "computer.drag", "computer.release")
        val CODE = Regex("[A-Za-z0-9_.:-]{1,64}")
        val WHITESPACE = Regex("\\s+")
    }
}
