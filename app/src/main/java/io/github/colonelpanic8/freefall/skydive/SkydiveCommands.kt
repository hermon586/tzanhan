package io.github.colonelpanic8.freefall.skydive

import io.github.colonelpanic8.freefall.auth.obj
import io.github.colonelpanic8.freefall.auth.str
import io.github.colonelpanic8.freefall.control.PortalCommand
import io.github.colonelpanic8.freefall.control.ScreenPoint
import io.github.colonelpanic8.freefall.control.ScreenPrimitives
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal sealed interface ScreenCommand {
    data class Draw(
        val ink: SkydiveInk,
    ) : ScreenCommand

    data class Input(
        val command: PortalCommand,
        val detail: String,
        val count: Int = 1,
        val visual: InputVisual? = null,
        val kind: String? = null,
    ) : ScreenCommand

    data class Wait(
        val millis: Long,
    ) : ScreenCommand

    data object Move : ScreenCommand

    /** The model has finished acting on a request. The session stays open. */
    data object Finished : ScreenCommand

    data object Hangup : ScreenCommand

    data object Inspect : ScreenCommand

    data class SwitchDisplay(
        val background: Boolean,
        val task: String = "",
    ) : ScreenCommand

    data class OpenApp(
        val query: String,
    ) : ScreenCommand

    data class LocalAction(
        val action: LocalPhoneAction,
    ) : ScreenCommand

    data class Confirm(
        val request: ActionConfirmation,
    ) : ScreenCommand

    /** A null target cancels every confirmation that came before it. */
    data class ConfirmCancel(
        val target: String?,
    ) : ScreenCommand
}

internal const val CONFIRM = "computer.confirm"
internal const val CONFIRM_CANCEL = "computer.confirm.cancel"

internal fun JsonObject.confirmCancelTarget(): String? =
    listOf("target_command_id", "confirm_id", "command_id")
        .firstNotNullOfOrNull { str(it) }
        ?.trim()
        ?.takeIf(String::isNotEmpty)

internal fun JsonObject.actionConfirmation(): ActionConfirmation {
    val whitespace = Regex("\\s+")

    fun line(text: String) = text.trim().replace(whitespace, " ")
    val title =
        listOf("title", "prompt", "text", "message", "description", "action")
            .firstNotNullOfOrNull { key -> str(key)?.let(::line)?.takeIf(String::isNotEmpty) }
    val detail =
        listOf("description", "message", "body", "detail", "reason", "text", "action")
            .firstNotNullOfOrNull { key ->
                str(key)
                    ?.lines()
                    ?.map(::line)
                    ?.filter(String::isNotEmpty)
                    ?.joinToString("\n")
                    ?.takeIf { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }
            }
    if (title == null && detail == null) throw SkydiveRejected("בקשת אישור ללא פרטי פעולה")
    return ActionConfirmation(title ?: "נדרש אישור לפעולה", detail)
}

sealed interface LocalPhoneAction {
    val kind: String

    data class Navigate(
        val destination: String,
    ) : LocalPhoneAction {
        override val kind = "navigate"
    }

    data class WhatsApp(
        val recipient: String,
        val message: String,
    ) : LocalPhoneAction {
        override val kind = "whatsapp"
    }

    data class Call(
        val recipient: String,
    ) : LocalPhoneAction {
        override val kind = "call"
    }

    data class Timer(
        val seconds: Int,
        val label: String,
    ) : LocalPhoneAction {
        override val kind = "timer"
    }

    data class Alarm(
        val hour: Int,
        val minute: Int,
        val label: String,
    ) : LocalPhoneAction {
        override val kind = "alarm"
    }

    data class Torch(
        val enabled: Boolean,
    ) : LocalPhoneAction {
        override val kind = "torch"
    }

    data class Volume(
        val setting: String,
    ) : LocalPhoneAction {
        override val kind = "volume"
    }

    data class Remember(
        val key: String,
        val value: String,
    ) : LocalPhoneAction {
        override val kind = "remember"
    }

    data class Forget(
        val key: String,
    ) : LocalPhoneAction {
        override val kind = "forget"
    }
}

