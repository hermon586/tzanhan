package io.github.colonelpanic8.freefall.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import io.github.colonelpanic8.freefall.FreefallApplication
import io.github.colonelpanic8.freefall.skydive.GestureInterrupted
import io.github.colonelpanic8.freefall.skydive.ScreenFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.io.encoding.Base64

internal object AccessibilityTextLogic {
    fun decodeBase64Text(encoded: String): String = if (encoded.isEmpty()) "" else Base64.decode(encoded).decodeToString()

    fun mergeText(
        existing: String,
        incoming: String,
        clear: Boolean,
        selectionStart: Int = -1,
        selectionEnd: Int = -1,
    ): String = mergeTextWithCursor(existing, incoming, clear, selectionStart, selectionEnd).first

    fun mergeTextWithCursor(
        existing: String,
        incoming: String,
        clear: Boolean,
        selectionStart: Int = -1,
        selectionEnd: Int = -1,
    ): Pair<String, Int> {
        if (clear || existing.isEmpty()) return incoming to incoming.length
        if (incoming.isEmpty()) return existing to existing.length
        if (selectionStart in 0..existing.length && selectionEnd in selectionStart..existing.length) {
            val merged = existing.substring(0, selectionStart) + incoming + existing.substring(selectionEnd)
            return merged to (selectionStart + incoming.length)
        }
        val merged = existing + incoming
        return merged to merged.length
    }

    fun backspaceText(
        existing: String,
        selectionStart: Int = -1,
        selectionEnd: Int = -1,
    ): String = backspaceTextWithCursor(existing, selectionStart, selectionEnd).first

    fun backspaceTextWithCursor(
        existing: String,
        selectionStart: Int = -1,
        selectionEnd: Int = -1,
    ): Pair<String, Int> {
        if (existing.isEmpty()) return "" to 0
        if (selectionStart in 0..existing.length && selectionEnd in selectionStart..existing.length) {
            return if (selectionEnd > selectionStart) {
                (existing.substring(0, selectionStart) + existing.substring(selectionEnd)) to selectionStart
            } else if (selectionStart > 0) {
                val prev = previousCodePointIndex(existing, selectionStart)
                (existing.substring(0, prev) + existing.substring(selectionStart)) to prev
            } else {
                existing to 0
            }
        }
        val prev = previousCodePointIndex(existing, existing.length)
        return existing.substring(0, prev) to prev
    }

    private fun previousCodePointIndex(
        text: String,
        index: Int,
    ): Int {
        if (index <= 0) return 0
        return if (index >= 2 && Character.isLowSurrogate(text[index - 1]) && Character.isHighSurrogate(text[index - 2])) {
            index - 2
        } else {
            index - 1
        }
    }
}

internal class DoubleVolumePress {
    private var previous: Long? = null

    fun press(
        time: Long,
        repeated: Boolean,
    ): Boolean {
        val last = previous
        val triggered = !repeated && last != null && time - last in 1L..400L
        previous = if (repeated || triggered) null else time
        return triggered
    }
}

class FreefallAccessibilityService : AccessibilityService() {
    private var volumePress: DoubleVolumePress? = null
    internal val touch = MainScreenTouch(System.currentTimeMillis() - SystemClock.elapsedRealtime())

