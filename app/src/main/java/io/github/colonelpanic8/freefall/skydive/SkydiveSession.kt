package io.github.colonelpanic8.freefall.skydive

import io.github.colonelpanic8.freefall.control.PortalCommand
import io.github.colonelpanic8.freefall.control.ScreenPoint
import kotlinx.coroutines.channels.ReceiveChannel

/** One fixed mapping for a session. Rotation or folding requires a new offer and cursor. */
data class SkydiveDisplay(
    val width: Int,
    val height: Int,
    val screenWidth: Int,
    val screenHeight: Int,
) {
    init {
        require(width > 0 && height > 0 && screenWidth > 0 && screenHeight > 0)
    }
}

fun interface SkydiveSignaler {
    suspend fun answer(
        offer: String,
        goal: String,
        display: SkydiveDisplay,
        supportsPinch: Boolean,
    ): String
}

/** Brief visual cue rendered on the click-through overlay when Skydive performs a touch action. */
sealed interface InputVisual {
    data class Tap(
        val at: ScreenPoint,
        val longPress: Boolean = false,
    ) : InputVisual

    data class Swipe(
        val start: ScreenPoint,
        val end: ScreenPoint,
        val durationMs: Int,
    ) : InputVisual

    data class Pinch(
        val startA: ScreenPoint,
        val endA: ScreenPoint,
        val startB: ScreenPoint,
        val endB: ScreenPoint,
        val durationMs: Int,
        val zoomIn: Boolean,
    ) : InputVisual
}

/** One user decision about a single action Skydive is waiting to perform. */
data class ActionConfirmation(
    val title: String,
    val detail: String?,
    val returnsToMainScreen: Boolean = false,
)

/** A live Skydive screen session. */
interface SkydiveSession {
    val backend: String
    val events: ReceiveChannel<String>

    /** Whether the active control route supports local @ff pinch-to-zoom gestures. */
    val supportsPinch: Boolean get() = false

    /** Whether this session can dynamically switch between main screen and background virtual display. */
    val supportsBackgroundSwitch: Boolean get() = false

    /** Why the user cannot be heard, or null while the microphone is streaming. */
    val microphoneProblem: String? get() = "This session has no microphone."

    /** A locally observed problem delivering the screen or microphone to the service. */
    val streamProblem: String? get() = null

    /** Null pauses commands until the target app is visible and has supplied a frame. */
    val visibleSinceMillis: Long? get() = 0L

    /** Text can still be delivered in Freefall when the overlay is unavailable. */
    val overlayProblem: String? get() = "Freefall is open".takeIf { visibleSinceMillis == null }

    /** Service status labels are independent of positioned ink. */
    suspend fun showLabel(text: String?) {}

    /** Latest full reply text for the overlay HUD pill peek card. */
    suspend fun showReply(text: String?) {}

    /** Brief local notice shown over the target app when a session stops unexpectedly. */
    suspend fun showStopReason(reason: String) {}

    /** Optional visual touch feedback on the click-through layer. */
    suspend fun showInput(visual: InputVisual) {}

    /** A pointer action needs an image captured after the previous input was delivered. */
    val frameAfterInput: Boolean get() = true

    /** Suspend input eligibility until a new capture starts after the interruption. */
    fun requireFreshFrame()

    /** True once the active screen is visible and has delivered a fresh frame (independent of touch cooldown). */
    val hasVisibleFrame: Boolean get() = visibleSinceMillis != null

    /** Suspend until the active screen is visible and has delivered a fresh frame. */
    suspend fun awaitVisibleScreen() {}

    /** Returns why nothing was drawn, or null once the mark is on screen. */
    suspend fun draw(ink: SkydiveInk): String? = "Drawing is unavailable."

    suspend fun connect(goal: String): SkydiveDisplay

    fun interrupt()

    /** Discard the previous command channel and negotiate a fresh connection, optionally carrying handoff context or refreshed display dimensions. */
    suspend fun reconnect(
        continuationNote: String? = null,
        refreshDisplay: Boolean = false,
    ): SkydiveDisplay

    /** Whether a lost transport may be replaced once with [reconnect]. Only real transports opt in. */
    val autoReconnect: Boolean get() = false

    /** Ask the user about one action. Must stay cancellable; anything but an explicit approval is false. */
    suspend fun confirm(request: ActionConfirmation): Boolean = false

    /** Non-null reason why switching displays cannot proceed right now, checked before tearing down the active peer. */
    fun canSwitchDisplay(background: Boolean): String? = null

    /** Switch between the user's main screen (background=false) and a private background virtual display with TTS (background=true). */
    suspend fun switchDisplay(
        background: Boolean,
        goal: String = "",
        fromModel: Boolean = false,
        continuationNote: String? = null,
    ): SkydiveDisplay = throw SkydiveRejected("switching displays is unavailable on this device")

    /** Launch an installed app directly on the active display, returning its label. */
    suspend fun openApp(
        query: String,
        current: () -> Boolean = { true },
    ): String = throw SkydiveRejected("direct app launch is unavailable")

    /** Execute a fast local Android shortcut or on-device memory operation. */
    suspend fun runLocalAction(
        action: LocalPhoneAction,
        current: () -> Boolean = { true },
    ): String = throw SkydiveRejected("local shortcut unavailable")

    suspend fun stream()

    fun send(event: String): Boolean

    fun moveCursor(
        x: Int,
        y: Int,
    )

    suspend fun perform(
        command: PortalCommand,
        current: () -> Boolean = { true },
    ): Boolean

    suspend fun close()
}

open class SkydiveFailure(
    message: String,
    val inputUncertain: Boolean = false,
) : Exception(message)

class SkydiveRejected(
    val reason: String,
) : IllegalArgumentException(reason)

class SkydiveDisconnected : SkydiveFailure("Skydive disconnected before reporting a result.")

class SkydiveDisplayChanged : SkydiveFailure("The display size changed.")