/**
 * Translate desktop Skydive commands in transmitted video pixels into Android screen primitives.
 * An [IllegalArgumentException] rejects one command and leaves the session running.
 */
internal class SkydiveCommands(
    private val display: SkydiveDisplay,
    private val supportsPinch: Boolean = false,
    private val supportsBackgroundSwitch: Boolean = false,
) {
    private val ink = SkydiveInkDecoder(display)
    private var cursor = ScreenPoint(display.width / 2, display.height / 2)
    private var dragStart: ScreenPoint? = null
    private val held = linkedSetOf<String>()

    fun releaseModifiers() = held.clear()

    val x get() = cursor.x
    val y get() = cursor.y

    val heldModifiers: List<String> get() = held.toList()

    fun discardDrag() {
        dragStart = null
    }

    fun isLocalGesture(command: JsonObject): Boolean {
        if ((!supportsPinch && !supportsBackgroundSwitch) || command.str("type") != "computer.text") return false
        val value = command.str("text") ?: return false
        if (!isLocalActionRequest(value)) return false
        val verb =
            value
                .trim()
                .drop(3)
                .trim()
                .substringBefore(' ')
                .lowercase()
        return verb !in DISPLAY_SWITCH_VERBS
    }

    fun parse(command: JsonObject): ScreenCommand =
        with(command) {
            val type = str("type")
            if (type.isSkydiveDrawing()) {
                return if (type?.endsWith(".clear") == true) clearInk() else ScreenCommand.Draw(ink.decode(this))
            }
            if ("modifiers" in this) require((this["modifiers"] as? JsonArray)?.isEmpty() == true)
            if (held.isNotEmpty() && type in CHORDED) throw SkydiveRejected("a modifier key is held")
            when (type) {
                "computer.move" -> {
                    require("x" in this || "y" in this)
                    cursor = point(this, cursor)
                    ScreenCommand.Move
                }

                "computer.click" -> {
                    cursor = optionalPoint(this, cursor)
                    val count = (this["count"] ?: this["clicks"])?.let { (it as? JsonPrimitive)?.intOrNull ?: invalid() } ?: 1
                    val button = if ("button" in this) str("button") ?: invalid() else "left"
                    if (held.isNotEmpty()) throw SkydiveRejected("a modifier key is held")
                    val point = screen(cursor)
                    when (button) {
                        "left" -> {
                            require(count in 1..3)
                            ScreenCommand.Input(
                                ScreenPrimitives.tap(point),
                                "Tap (${point.x}, ${point.y})",
                                count,
                                visual = InputVisual.Tap(point),
                            )
                        }

                        "right" -> {
                            require(count == 1)
                            ScreenCommand.Input(
                                ScreenPrimitives.swipe(point, point, ScreenPrimitives.LONG_PRESS_MS),
                                "Long press",
                                visual = InputVisual.Tap(point, longPress = true),
                            )
                        }

                        else -> {
                            invalid()
                        }
                    }
                }

                "computer.drag" -> {
                    require("button" !in this || str("button") == "left")
                    val start = if ("from" in this) explicitPoint(obj("from") ?: invalid(), cursor) else cursor
                    if ("to" !in this && "x" !in this && "y" !in this) {
                        screen(start)
                        dragStart = start
                        cursor = start
                        ScreenCommand.Move
                    } else {
                        discardDrag()
                        val end = explicitPoint(if ("to" in this) obj("to") ?: invalid() else this, start)
                        drag(start, end)
                    }
                }

                "computer.hold" -> {
                    val key = (str("key") ?: str("button") ?: invalid()).lowercase()
                    require(key.isNotBlank() && key !in OTHER_BUTTONS)
                    if (key == "left") {
                        screen(cursor)
                        dragStart = cursor
                    } else {
                        held += key
                    }
                    ScreenCommand.Move
                }

                "computer.release" -> {
                    val key = (str("key") ?: str("button"))?.lowercase()
                    if (key == null) held.clear() else held -= key
                    val start = dragStart?.takeIf { key == null || key == "left" } ?: return ScreenCommand.Move
                    discardDrag()
                    if (start == cursor) ScreenCommand.Move else drag(start, cursor)
                }

                "computer.scroll" -> {
                    val dx = (this["dx"] ?: this["delta_x"])?.number() ?: 0.0
                    val dy = (this["dy"] ?: this["delta_y"] ?: this["y"])?.number() ?: 0.0
                    require(dx != 0.0 || dy != 0.0)
                    val (sx, ex) = scroll(x, dx, display.width)
                    val (sy, ey) = scroll(y, dy, display.height)
                    val startPoint = screen(ScreenPoint(sx, sy))
                    val endPoint = screen(ScreenPoint(ex, ey))
                    ScreenCommand.Input(
                        ScreenPrimitives.swipe(startPoint, endPoint, 300),
                        "Scroll",
                        visual = InputVisual.Swipe(startPoint, endPoint, 300),
                    )
                }

                "computer.text" -> {
                    val value = str("text") ?: invalid()
                    if ((supportsPinch || supportsBackgroundSwitch) && isLocalActionRequest(value)) {
                        localAction(value)
                    } else {
                        text(value)
                    }
                }

                "computer.press" -> {
                    val character = str("character")
                    if (!character.isNullOrEmpty()) text(character) else key(str("key") ?: invalid())
                }

                "computer.hotkey" -> {
                    val keys = this["keys"] as? JsonArray
                    val name = str("name") ?: (keys?.singleOrNull() as? JsonPrimitive)?.content ?: invalid()
                    key(name)
                }

                "computer.sleep", "computer.wait" -> {
                    val duration = this["ms"]?.number() ?: (this["duration"] ?: this["seconds"])?.number()?.times(1000) ?: 250.0
                    require(duration >= 0.0 && duration.isFinite())
                    ScreenCommand.Wait(duration.toLong())
                }

                "computer.inspect" -> {
                    ScreenCommand.Inspect
                }

                CONFIRM_CANCEL -> {
                    ScreenCommand.ConfirmCancel(confirmCancelTarget())
                }

                "computer.stop" -> {
                    ScreenCommand.Finished
                }

                "computer.hangup" -> {
                    ScreenCommand.Hangup
                }

                CONFIRM -> {
                    ScreenCommand.Confirm(actionConfirmation())
                }

                else -> {
                    invalid()
                }
            }
        }

    private fun isLocalActionRequest(value: String): Boolean {
        val trimmed = value.trimStart()
        if (!trimmed.startsWith("@ff", ignoreCase = true)) return false
        return trimmed.length == 3 || trimmed[3].isWhitespace()
    }

    private fun localAction(raw: String): ScreenCommand {
        val rawBody = raw.trim().drop(3).trim()
        val body = rawBody.lowercase()
        val firstSpace = rawBody.indexOfFirst(Char::isWhitespace)
        val verb = if (firstSpace >= 0) rawBody.substring(0, firstSpace).lowercase() else body
        val tail = if (firstSpace >= 0) rawBody.substring(firstSpace).trim() else ""
        if (verb == "background" || verb == "virtual" || verb == "bg") {
            return ScreenCommand.SwitchDisplay(background = true, task = tail)
        }
        if (verb == "screen" || verb == "foreground" || verb == "main" || verb == "fg") {
            return ScreenCommand.SwitchDisplay(background = false, task = tail)
        }
        if (!supportsPinch) {
            throw SkydiveRejected("unsupported @ff command on this route")
        }
        if (verb == "open" || verb == "launch") {
            if (tail.isBlank()) throw SkydiveRejected("missing app name for @ff open")
            return ScreenCommand.OpenApp(query = tail)
        }
        if (verb == "navigate" || verb == "waze" || verb == "nav") {
            if (tail.isBlank()) throw SkydiveRejected("missing destination for @ff navigate")
            return ScreenCommand.LocalAction(LocalPhoneAction.Navigate(tail))
        }
        if (verb == "whatsapp" || verb == "wa") {
            if (tail.isBlank()) throw SkydiveRejected("missing contact for @ff whatsapp")
            val pipe = tail.indexOf('|')
            val recipient = if (pipe >= 0) tail.substring(0, pipe).trim() else tail.trim()
            val message = if (pipe >= 0) tail.substring(pipe + 1).trim() else ""
            if (recipient.isEmpty()) throw SkydiveRejected("missing contact for @ff whatsapp")
            return ScreenCommand.LocalAction(LocalPhoneAction.WhatsApp(recipient, message))
        }
        if (verb == "call" || verb == "dial") {
            if (tail.isBlank()) throw SkydiveRejected("missing contact for @ff call")
            return ScreenCommand.LocalAction(LocalPhoneAction.Call(tail))
        }
        if (verb == "timer") {
            return ScreenCommand.LocalAction(parseTimer(tail))
        }
        if (verb == "alarm") {
            return ScreenCommand.LocalAction(parseAlarm(tail))
        }
        if (verb == "torch" || verb == "flashlight") {
            val enabled =
                when (tail.lowercase()) {
                    "on", "1", "true" -> true
                    "off", "0", "false" -> false
                    else -> throw SkydiveRejected("use @ff torch on or @ff torch off")
                }
            return ScreenCommand.LocalAction(LocalPhoneAction.Torch(enabled))
        }
        if (verb == "volume" || verb == "vol") {
            if (tail.isBlank()) throw SkydiveRejected("missing value for @ff volume")
            return ScreenCommand.LocalAction(LocalPhoneAction.Volume(tail))
        }
        if (verb == "remember" || verb == "mem") {
            val sep = tail.indexOf('=').takeIf { it >= 0 } ?: tail.indexOf(':')
            if (sep <= 0) throw SkydiveRejected("use @ff remember key = value")
            val key = tail.substring(0, sep).trim()
            val value = tail.substring(sep + 1).trim()
            if (key.isEmpty() || value.isEmpty()) throw SkydiveRejected("use @ff remember key = value")
            return ScreenCommand.LocalAction(LocalPhoneAction.Remember(key, value))
        }
        if (verb == "forget") {
            if (tail.isBlank()) throw SkydiveRejected("missing key for @ff forget")
            return ScreenCommand.LocalAction(LocalPhoneAction.Forget(tail))
        }
        if (body == "apps") {
            return ScreenCommand.Input(
                command = ScreenPrimitives.global(ScreenPrimitives.GLOBAL_HOME),
                detail = "Open apps",
                kind = "apps",
            )
        }
        if (body == "notifications" || body == "notifs" || body == "notification" || body == "shade") {
            return ScreenCommand.Input(
                command = ScreenPrimitives.global(ScreenPrimitives.GLOBAL_NOTIFICATIONS),
                detail = "Open notifications",
                kind = "notifications",
            )
        }
        val (zoomIn, rest) =
            when {
                body == "zoom in" || body.startsWith("zoom in ") -> true to body.removePrefix("zoom in").trim()
                body == "zoom-in" || body.startsWith("zoom-in ") -> true to body.removePrefix("zoom-in").trim()
                body == "zoom out" || body.startsWith("zoom out ") -> false to body.removePrefix("zoom out").trim()
                body == "zoom-out" || body.startsWith("zoom-out ") -> false to body.removePrefix("zoom-out").trim()
                else -> throw SkydiveRejected("unknown @ff command")
            }
        val tokens =
            rest
                .replace(',', ' ')
                .replace('(', ' ')
                .replace(')', ' ')
                .split(WHITESPACE_REGEX)
                .filter { it.isNotEmpty() }
        val numbers = mutableListOf<Double>()
        var scale: PinchScale? = null
        for (token in tokens) {
            when (token) {
                "small" -> {
                    if (scale != null) throw SkydiveRejected("duplicate @ff zoom size")
                    scale = PinchScale.SMALL
                }

                "medium" -> {
                    if (scale != null) throw SkydiveRejected("duplicate @ff zoom size")
                    scale = PinchScale.MEDIUM
                }

                "large" -> {
                    if (scale != null) throw SkydiveRejected("duplicate @ff zoom size")
                    scale = PinchScale.LARGE
                }

                else -> {
                    val number = token.toDoubleOrNull()?.takeIf { it.isFinite() } ?: throw SkydiveRejected("unsupported @ff zoom argument")
                    numbers += number
                }
            }
        }
        val centerImage =
            when (numbers.size) {
                0 -> {
                    ScreenPoint(display.width / 2, display.height / 2)
                }

                2 -> {
                    val ix = numbers[0]
                    val iy = numbers[1]
                    if (ix < 0.0 || ix >= display.width || iy < 0.0 || iy >= display.height) {
                        throw SkydiveRejected("off-screen @ff zoom center")
                    }
                    ScreenPoint(
                        ix.roundToInt().coerceAtMost(display.width - 1),
                        iy.roundToInt().coerceAtMost(display.height - 1),
                    )
                }

                else -> {
                    throw SkydiveRejected("invalid @ff zoom coordinates")
                }
            }
        return pinch(zoomIn, centerImage, scale ?: PinchScale.MEDIUM)
    }

    private fun pinch(
        zoomIn: Boolean,
        centerImage: ScreenPoint,
        scale: PinchScale,
    ): ScreenCommand.Input {
        discardDrag()
        cursor = centerImage
        val rawCenter = screen(centerImage)
        val marginX = (display.screenWidth * 0.06).roundToInt().coerceAtLeast(24).coerceAtMost(display.screenWidth / 4)
        val marginY = (display.screenHeight * 0.06).roundToInt().coerceAtLeast(24).coerceAtMost(display.screenHeight / 4)
        val safeLeft = marginX
        val safeRight = (display.screenWidth - marginX).coerceAtLeast(safeLeft + 1)
        val safeTop = marginY
        val safeBottom = (display.screenHeight - marginY).coerceAtLeast(safeTop + 1)
        val safeW = (safeRight - safeLeft).toDouble()
        val safeH = (safeBottom - safeTop).toDouble()
        val base = minOf(display.screenWidth, display.screenHeight).toDouble()
        val maxDiag = hypot(safeW, safeH)
        val outerSpan = (base * scale.outerFraction).coerceAtMost(maxDiag * 0.95)
        val innerSpan = (base * INNER_SPAN_FRACTION).coerceAtMost(outerSpan * 0.5)
        val halfOuter = outerSpan / 2.0
        val halfInner = innerSpan / 2.0

        var cx = rawCenter.x.coerceIn(safeLeft, safeRight)
        var cy = rawCenter.y.coerceIn(safeTop, safeBottom)
        val availX = minOf(cx - safeLeft, safeRight - cx).toDouble()
        val availY = minOf(cy - safeTop, safeBottom - cy).toDouble()

        val (ux, uy) =
            when {
                availX >= halfOuter * SQRT_HALF && availY >= halfOuter * SQRT_HALF -> {
                    SQRT_HALF to -SQRT_HALF
                }

                hypot(availX, availY) >= halfOuter -> {
                    val len = hypot(availX, availY)
                    (availX / len) to (-availY / len)
                }

                safeH / 2.0 >= halfOuter && availX < availY -> {
                    0.0 to -1.0
                }

                safeW / 2.0 >= halfOuter && availY < availX -> {
                    1.0 to 0.0
                }

                else -> {
                    (safeW / maxDiag) to (-safeH / maxDiag)
                }
            }

        val extX = (halfOuter * abs(ux)).roundToInt()
        val extY = (halfOuter * abs(uy)).roundToInt()
        cx = if (safeLeft + extX <= safeRight - extX) cx.coerceIn(safeLeft + extX, safeRight - extX) else (safeLeft + safeRight) / 2
        cy = if (safeTop + extY <= safeBottom - extY) cy.coerceIn(safeTop + extY, safeBottom - extY) else (safeTop + safeBottom) / 2

        val innerA =
            ScreenPoint(
                (cx - halfInner * ux).roundToInt().coerceIn(safeLeft, safeRight),
                (cy - halfInner * uy).roundToInt().coerceIn(safeTop, safeBottom),
            )
        val innerB =
            ScreenPoint(
                (cx + halfInner * ux).roundToInt().coerceIn(safeLeft, safeRight),
                (cy + halfInner * uy).roundToInt().coerceIn(safeTop, safeBottom),
            )
        val outerA =
            ScreenPoint(
                (cx - halfOuter * ux).roundToInt().coerceIn(safeLeft, safeRight),
                (cy - halfOuter * uy).roundToInt().coerceIn(safeTop, safeBottom),
            )
        val outerB =
            ScreenPoint(
                (cx + halfOuter * ux).roundToInt().coerceIn(safeLeft, safeRight),
                (cy + halfOuter * uy).roundToInt().coerceIn(safeTop, safeBottom),
            )

        val startA = if (zoomIn) innerA else outerA
        val endA = if (zoomIn) outerA else innerA
        val startB = if (zoomIn) innerB else outerB
        val endB = if (zoomIn) outerB else innerB
        val label = if (zoomIn) "Zoom in" else "Zoom out"
        return ScreenCommand.Input(
            command = ScreenPrimitives.pinch(startA, endA, startB, endB, scale.durationMs),
            detail = "$label ($cx, $cy)",
            visual = InputVisual.Pinch(startA, endA, startB, endB, scale.durationMs, zoomIn),
            kind = "pinch",
        )
    }

    private fun text(value: String): ScreenCommand.Input {
        require(value.isNotEmpty())
        return ScreenCommand.Input(ScreenPrimitives.inputCommand(value, clear = false), "Type text")
    }

    fun clearInk() = ScreenCommand.Draw(ink.clear())

    private fun drag(
        start: ScreenPoint,
        end: ScreenPoint,
    ): ScreenCommand.Input {
        val startScreen = screen(start)
        val endScreen = screen(end)
        val swipe = ScreenPrimitives.swipe(startScreen, endScreen, 350)
        cursor = end
        return ScreenCommand.Input(swipe, "Drag", visual = InputVisual.Swipe(startScreen, endScreen, 350))
    }

    private fun key(name: String): ScreenCommand.Input {
        val (action, detail) =
            when (name.lowercase()) {
                "return", "enter" -> ScreenPrimitives.key(ScreenPrimitives.KEYCODE_ENTER) to "Enter"
                "escape", "esc", "back" -> ScreenPrimitives.global(ScreenPrimitives.GLOBAL_BACK) to "Back"
                "show_desktop", "home", "spotlight", "spotlight_window" -> ScreenPrimitives.global(ScreenPrimitives.GLOBAL_HOME) to "Home"
                "space" -> return text(" ")
                "delete", "backspace" -> ScreenPrimitives.key(67) to "Backspace"
                "tab" -> ScreenPrimitives.key(61) to "Tab"
                "up", "arrowup" -> ScreenPrimitives.key(19) to "Up"
                "down", "arrowdown" -> ScreenPrimitives.key(20) to "Down"
                "left", "arrowleft" -> ScreenPrimitives.key(21) to "Left"
                "right", "arrowright" -> ScreenPrimitives.key(22) to "Right"
                else -> if (name.length == 1) return text(name) else invalid()
            }
        return ScreenCommand.Input(action, detail)
    }

    private fun screen(point: ScreenPoint) =
        ScreenPoint(
            (point.x.toLong() * display.screenWidth / display.width).toInt(),
            (point.y.toLong() * display.screenHeight / display.height).toInt(),
        )

    private fun scroll(
        at: Int,
        delta: Double,
        size: Int,
    ): Pair<Int, Int> {
        if (delta == 0.0) return at to at
        val distance = abs(delta).coerceIn(size * 0.1, size * 0.65).roundToInt()
        val low = (at - distance / 2).coerceIn(size / 10, size - size / 10 - distance)
        // Negative wheel delta moves down the page, so the finger swipes up.
        return if (delta < 0) low + distance to low else low to low + distance
    }

    private fun optionalPoint(
        command: JsonObject,
        base: ScreenPoint,
    ): ScreenPoint = if ("x" in command || "y" in command) explicitPoint(command, base) else base

    private fun explicitPoint(
        command: JsonObject,
        base: ScreenPoint,
    ): ScreenPoint {
        require("x" in command && "y" in command)
        return point(command, base)
    }

    private fun point(
        command: JsonObject,
        base: ScreenPoint,
    ) = ScreenPoint(
        axis(command["x"], base.x, display.width),
        axis(command["y"], base.y, display.height),
    )

    private fun axis(
        value: JsonElement?,
        previous: Int,
        size: Int,
    ): Int {
        if (value == null) return previous
        val number =
            if (value is JsonObject) {
                require(("absolute" in value) != ("relative" in value))
                value["absolute"]?.number() ?: (previous + value.getValue("relative").number()).coerceIn(0.0, size - 1.0)
            } else {
                value.number()
            }
        require(number >= 0 && number < size)
        return number.roundToInt().coerceAtMost(size - 1)
    }

    private fun JsonElement.number(): Double = (this as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() } ?: invalid()

    private fun parseTimer(tail: String): LocalPhoneAction.Timer {
        if (tail.isBlank()) throw SkydiveRejected("use @ff timer <minutes> [label]")
        val firstSpace = tail.indexOfFirst(Char::isWhitespace)
        val rawDuration = if (firstSpace >= 0) tail.substring(0, firstSpace) else tail
        val label = if (firstSpace >= 0) tail.substring(firstSpace).trim() else ""
        val lower = rawDuration.lowercase()
        val seconds =
            when {
                lower.endsWith("s") -> lower.dropLast(1).toDoubleOrNull()?.roundToInt()
                lower.endsWith("m") -> lower.dropLast(1).toDoubleOrNull()?.let { (it * 60.0).roundToInt() }
                lower.endsWith("h") -> lower.dropLast(1).toDoubleOrNull()?.let { (it * 3600.0).roundToInt() }
                else -> lower.toDoubleOrNull()?.let { (it * 60.0).roundToInt() }
            } ?: throw SkydiveRejected("invalid timer duration: $rawDuration")
        if (seconds <= 0) throw SkydiveRejected("timer duration must be positive")
        return LocalPhoneAction.Timer(seconds, label)
    }

    private fun parseAlarm(tail: String): LocalPhoneAction.Alarm {
        if (tail.isBlank()) throw SkydiveRejected("use @ff alarm HH:MM [label]")
        val firstSpace = tail.indexOfFirst(Char::isWhitespace)
        val rawTime = if (firstSpace >= 0) tail.substring(0, firstSpace) else tail
        val label = if (firstSpace >= 0) tail.substring(firstSpace).trim() else ""
        val parts = rawTime.split(':')
        if (parts.size != 2) throw SkydiveRejected("use @ff alarm HH:MM [label]")
        val hour = parts[0].toIntOrNull()?.takeIf { it in 0..23 } ?: throw SkydiveRejected("invalid alarm hour")
        val minute = parts[1].toIntOrNull()?.takeIf { it in 0..59 } ?: throw SkydiveRejected("invalid alarm minute")
        return LocalPhoneAction.Alarm(hour, minute, label)
    }

    private fun invalid(): Nothing = throw IllegalArgumentException("Unsupported or incomplete Skydive gesture")

    private enum class PinchScale(
        val outerFraction: Double,
        val durationMs: Int,
    ) {
        SMALL(0.34, 300),
        MEDIUM(0.48, 350),
        LARGE(0.64, 400),
    }

    private companion object {
        const val INNER_SPAN_FRACTION = 0.14
        val WHITESPACE_REGEX = Regex("\\s+")
        val SQRT_HALF = sqrt(0.5)
        val OTHER_BUTTONS = setOf("right", "middle")
        val CHORDED = setOf("computer.drag", "computer.scroll", "computer.text", "computer.press", "computer.hotkey")
        val DISPLAY_SWITCH_VERBS =
            setOf(
                "background",
                "virtual",
                "bg",
                "screen",
                "foreground",
                "main",
                "fg",
                "open",
                "launch",
                "navigate",
                "waze",
                "nav",
                "whatsapp",
                "wa",
                "call",
                "dial",
                "timer",
                "alarm",
                "torch",
                "flashlight",
                "volume",
                "vol",
                "remember",
                "mem",
                "forget",
            )
    }
}