    internal fun listenForVolumeShortcut(enabled: Boolean) {
        if ((volumePress != null) == enabled) return
        val info = serviceInfo ?: return
        val flag = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        info.flags = if (enabled) info.flags or flag else info.flags and flag.inv()
        volumePress = if (enabled) DoubleVolumePress() else null
        serviceInfo = info
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN &&
            volumePress?.press(event.eventTime, event.repeatCount != 0) == true
        ) {
            (application as FreefallApplication).controller.interruptCurrentOutput()
        }
        return false
    }

    private val captureMutex = Mutex()
    private val screenshotExecutor = Dispatchers.Default.asExecutor()

    override fun onServiceConnected() {
        super.onServiceConnected()
        volumePress = null
        instance = this
        mutableConnected.value = true
        Log.i(TAG, "Built-in accessibility service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || (Build.VERSION.SDK_INT >= 33 && event.displayId > Display.DEFAULT_DISPLAY)) return
        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_TOUCH_INTERACTION_START && type != AccessibilityEvent.TYPE_TOUCH_INTERACTION_END) return
        val now = SystemClock.elapsedRealtime()
        if (type == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START) touch.started(now) else touch.ended(now)
    }

    override fun onInterrupt() {
        Log.w(TAG, "Built-in accessibility service interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) {
            instance = null
            mutableConnected.value = false
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
            mutableConnected.value = false
        }
        super.onDestroy()
    }

    internal suspend fun captureScreenFrame(): ScreenFrame {
        if (Build.VERSION.SDK_INT < 30) {
            throw PortalCommandFailure("נגישות מובנית דורשת אנדרואיד 11 ומעלה.", dispatched = false)
        }
        return captureMutex.withLock {
            var attempt = 0
            while (true) {
                try {
                    return@withLock takeScreenshotOnce()
                } catch (rateLimited: ScreenshotRateLimited) {
                    attempt++
                    if (attempt >= MAX_RATE_LIMIT_RETRIES) {
                        throw PortalCommandFailure(
                            "צילום המסך בנגישות הוגבל זמנית בקצב.",
                            dispatched = true,
                            recoverable = true,
                        )
                    }
                    delay(RATE_LIMIT_BACKOFF_MS)
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("Unreachable")
        }
    }

    @RequiresApi(30)
    private suspend fun takeScreenshotOnce(): ScreenFrame =
        withTimeoutOrNull(SCREENSHOT_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    screenshotExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val buffer = screenshot.hardwareBuffer
                            var hardwareBitmap: Bitmap? = null
                            var softwareBitmap: Bitmap? = null
                            try {
                                hardwareBitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                                if (hardwareBitmap == null) {
                                    if (continuation.isActive) {
                                        continuation.resumeWithException(
                                            PortalCommandFailure("לא ניתן לעבד את תמונת המסך מהנגישות.", recoverable = true),
                                        )
                                    }
                                    return
                                }
                                softwareBitmap = hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                if (softwareBitmap == null) {
                                    if (continuation.isActive) {
                                        continuation.resumeWithException(
                                            PortalCommandFailure("לא ניתן להעתיק את תמונת המסך.", recoverable = true),
                                        )
                                    }
                                    return
                                }
                                val frame = ScreenFrame.scaled(softwareBitmap)
                                softwareBitmap = null
                                if (continuation.isActive) {
                                    continuation.resume(frame) { _, value, _ -> value.close() }
                                } else {
                                    frame.close()
                                }
                            } catch (e: Throwable) {
                                softwareBitmap?.recycle()
                                if (continuation.isActive) continuation.resumeWithException(e)
                            } finally {
                                hardwareBitmap?.recycle()
                                buffer.close()
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            if (!continuation.isActive) return
                            when {
                                errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> {
                                    continuation.resumeWithException(ScreenshotRateLimited())
                                }

                                Build.VERSION.SDK_INT >= 34 && errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> {
                                    continuation.resumeWithException(CaptureRejected(secure = true))
                                }

                                errorCode == ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> {
                                    continuation.resumeWithException(
                                        PortalCommandFailure("שירות הנגישות איבד הרשאה לצלם את המסך.", dispatched = false),
                                    )
                                }

                                else -> {
                                    continuation.resumeWithException(
                                        PortalCommandFailure(
                                            "צילום המסך בשירות הנגישות נכשל (קוד $errorCode).",
                                            recoverable = true,
                                        ),
                                    )
                                }
                            }
                        }
                    },
                )
            }
        } ?: throw PortalCommandFailure("צילום המסך בשירות הנגישות חרג מזמן ההמתנה.", recoverable = true)

    internal suspend fun executeCommand(command: PortalCommand): Boolean =
        when (command.method) {
            "tap" -> {
                val x = command.intParam("x").coerceAtLeast(0).toFloat()
                val y = command.intParam("y").coerceAtLeast(0).toFloat()
                val duration = command.gestureMs.coerceIn(25L, 250L)
                val path = Path().apply { moveTo(x, y) }
                dispatchSingleGesture(
                    GestureDescription
                        .Builder()
                        .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
                        .build(),
                    duration,
                )
            }

            "swipe" -> {
                val sx = command.intParam("startX").coerceAtLeast(0).toFloat()
                val sy = command.intParam("startY").coerceAtLeast(0).toFloat()
                val ex = command.intParam("endX").coerceAtLeast(0).toFloat()
                val ey = command.intParam("endY").coerceAtLeast(0).toFloat()
                val duration = command.intParam("duration", 300).toLong().coerceIn(50L, 5_000L)
                val path =
                    Path().apply {
                        moveTo(sx, sy)
                        lineTo(ex, ey)
                    }
                dispatchSingleGesture(
                    GestureDescription
                        .Builder()
                        .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
                        .build(),
                    duration,
                )
            }

            "pinch" -> {
                val sAx = command.intParam("startAX").coerceAtLeast(0).toFloat()
                val sAy = command.intParam("startAY").coerceAtLeast(0).toFloat()
                val eAx = command.intParam("endAX").coerceAtLeast(0).toFloat()
                val eAy = command.intParam("endAY").coerceAtLeast(0).toFloat()
                val sBx = command.intParam("startBX").coerceAtLeast(0).toFloat()
                val sBy = command.intParam("startBY").coerceAtLeast(0).toFloat()
                val eBx = command.intParam("endBX").coerceAtLeast(0).toFloat()
                val eBy = command.intParam("endBY").coerceAtLeast(0).toFloat()
                val duration = command.intParam("duration", 300).toLong().coerceIn(50L, 5_000L)
                val pathA =
                    Path().apply {
                        moveTo(sAx, sAy)
                        lineTo(eAx, eAy)
                    }
                val pathB =
                    Path().apply {
                        moveTo(sBx, sBy)
                        lineTo(eBx, eBy)
                    }
                dispatchSingleGesture(
                    GestureDescription
                        .Builder()
                        .addStroke(GestureDescription.StrokeDescription(pathA, 0L, duration))
                        .addStroke(GestureDescription.StrokeDescription(pathB, 0L, duration))
                        .build(),
                    duration,
                )
            }

            "global" -> {
                val action = command.intParam("action")
                withContext(Dispatchers.Main.immediate) { performGlobalAction(action) }
            }

            "keyboard/key" -> {
                val keyCode = command.intParam("key_code")
                withContext(Dispatchers.Main.immediate) { handleKeyCode(keyCode) }
            }

            "keyboard/input" -> {
                val encoded =
                    command.params["base64_text"]
                        ?.jsonPrimitive
                        ?.contentOrNull
                        .orEmpty()
                val clear = command.params["clear"]?.jsonPrimitive?.booleanOrNull == true
                val text = AccessibilityTextLogic.decodeBase64Text(encoded)
                withContext(Dispatchers.Main.immediate) { handleTextInput(text, clear) }
            }

            else -> {
                throw PortalCommandFailure("פקודה לא נתמכת בשירות הנגישות: ${command.method}", dispatched = false)
            }
        }

    private suspend fun dispatchSingleGesture(
        gesture: GestureDescription,
        durationMs: Long,
    ): Boolean =
        withContext(Dispatchers.Main.immediate) {
            var acceptedBySystem = false
            val completed =
                withTimeoutOrNull(durationMs + GESTURE_TIMEOUT_PADDING_MS) {
                    suspendCancellableCoroutine { continuation ->
                        val accepted =
                            dispatchGesture(
                                gesture,
                                object : GestureResultCallback() {
                                    override fun onCompleted(gestureDescription: GestureDescription?) {
                                        if (continuation.isActive) continuation.resume(true)
                                    }

                                    override fun onCancelled(gestureDescription: GestureDescription?) {
                                        if (continuation.isActive) continuation.resume(false)
                                    }
                                },
                                null,
                            )
                        acceptedBySystem = accepted
                        if (!accepted && continuation.isActive) {
                            continuation.resume(false)
                        }
                    }
                }
            when {
                completed == true -> {
                    true
                }

                acceptedBySystem && completed == false -> {
                    throw GestureInterrupted()
                }

                acceptedBySystem -> {
                    throw PortalCommandFailure(
                        "המחווה חרגה מזמן ההמתנה לאחר שכבר החלה.",
                        dispatched = true,
                        recoverable = false,
                    )
                }

                else -> {
                    false
                }
            }
        }

    private fun handleKeyCode(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_BACK -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }

            KeyEvent.KEYCODE_HOME -> {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }

            KeyEvent.KEYCODE_APP_SWITCH -> {
                performGlobalAction(GLOBAL_ACTION_RECENTS)
            }

            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                val node = findFocusedEditableNode() ?: return false
                try {
                    if (Build.VERSION.SDK_INT >= 30 &&
                        node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                    ) {
                        true
                    } else if (node.isPassword) {
                        false
                    } else {
                        handleTextInputOnNode(node, "\n", clear = false)
                    }
                } finally {
                    recycleNode(node)
                }
            }

            KeyEvent.KEYCODE_DEL -> {
                val node = findFocusedEditableNode() ?: return false
                try {
                    if (node.isPassword) return false
                    val existing = currentNodeText(node)
                    val (updated, cursorPos) =
                        AccessibilityTextLogic.backspaceTextWithCursor(
                            existing = existing,
                            selectionStart = node.textSelectionStart,
                            selectionEnd = node.textSelectionEnd,
                        )
                    if (setNodeText(node, updated)) {
                        moveCursorTo(node, cursorPos)
                        true
                    } else {
                        false
                    }
                } finally {
                    recycleNode(node)
                }
            }

            else -> {
                false
            }
        }

    private fun handleTextInput(
        text: String,
        clear: Boolean,
    ): Boolean {
        val node = findFocusedEditableNode() ?: return false
        return try {
            handleTextInputOnNode(node, text, clear)
        } finally {
            recycleNode(node)
        }
    }

    private fun handleTextInputOnNode(
        node: AccessibilityNodeInfo,
        text: String,
        clear: Boolean,
    ): Boolean {
        if (node.isPassword) {
            // Avoid replacing/pasting sensitive password fields via accessibility or clipboard.
            return false
        }
        val existing = currentNodeText(node)
        val (updated, cursorPos) =
            AccessibilityTextLogic.mergeTextWithCursor(
                existing = existing,
                incoming = text,
                clear = clear,
                selectionStart = node.textSelectionStart,
                selectionEnd = node.textSelectionEnd,
            )
        if (setNodeText(node, updated)) {
            moveCursorTo(node, cursorPos)
            return true
        }
        return pasteViaClipboard(node, text, clear, existing.length)
    }

    private fun currentNodeText(node: AccessibilityNodeInfo): String {
        if (Build.VERSION.SDK_INT >= 26 && node.isShowingHintText) return ""
        return node.text?.toString().orEmpty()
    }

    private fun setNodeText(
        node: AccessibilityNodeInfo,
        value: String,
    ): Boolean {
        val args =
            Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun moveCursorTo(
        node: AccessibilityNodeInfo,
        offset: Int,
    ) {
        val args =
            Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, offset)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, offset)
            }
        node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
    }

    private fun pasteViaClipboard(
        node: AccessibilityNodeInfo,
        text: String,
        clear: Boolean,
        existingLength: Int,
    ): Boolean {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return false
        if (clear && existingLength > 0) {
            val selectAll =
                Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, existingLength)
                }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selectAll)
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("tzanhan", text))
        return node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    private fun findFocusedEditableNode(): AccessibilityNodeInfo? {
        // Scope strictly to rootInActiveWindow so split-screen / other interactive windows are never targeted.
        val root = rootInActiveWindow ?: return null
        val activeWindowId = root.windowId
        root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { focused ->
            if (focused.windowId == activeWindowId && focused.isEditable && focused.isFocused && focused.isVisibleToUser) {
                if (focused !== root) recycleNode(root)
                return focused
            }
            if (focused !== root) recycleNode(focused)
        }
        return findFocusedEditableInActiveWindow(root)
    }

    private fun findFocusedEditableInActiveWindow(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var fetched = 1
        try {
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                if (current.isEditable && current.isFocused && current.isVisibleToUser) {
                    return current
                }
                val children = current.childCount
                for (i in 0 until children) {
                    if (fetched >= MAX_NODE_SCAN) break
                    val child = current.getChild(i) ?: continue
                    fetched++
                    queue.addLast(child)
                }
                recycleNode(current)
            }
        } finally {
            while (queue.isNotEmpty()) recycleNode(queue.removeFirst())
        }
        return null
    }

    private fun recycleNode(node: AccessibilityNodeInfo?) {
        if (node != null && Build.VERSION.SDK_INT < 33) {
            @Suppress("DEPRECATION")
            node.recycle()
        }
    }

    private fun PortalCommand.intParam(
        name: String,
        default: Int = 0,
    ): Int = params[name]?.jsonPrimitive?.intOrNull ?: default

    private class ScreenshotRateLimited : Exception()

    companion object {
        private const val TAG = "FreefallA11yService"
        private const val SCREENSHOT_TIMEOUT_MS = 4_000L
        private const val GESTURE_TIMEOUT_PADDING_MS = 3_000L
        private const val RATE_LIMIT_BACKOFF_MS = 250L
        private const val MAX_RATE_LIMIT_RETRIES = 5
        private const val MAX_NODE_SCAN = 256

        @Volatile
        private var instance: FreefallAccessibilityService? = null

        private val mutableConnected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = mutableConnected.asStateFlow()

        val supported: Boolean get() = Build.VERSION.SDK_INT >= 30

        val isRunning: Boolean get() = instance != null

        internal fun activeService(): FreefallAccessibilityService? = instance

        fun isEnabledInSettings(context: Context): Boolean {
            val enabled =
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                ) ?: return false
            val target = ComponentName(context.applicationContext, FreefallAccessibilityService::class.java)
            return enabled
                .splitToSequence(':')
                .mapNotNull(ComponentName::unflattenFromString)
                .any { it == target }
        }

        fun openSettings(context: Context): Boolean =
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            }.getOrDefault(false)
    }
}

internal class AccessibilityScreenTransport : ScreenTransport {
    override suspend fun command(
        command: PortalCommand,
        canRetry: () -> Boolean,
    ): Boolean {
        val service =
            FreefallAccessibilityService.activeService()
                ?: throw PortalCommandFailure("שירות הנגישות המובנה אינו פעיל.", dispatched = false)
        return service.executeCommand(command)
    }

    suspend fun captureFrame(): ScreenFrame {
        val service =
            FreefallAccessibilityService.activeService()
                ?: throw PortalCommandFailure("שירות הנגישות המובנה אינו פעיל.", dispatched = false)
        return service.captureScreenFrame()
    }

    override suspend fun screenshot(): ByteArray {
        val frame = captureFrame()
        return frame.use {
            val out = ByteArrayOutputStream()
            it.bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }
}
