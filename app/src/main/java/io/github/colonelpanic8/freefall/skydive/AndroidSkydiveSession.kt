package io.github.colonelpanic8.freefall.skydive

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.widget.Toast
import androidx.core.graphics.createBitmap
import io.github.colonelpanic8.freefall.assistant.HeadsetRequest
import io.github.colonelpanic8.freefall.control.AppLauncher
import io.github.colonelpanic8.freefall.control.CaptureRejected
import io.github.colonelpanic8.freefall.control.FreefallAccessibilityService
import io.github.colonelpanic8.freefall.control.PhoneShortcuts
import io.github.colonelpanic8.freefall.control.PortalCommand
import io.github.colonelpanic8.freefall.control.PortalCommandFailure
import io.github.colonelpanic8.freefall.control.ScreenPoint
import io.github.colonelpanic8.freefall.control.ScreenTransport
import io.github.colonelpanic8.freefall.control.ShizukuControlHost
import io.github.colonelpanic8.freefall.control.ShizukuUnavailableException
import io.github.colonelpanic8.freefall.data.FreefallMemoryStore
import io.github.colonelpanic8.freefall.data.FreefallSettings
import io.github.colonelpanic8.freefall.data.OverlayRestMode
import io.github.colonelpanic8.freefall.data.TtsMode
import io.github.colonelpanic8.freefall.skydive.overlay.FreefallHudOverlay
import io.github.colonelpanic8.freefall.skydive.overlay.HudActions
import io.github.colonelpanic8.freefall.skydive.overlay.HudTone
import io.github.colonelpanic8.freefall.skydive.overlay.SkydiveInkOverlay
import io.github.colonelpanic8.freefall.skydive.overlay.overlayPermissionGranted
import io.github.colonelpanic8.freefall.skydive.overlay.statusBarHeightPx
import io.github.colonelpanic8.freefall.ui.hebrewStatusText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame
import org.webrtc.YuvHelper
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.hypot

data class VirtualPreviewFrame(
    val bitmap: Bitmap,
    val screenWidth: Int,
    val screenHeight: Int,
)

internal class ScreenRoute(
    val name: String,
    val transport: ScreenTransport,
    val problem: suspend () -> String? = { null },
    val report: (String?) -> Unit = {},
    val capture: suspend () -> ScreenFrame = {
        val png = transport.screenshot()
        ScreenFrame.scaled(checkNotNull(BitmapFactory.decodeByteArray(png, 0, png.size)))
    },
    val supportsPinch: Boolean = false,
    val virtualDisplay: Boolean = false,
    val prepare: suspend () -> Unit = {},
    val release: suspend () -> Unit = {},
)

internal class AndroidSkydiveSession(
    context: Context,
    private val factory: ScreenWebRtcFactory,
    signaler: SkydiveSignaling,
    private val budget: StartupBudget,
    private val routes: List<ScreenRoute>,
    private val settings: FreefallSettings,
    private val memoryStore: FreefallMemoryStore? = null,
    private val backgroundSince: StateFlow<Long?> = MutableStateFlow(0L),
    private val forceTts: Boolean = false,
    private val headset: HeadsetRequest? = null,
    private val fromAssistant: Boolean = false,
    private val onEarlyListening: () -> Unit = {},
    private val mainRoutes: List<ScreenRoute> = emptyList(),
    private val virtualRouteFactory: (() -> ScreenRoute)? = null,
    private val virtualDisplayAvailable: () -> Boolean = { virtualRouteFactory != null },
    private val signalerFactory: ((virtualDisplay: Boolean, ttsReplies: Boolean, continuationNote: String?) -> SkydiveSignaling)? = null,
    private val activeDisplayId: () -> Int = { Display.DEFAULT_DISPLAY },
    private val microphone: () -> String? = { "This session has no microphone." },
    private val unavailable: () -> String?,
    private val onOpenApp: (openSettings: Boolean) -> Unit = {},
    private val onEndRequested: () -> Unit = {},
    private val onSwitchToBackgroundRequested: () -> Unit = {},
    private val onMuteChanged: (Boolean) -> Unit = {},
    private val onMicrophoneIssue: (String?) -> Unit = {},
    private val onStreamIssue: (String?) -> Unit = {},
    private val onSpeakingChanged: (Boolean) -> Unit = {},
    private val onPreviewFrame: (VirtualPreviewFrame?) -> Unit = {},
    private val onConfirmation: suspend (ActionConfirmation) -> Boolean,
    private val onDisplayModeChanged: (virtualDisplay: Boolean) -> Unit = {},
    private val recoverBackgroundIfNotStarted: () -> Unit = {},
    private val dismissAssistantSurfaces: suspend () -> Unit = {},
) : SkydiveSession {
    private val keyguard = checkNotNull(context.getSystemService(KeyguardManager::class.java))
    private val power = checkNotNull(context.getSystemService(PowerManager::class.java))
    private val app = context.applicationContext
    private val density = app.resources.displayMetrics.density

    private var inkOverlay: SkydiveInkOverlay? = null
    private var hudOverlay: FreefallHudOverlay? = null
    private var keepBannerOnClose = false

    @Volatile private var activeVideo: ScreenVideo? = null

    @Volatile private var activeSignaler: SkydiveSignaling = signaler

    @Volatile private var dynamicForceTts: Boolean = forceTts
    private lateinit var route: ScreenRoute
    private lateinit var display: SkydiveDisplay

    @Volatile private lateinit var peer: SkydivePeer

    @Volatile private var connecting = true
    private var announceListening = false
    private var serviceLabel: String? = null
    private var lastActionLabel: String? = null
    private var activeTone = HudTone.LISTENING
    private val screenLevel = MicrophoneLevel()
    private val level = { screenLevel.level }

    @Volatile private var listening: ScreenWebRtcFactory.ListeningAudio? = null
    private val mainThread = Handler(Looper.getMainLooper())
    private val early = if (fromAssistant) EarlyAudio(onCaptured = ::onEarlyCaptured) else null

    /** Set while this session's early recorder claim may still be held. */
    @Volatile private var earlyClaimed = false
    private val audio = checkNotNull(app.getSystemService(AudioManager::class.java))
    private val inputs = Mutex()
    private val tts = FreefallTts(app, ::onTtsSpeakingChanged)

    @Volatile private var stopped = false

    @Volatile private var userMuted = false

    @Volatile private var ttsSpeaking = false

    @Volatile override var streamProblem: String? = null
        private set
    override val autoReconnect = true

    override suspend fun confirm(request: ActionConfirmation): Boolean {
        if (stopped || connecting || !peer.ready) return false
        if (isVirtual) {
            if (!onConfirmation(request)) return false
            checkScreen(allowLocked = !request.returnsToMainScreen)
            return !stopped && !connecting && peer.ready
        }
        val video = activeVideo ?: return false
        val statusBar = ScreenRegion(0, 0, display.screenWidth, statusBarHeightPx(app))
        val before = video.retainFrame() ?: return false
        try {
            if (!onConfirmation(request)) return false
            // Reuse a pre-dialog timestamp only after a fresh capture shows the same screen.
            requireFreshFrame()
            val restored =
                withTimeoutOrNull(4_000L) {
                    var matched = false
                    do {
                        if (visibleSinceMillis != null) {
                            matched = withContext(Dispatchers.Default) { video.matches(before, statusBar) }
                        }
                        if (!matched) delay(80)
                    } while (!matched)
                    true
                }
            if (restored != true || visibleSinceMillis == null) return false
            checkScreen()
            return !stopped && !connecting && peer.ready
        } finally {
            before.buffer.release()
        }
    }

    private suspend fun hudRegion(): ScreenRegion? {
        if (isVirtual || Build.VERSION.SDK_INT < 26) return null
        return withContext(Dispatchers.Main.immediate) {
            hudOverlay?.captureBounds()?.let { ScreenRegion(it.left, it.top, it.right, it.bottom) }
        }
    }

    override val backend get() = route.name
    override val supportsPinch get() = ::route.isInitialized && route.supportsPinch
    override val supportsBackgroundSwitch
        get() = virtualRouteFactory != null && virtualDisplayAvailable() && mainRoutes.isNotEmpty() && signalerFactory != null
    private val isVirtual get() = ::route.isInitialized && route.virtualDisplay

    /** The selected route, or before selection the route kind this attempt is preparing. */
    private val intendedVirtual get() = if (::route.isInitialized) route.virtualDisplay else routes.any { it.virtualDisplay }

    @Volatile private var virtualSince = System.currentTimeMillis()

    @Volatile private var silent: String? = null
    override val microphoneProblem
        get() =
            when {
                userMuted -> "Microphone muted"
                else -> silent ?: microphone() ?: "The microphone could not start.".takeIf { screenLevel.failed }
            }
    override val events get() = peer.events

    @Volatile private var cursor: ScreenPoint? = null

    @Volatile private var frameFor: Long? = null

    @Volatile private var frameStarted = 0L

    @Volatile private var captureAfter = -1L

    @Volatile private var visibilityFloorMillis = 0L

    private val visibleFrameEpoch = MutableStateFlow(0L)

    override fun requireFreshFrame() {
        captureAfter = SystemClock.elapsedRealtime()
        inputCompleted.trySend(Unit)
    }

    override val hasVisibleFrame: Boolean
        get() =
            frameStarted > captureAfter &&
                blackScreenWarning == null &&
                if (isVirtual) {
                    frameFor == virtualSince
                } else {
                    backgroundSince.value?.let { it == frameFor } == true
                }

    override suspend fun awaitVisibleScreen() {
        if (hasVisibleFrame) return
        visibleFrameEpoch.first { hasVisibleFrame }
    }

    override val visibleSinceMillis: Long?
        get() {
            if (frameStarted <= captureAfter || blackScreenWarning != null) return null
            val floor = visibilityFloorMillis
            if (isVirtual) return virtualSince.takeIf { it == frameFor }?.let { maxOf(it, floor) }
            val since = backgroundSince.value?.takeIf { it == frameFor } ?: return null
            val touch = FreefallAccessibilityService.activeService()?.touch ?: return maxOf(since, floor)
            return touch.visibleSince(since, frameStarted)?.let { maxOf(it, floor) }
        }

    override val overlayProblem: String?
        get() =
            when {
                isVirtual -> "Freefall is running on a virtual display"
                backgroundSince.value == null -> "Freefall is open"
                !overlayPermissionGranted(app) -> "allow Freefall to display over other apps to see drawings"
                else -> null
            }

    private val inputGenerationFlow = MutableStateFlow(0L)
    private val inputGeneration get() = inputGenerationFlow.value
    private val inputCompleted = Channel<Unit>(Channel.CONFLATED)

    @Volatile private var sentGeneration = -1L

    @Volatile private var lastObservedVirtualSequence = 0L

    @Volatile private var minVirtualSequence = 0L

    @Volatile private var virtualLaunchDeadlineNanos = 0L
    override val frameAfterInput get() = sentGeneration == inputGeneration && inputGeneration % 2L == 0L

    private val hudActions =
        object : HudActions {
            override fun onToggleMute() = toggleMute()

            override fun onClearInk() {
                if (Build.VERSION.SDK_INT >= 26) inkOverlay?.clearMarks()
            }

            override fun onOpenApp() = onOpenApp(false)

            override fun onOpenSettings() = onOpenApp(true)

            override fun onEndSession() = onEndRequested()

            override fun onSwitchToBackground() = onSwitchToBackgroundRequested()

            override fun onSetEffort(effort: String) = settings.setEffort(effort)

            override fun onSetTapFeedback(enabled: Boolean) = settings.setTapFeedback(enabled)

            override fun onSetShowInk(enabled: Boolean) {
                settings.setShowInk(enabled)
                if (Build.VERSION.SDK_INT >= 26) inkOverlay?.setMarksVisible(enabled)
            }

            override fun onSetRestMode(mode: OverlayRestMode) = settings.setRestMode(mode)

            override fun onBoundsChanged() {
                if (Build.VERSION.SDK_INT >= 26) inkOverlay?.refreshLayout()
            }
        }

    fun toggleMute() {
        if (stopped || silent != null) return
        userMuted = !userMuted
        if (!userMuted) {
            mediaHealthy = false
            sampleAt = 0L
        }
        syncMicrophone()
        onMuteChanged(microphoneProblem != null)
        if (!isVirtual && Build.VERSION.SDK_INT >= 26 && backgroundSince.value != null) {
            updateHud(listening = microphoneProblem == null)
        }
    }

    override fun interrupt() {
        connecting = true
        stopEarlyListening()
        tts.stop()
        syncMicrophone()
    }

    fun deactivate() {
        if (stopped) return
        stopped = true
        tts.close()
        syncMicrophone()
    }

    private fun syncMicrophone() {
        if (earlyClaimed && earlyRevoked()) stopEarlyListening()
        if (!::peer.isInitialized) {
            screenLevel.computeLevel = false
            return
        }
        // The data channel can be closed while the old audio transport is still live.
        val currentPeer = peer
        val authorized =
            currentPeer.ready && !connecting && !stopped && microphoneProblem == null && (isVirtual || backgroundSince.value != null)
        val listening = authorized && !ttsSpeaking
        screenLevel.computeLevel = listening && !isVirtual
        currentPeer.listen(listening)
        // Native recording and the track are on now; queued speech may follow after one silent buffer.
        if (listening && early?.holding == true && currentPeer.ready) {
            val queued = early.authorize()
            if (queued >= 0L) Log.i(TAG, "Replaying ${queued}ms of audio captured while connecting")
        }
    }

    /** True when audio held during startup may no longer reach Skydive. */
    private fun earlyRevoked(virtual: Boolean = intendedVirtual): Boolean =
        stopped ||
            userMuted ||
            ttsSpeaking ||
            silent != null ||
            screenLevel.failed ||
            early?.overflowed == true ||
            early?.unsupported == true ||
            microphone() != null ||
            unavailable() != null ||
            (!virtual && (backgroundSince.value == null || keyguard.isKeyguardLocked || !power.isInteractive))

    /** Discards held audio and releases the early recorder claim. Safe from any thread, repeatedly. */
    private fun stopEarlyListening() {
        val queue = early ?: return
        if (!earlyClaimed) return
        earlyClaimed = false
        val shown = queue.active
        queue.invalidate()
        listening?.stopEarly()
        if (shown) mainThread.post { if (!stopped) onMuteChanged(microphoneProblem != null) }
    }

    private fun onEarlyCaptured(generation: Long) {
        mainThread.post {
            if (!stopped && early?.isCurrent(generation) == true) onEarlyListening()
        }
    }

    /**
     * Starts the side-button recorder before screen preparation when every capture gate holds now.
     * The returned job also builds the native factory, overlapping the screen work.
     */
    private fun CoroutineScope.startEarlyListening(anyVirtual: Boolean): Job? {
        val queue = early ?: return null
        if (earlyRevoked(virtual = anyVirtual) || !queue.arm()) return null
        earlyClaimed = true
        val preferred = headset?.preferredInput(audio)
        return launch(Dispatchers.IO) {
            try {
                val created = factory.createListeningAudio(screenLevel, preferred, queue)
                listening = created
                // Not a budget stage: screen preparation owns the visible startup stage meanwhile.
                if (created.startEarly()) Log.i(TAG, "Early microphone started") else stopEarlyListening()
                created.factory
            } catch (error: Exception) {
                Log.w(TAG, "Early microphone unavailable; listening starts after connecting", error)
                stopEarlyListening()
                listening?.close()
                listening = null
            }
        }
    }

    private fun onTtsSpeakingChanged(speaking: Boolean) {
        ttsSpeaking = speaking
        onSpeakingChanged(speaking)
        syncMicrophone()
    }

    private fun speakIfEnabled(text: String) {
        if (!connecting && !stopped && shouldSpeakReply()) tts.speak(text)
    }

    private fun shouldSpeakReply(): Boolean =
        isVirtual ||
            dynamicForceTts ||
            when (settings.current.ttsMode) {
                TtsMode.OFF -> false
                TtsMode.ALWAYS -> true
                TtsMode.LOCKED -> keyguard.isKeyguardLocked || !power.isInteractive
                TtsMode.BLUETOOTH -> isBluetoothOrCarAudioActive(app)
            }

    private fun hideOverlays(keepBanner: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 26) {
            inkOverlay?.close()
            if (!keepBanner) hudOverlay?.close()
        }
        inkOverlay = null
        if (!keepBanner) hudOverlay = null
        serviceLabel = null
    }

    private fun currentDetail(): ScreenDetail? = activeVideo?.detail()

    private fun checkScreen(allowLocked: Boolean = isVirtual) {
        if (stopped) throw SkydiveFailure("Freefall has stopped.")
        unavailable()?.let { throw SkydiveFailure(it) }
        if (!allowLocked && (keyguard.isKeyguardLocked || !power.isInteractive)) {
            throw SkydiveFailure("Unlock the phone before using Freefall.")
        }
    }

    override suspend fun connect(goal: String): SkydiveDisplay =
        withContext(Dispatchers.Default) {
            val anyVirtual = routes.any { it.virtualDisplay }
            checkScreen(allowLocked = anyVirtual)
            val earlyStart = startEarlyListening(anyVirtual)
            val earlyGate =
                earlyStart?.let {
                    launch {
                        while (earlyClaimed && early?.holding == true) {
                            if (earlyRevoked()) stopEarlyListening()
                            delay(EARLY_GATE_POLL_MS)
                        }
                    }
                }
            try {
                budget.run("מפעיל שליטה במסך", 10_000L) { prepareScreen(routes, anyVirtual) }
                checkScreen()
                silent = microphone()
                if (goal.isBlank() || dynamicForceTts) silent?.let { throw SkydiveFailure(it) }
                earlyStart?.join()
                if (silent == null) {
                    // Recheck the route that prepareScreen actually selected.
                    if (earlyClaimed && earlyRevoked()) stopEarlyListening()
                    if (listening == null) {
                        val created = factory.createListeningAudio(screenLevel, headset?.preferredInput(audio))
                        listening = created
                        created.factory
                    }
                } else {
                    stopEarlyListening()
                    withContext(Dispatchers.IO + NonCancellable) { listening?.close() }
                    listening = null
                }
                if (shouldSpeakReply()) {
                    withContext(Dispatchers.Main.immediate) { tts.warmUp() }
                }
                negotiate(goal)
            } catch (error: Throwable) {
                stopEarlyListening()
                throw error
            } finally {
                earlyGate?.cancel()
            }
        }

    override fun canSwitchDisplay(background: Boolean): String? {
        if (virtualRouteFactory == null || signalerFactory == null || mainRoutes.isEmpty()) {
            return "מעבר למסך ברקע אינו זמין במכשיר זה"
        }
        if (background && !virtualDisplayAvailable()) {
            return "Shizuku אינו זמין כרגע, לא ניתן לעבור למסך ברקע."
        }
        if (stopped) return "Freefall has stopped."
        unavailable()?.let { return it }
        if (!background && (keyguard.isKeyguardLocked || !power.isInteractive)) {
            return "Unlock the phone before returning to the main screen."
        }
        return null
    }

    override suspend fun reconnect(
        continuationNote: String?,
        refreshDisplay: Boolean,
    ): SkydiveDisplay {
        stopEarlyListening()
        resetVisualState()
        return withContext(Dispatchers.Default) {
            budget.run("סוגר את החיבור הקודם", 4_000L) {
                peer.close()
            }
            checkScreen()
            if (refreshDisplay) {
                if (isVirtual) {
                    budget.run("מעדכן את גודל המסך", 6_000L) {
                        route.capture().use { display = it.display }
                    }
                } else {
                    budget.run("מעדכן את גודל המסך", 10_000L) {
                        prepareScreen(mainRoutes.ifEmpty { routes }, virtual = false)
                    }
                }
            }
            signalerFactory?.let { buildSignaler ->
                val ttsForSignaling = isVirtual || dynamicForceTts || settings.current.ttsMode != TtsMode.OFF
                activeSignaler = buildSignaler(isVirtual, ttsForSignaling, continuationNote)
            }
            screenLevel.reset()
            negotiate("")
        }
    }

    override suspend fun switchDisplay(
        background: Boolean,
        goal: String,
        fromModel: Boolean,
        continuationNote: String?,
    ): SkydiveDisplay {
        val buildVirtual = virtualRouteFactory ?: throw SkydiveRejected("מעבר למסך ברקע אינו זמין במכשיר זה")
        val buildSignaler = signalerFactory ?: throw SkydiveRejected("מעבר למסך ברקע אינו זמין במכשיר זה")
        if (mainRoutes.isEmpty()) throw SkydiveRejected("מעבר למסך ברקע אינו זמין במכשיר זה")
        // Validate screen/lock state AND target route availability BEFORE tearing down the active session.
        checkScreen(allowLocked = background)
        if (background && !virtualDisplayAvailable()) {
            throw SkydiveRejected("Shizuku אינו זמין כרגע, לא ניתן לעבור למסך ברקע.")
        }
        stopEarlyListening()
        resetVisualState()
        return withContext(Dispatchers.Default) {
            budget.run("סוגר את החיבור הקודם", 4_000L) {
                peer.close()
            }
            if (isVirtual != background) {
                withContext(NonCancellable) {
                    runCatching { route.release() }
                }
                if (background) {
                    checkScreen(allowLocked = true)
                    val nextRoute = buildVirtual()
                    budget.run("פותח מסך פרטי ברקע", 10_000L) {
                        prepareScreen(listOf(nextRoute), virtual = true)
                    }
                    virtualSince = System.currentTimeMillis()
                    dynamicForceTts = true
                    withContext(Dispatchers.Main.immediate) { tts.warmUp() }
                } else {
                    checkScreen(allowLocked = false)
                    budget.run("חוזר למסך הראשי", 10_000L) {
                        prepareScreen(mainRoutes, virtual = false)
                    }
                    dynamicForceTts = false
                }
                withContext(Dispatchers.Main.immediate) {
                    onDisplayModeChanged(background)
                }
            }
            val ttsForSignaling = background || dynamicForceTts || settings.current.ttsMode != TtsMode.OFF
            val effectiveContinuation =
                continuationNote?.trim()?.takeIf { it.isNotEmpty() }
                    ?: goal.trim().takeIf { fromModel && it.isNotEmpty() }
            activeSignaler = buildSignaler(background, ttsForSignaling, effectiveContinuation)
            checkScreen()
            screenLevel.reset()
            val userGoal = if (fromModel) "" else goal
            val next = negotiate(userGoal)
            if (goal.isBlank()) {
                withContext(Dispatchers.Main.immediate) {
                    speakIfEnabled(if (background) "עברתי למסך ברקע" else "חזרתי למסך הראשי")
                }
            }
            next
        }
    }

    override suspend fun openApp(
        query: String,
        current: () -> Boolean,
    ): String {
        checkScreen()
        val targetDisplay = if (isVirtual) activeDisplayId() else Display.DEFAULT_DISPLAY
        val opened =
            inputs.withLock {
                if (!current()) throw SkydiveRejected("cancelled")
                inputGenerationFlow.value += 1L
                try {
                    withContext(Dispatchers.IO) {
                        AppLauncher.launch(app, query, targetDisplay, current)
                    } ?: throw SkydiveRejected("app not found: $query")
                } finally {
                    if (isVirtual) {
                        minVirtualSequence = lastObservedVirtualSequence + 1L
                        virtualLaunchDeadlineNanos = System.nanoTime() + 1_500_000_000L
                    }
                    inputGenerationFlow.value += 1L
                    inputCompleted.trySend(Unit)
                }
            }
        withContext(Dispatchers.Main.immediate) {
            if (!isVirtual && Build.VERSION.SDK_INT >= 26 && overlayProblem == null) {
                lastActionLabel = "פתיחת $opened"
                updateHud(tone = HudTone.ACTING, statusOverride = "פותח $opened")
            }
        }
        return opened
    }

    override suspend fun runLocalAction(
        action: LocalPhoneAction,
        current: () -> Boolean,
    ): String {
        checkScreen()
        val targetDisplay = if (isVirtual) activeDisplayId() else Display.DEFAULT_DISPLAY
        val memoryLookup: (String) -> Pair<String, String>? = { query -> memoryStore?.findPhoneHint(query) }
        val changesScreen =
            action is LocalPhoneAction.Navigate ||
                action is LocalPhoneAction.WhatsApp ||
                action is LocalPhoneAction.Call
        val execute: suspend () -> String = {
            if (!current()) throw SkydiveRejected("cancelled")
            withContext(Dispatchers.IO) {
                when (action) {
                    is LocalPhoneAction.Navigate -> {
                        PhoneShortcuts.navigate(app, action.destination, targetDisplay, current)
                    }

                    is LocalPhoneAction.WhatsApp -> {
                        PhoneShortcuts.openWhatsApp(app, action.recipient, action.message, targetDisplay, memoryLookup, current)
                    }

                    is LocalPhoneAction.Call -> {
                        PhoneShortcuts.callContact(app, action.recipient, memoryLookup, current)
                    }

                    is LocalPhoneAction.Timer -> {
                        PhoneShortcuts.setTimer(app, action.seconds, action.label, current)
                    }

                    is LocalPhoneAction.Alarm -> {
                        PhoneShortcuts.setAlarm(app, action.hour, action.minute, action.label, current)
                    }

                    is LocalPhoneAction.Torch -> {
                        PhoneShortcuts.setTorch(app, action.enabled, current)
                    }

                    is LocalPhoneAction.Volume -> {
                        PhoneShortcuts.adjustVolume(app, action.setting, current)
                    }

                    is LocalPhoneAction.Remember -> {
                        if (!current()) throw SkydiveRejected("cancelled")
                        val store = memoryStore ?: throw SkydiveRejected("memory store unavailable")
                        val saved = store.remember(action.key, action.value) ?: throw SkydiveRejected("invalid memory entry")
                        "Remembered ${saved.key} = ${saved.value}"
                    }

                    is LocalPhoneAction.Forget -> {
                        if (!current()) throw SkydiveRejected("cancelled")
                        val store = memoryStore ?: throw SkydiveRejected("memory store unavailable")
                        if (store.forget(action.key)) "Forgot ${action.key}" else "No saved memory for ${action.key}"
                    }
                }
            }
        }
        val result =
            if (changesScreen) {
                inputs.withLock {
                    if (!current()) throw SkydiveRejected("cancelled")
                    inputGenerationFlow.value += 1L
                    try {
                        execute()
                    } finally {
                        if (isVirtual) {
                            minVirtualSequence = lastObservedVirtualSequence + 1L
                            virtualLaunchDeadlineNanos = System.nanoTime() + 1_500_000_000L
                        }
                        inputGenerationFlow.value += 1L
                        inputCompleted.trySend(Unit)
                    }
                }
            } else {
                execute()
            }
        val hudStatus =
            when (action) {
                is LocalPhoneAction.Navigate -> "מנווט אל ${action.destination}"
                is LocalPhoneAction.WhatsApp -> "פותח ווצאפ אל ${action.recipient}"
                is LocalPhoneAction.Call -> "מתקשר אל ${action.recipient}"
                is LocalPhoneAction.Timer -> "מכוון טיימר"
                is LocalPhoneAction.Alarm -> "מכוון שעון מעורר"
                is LocalPhoneAction.Torch -> if (action.enabled) "מדליק פנס" else "מכבה פנס"
                is LocalPhoneAction.Volume -> "מעדכן עוצמת שמע"
                is LocalPhoneAction.Remember -> "שמרתי בזיכרון: ${action.key}"
                is LocalPhoneAction.Forget -> "מחקתי מהזיכרון: ${action.key}"
            }
        withContext(Dispatchers.Main.immediate) {
            if (!isVirtual && Build.VERSION.SDK_INT >= 26 && overlayProblem == null) {
                lastActionLabel = hudStatus
                updateHud(tone = HudTone.ACTING, statusOverride = hudStatus)
            }
        }
        return result
    }

    private suspend fun resetVisualState() {
        withContext(Dispatchers.Main.immediate) {
            hideOverlays()
            onMicrophoneIssue(null)
            onStreamIssue(null)
            onPreviewFrame(null)
        }
        frameFor = null
        frameStarted = 0L
        captureAfter = -1L
        visibilityFloorMillis = 0L
        sentGeneration = -1L
        lastObservedVirtualSequence = 0L
        minVirtualSequence = 0L
        virtualLaunchDeadlineNanos = 0L
        cursor = null
        streamProblem = null
        microphoneIssue = null
        mediaHealthy = false
        sampleAt = 0L
        lastObservedSentFrames = -1L
        lastVideoCounterKind = 0
        lastProcessedStatsGen = -1L
        resumeStatsGen = -1L
        resumeMinSentFrames = 0L
        staleStatsSamples = 0
        lastFramesAdvancedAt = 0L
        blackSince = 0L
        blackScreenWarning = null
        videoStallLogged = false
        lastActionLabel = null
        activeTone = HudTone.LISTENING
    }

    private suspend fun negotiate(goal: String): SkydiveDisplay {
        val rtcFactory = listening?.factory ?: factory.screenFactory
        try {
            StartupNetwork(app).use { network ->
                retryUnsentOffer {
                    val ready = budget.run("Waiting for the network", 6_000L) { network.awaitReady() }
                    checkScreen()
                    // Only this unsent-offer retry may keep the queue held for the same attempt.
                    val candidate = SkydivePeer(rtcFactory, holdRecording = early?.holding == true)
                    peer = candidate
                    try {
                        val signaling =
                            SkydiveSignaler { offer, text, size, pinch ->
                                activeSignaler.answerWhenReady(offer, text, size, pinch) {
                                    checkScreen()
                                    network.checkCurrent(ready)
                                }
                            }
                        candidate.connect(signaling, goal, display, route.supportsPinch, budget)
                    } catch (error: OfferNotSent) {
                        candidate.close()
                        throw error
                    }
                }
            }
        } catch (_: IOException) {
            throw SkydiveFailure("לא ניתן להגיע ל-Skydive. בדוק את האינטרנט או ה-VPN ונסה שוב.")
        }
        checkScreen()
        if (!peer.connected) throw SkydiveDisconnected()
        if (early?.overflowed == true) throw SkydiveFailure(EARLY_OVERFLOW)
        connecting = false
        if (early?.holding == true) withContext(Dispatchers.Main.immediate) { syncMicrophone() }
        if (silent == null && (goal.isBlank() || dynamicForceTts)) {
            budget.run("מפעיל את המיקרופון", 3_000L) { awaitMicrophone() }
        }
        announceListening = goal.isBlank()
        return display
    }

    private suspend fun prepareScreen(
        candidates: List<ScreenRoute>,
        virtual: Boolean,
    ) {
        val problems = mutableListOf<String>()
        if (!virtual) {
            dismissAssistantSurfaces()
            recoverBackgroundIfNotStarted()
            backgroundSince.filterNotNull().first()
        }
        for (candidate in candidates) {
            val problem = candidate.problem()
            if (problem != null) {
                problems += "${candidate.name}: $problem"
                continue
            }
            if (!candidate.virtualDisplay) {
                checkScreen(allowLocked = false)
                backgroundSince.filterNotNull().first()
            }
            var accepted = false
            try {
                candidate.prepare()
                candidate.capture().use { display = it.display }
                currentCoroutineContext().ensureActive()
                candidate.report(null)
                route = candidate
                accepted = true
                return
            } catch (error: CancellationException) {
                throw error
            } catch (error: CaptureRejected) {
                if (error.secure) throw SkydiveFailure("האפליקציה הנוכחית חוסמת צילום מסך.")
                problems += "${candidate.name} סירב לצלם את המסך."
            } catch (error: Exception) {
                val detail = error.message?.takeIf { it.isNotBlank() } ?: "צילום המסך נכשל."
                candidate.report(detail)
                problems += "${candidate.name}: $detail"
            } finally {
                if (!accepted) withContext(NonCancellable) { runCatching { candidate.release() } }
            }
        }
        throw SkydiveFailure("Freefall לא הצליח לקרוא את המסך. ${problems.joinToString(" ")}")
    }

    private suspend fun awaitMicrophone() {
        if (!isVirtual && backgroundSince.value == null) return
        val before = screenLevel.sampleCount
        withContext(Dispatchers.Main.immediate) { syncMicrophone() }
        while (!userMuted && screenLevel.sampleCount == before) {
            if (!isVirtual && backgroundSince.value == null) return
            if (early?.overflowed == true) throw SkydiveFailure(EARLY_OVERFLOW)
            microphoneProblem?.let { throw SkydiveFailure(it) }
            delay(20)
        }
        if (!userMuted) {
            recordingProblem()?.let { throw SkydiveFailure(it) }
            budget.mark("First microphone buffer received")
        }
    }

    private fun recordingProblem(): String? {
        if (audio.isMicrophoneMute) return "Android has disabled microphone access."
        if (Build.VERSION.SDK_INT >= 29) {
            val captures =
                audio.activeRecordingConfigurations.filter {
                    it.clientAudioSource == LISTENING_AUDIO_SOURCE
                }
            if (captures.isNotEmpty() && captures.all { it.isClientSilenced }) return "Android is silencing Freefall's microphone."
        }
        return null
    }

    override suspend fun stream(): Unit =
        withContext(Dispatchers.Default) {
            val video = ScreenVideo(display, !isVirtual && overlayPermissionGranted(app))
            activeVideo = video
            val pauses =
                if (isVirtual) {
                    null
                } else {
                    launch(Dispatchers.Main.immediate) {
                        backgroundSince.collect { background ->
                            if (background == null) {
                                stopEarlyListening()
                                screenLevel.computeLevel = false
                                peer.listen(false)
                                frameFor = null
                                hideOverlays()
                            }
                        }
                    }
                }
            var missedFrame = false
            var secureMissed = false
            var lastPreviewAt = 0L
            var lastPreviewSequence = Long.MIN_VALUE
            var lastPreviewCursor: ScreenPoint? = null
            var previewActive = false
            var lastSentAt = 0L
            var lastSentVirtualSequence = Long.MIN_VALUE
            var lastSentCursor: ScreenPoint? = null
            var staticFrames = 0
            try {
                while (isActive) {
                    val background =
                        if (isVirtual) {
                            virtualSince
                        } else {
                            backgroundSince.value ?: backgroundSince.filterNotNull().first()
                        }
                    val generation = inputGenerationFlow.first { it % 2L == 0L }
                    var wokeByInput = false
                    while (inputCompleted.tryReceive().isSuccess) {
                        // Drain wakeup already consumed by this post-input capture.
                        wokeByInput = true
                    }
                    if (wokeByInput) staticFrames = 0
                    val started = SystemClock.elapsedRealtime()
                    checkScreen()
                    val capturedHud = hudRegion()
                    val frame =
                        try {
                            route.capture()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: CaptureRejected) {
                            frameFor = null
                            visibilityFloorMillis = System.currentTimeMillis()
                            staticFrames = 0
                            if (error.secure) {
                                if (secureMissed) throw SkydiveFailure("This app protects its screen from capture.")
                                secureMissed = true
                                delay(400)
                                continue
                            }
                            if (missedFrame) throw SkydiveFailure("Portal refused two consecutive screen captures.")
                            missedFrame = true
                            delay(400)
                            continue
                        } catch (error: ShizukuUnavailableException) {
                            val detail = error.message?.takeIf { it.isNotBlank() } ?: ShizukuControlHost.SERVER_STOPPED
                            route.report(detail)
                            throw SkydiveFailure(detail)
                        } catch (error: Exception) {
                            val detail = error.message?.takeIf { it.isNotBlank() } ?: "Screen capture failed."
                            route.report(detail)
                            throw SkydiveFailure("${route.name} stopped providing screen frames.")
                        }
                    missedFrame = false
                    secureMissed = false
                    frame.use {
                        // A layout transition during capture leaves the pixels' HUD bounds ambiguous.
                        if (capturedHud != hudRegion()) return@use
                        currentCoroutineContext().ensureActive()
                        checkScreen()
                        val currentToken = if (isVirtual) virtualSince else backgroundSince.value
                        if (currentToken != background) return@use
                        if (it.display != display) throw SkydiveDisplayChanged()
                        if (inputGeneration == generation && generation % 2L == 0L) {
                            val stamp = it.stamp
                            if (stamp != null) {
                                lastObservedVirtualSequence = stamp.sequence
                                if (!stamp.fresh) {
                                    if (System.nanoTime() - stamp.lastInputNanos > 4_000_000_000L) {
                                        throw SkydiveFailure("The virtual display did not update after input. Restart the session.")
                                    }
                                    return@use
                                }
                                if (stamp.sequence < minVirtualSequence) {
                                    if (System.nanoTime() < virtualLaunchDeadlineNanos) {
                                        return@use
                                    }
                                    lastSentVirtualSequence = Long.MIN_VALUE
                                }
                            }
                            val activeCursor = cursor
                            val forceEncode =
                                !mediaHealthy ||
                                    visibleSinceMillis == null ||
                                    sentGeneration != generation
                            val keepaliveDue = started - lastSentAt >= STATIC_KEEPALIVE_MS
                            val knownUnchangedVirtual =
                                !forceEncode &&
                                    stamp != null &&
                                    stamp.sequence == lastSentVirtualSequence &&
                                    activeCursor == lastSentCursor
                            val changed =
                                if (knownUnchangedVirtual) {
                                    if (keepaliveDue && video.resendCached(peer)) {
                                        lastSentAt = started
                                    }
                                    false
                                } else {
                                    val contentChanged =
                                        video.send(
                                            it.bitmap,
                                            activeCursor,
                                            peer,
                                            capturedHud,
                                            forceEncode = forceEncode,
                                            allowKeepalive = keepaliveDue,
                                        )
                                    if (contentChanged || forceEncode || keepaliveDue) {
                                        lastSentAt = started
                                    }
                                    lastSentCursor = activeCursor
                                    if (stamp != null) lastSentVirtualSequence = stamp.sequence
                                    contentChanged
                                }
                            if (changed) {
                                staticFrames = 0
                            } else if (mediaHealthy && sentGeneration == generation && frameFor == background) {
                                staticFrames = (staticFrames + 1).coerceAtMost(STATIC_BACKOFF_FRAMES)
                            }
                            if (!video.lastFrameBlack || blackScreenWarning == null) {
                                sentGeneration = generation
                            }
                            if (isVirtual) {
                                if (backgroundSince.value == null) {
                                    val previewChanged =
                                        !previewActive ||
                                            stamp == null ||
                                            stamp.sequence != lastPreviewSequence ||
                                            activeCursor != lastPreviewCursor
                                    if (previewChanged && started - lastPreviewAt >= PREVIEW_INTERVAL_MS) {
                                        lastPreviewAt = started
                                        lastPreviewSequence = stamp?.sequence ?: Long.MIN_VALUE
                                        lastPreviewCursor = activeCursor
                                        previewActive = true
                                        onPreviewFrame(
                                            VirtualPreviewFrame(
                                                video.snapshot(it.bitmap),
                                                display.screenWidth,
                                                display.screenHeight,
                                            ),
                                        )
                                    }
                                } else if (previewActive) {
                                    previewActive = false
                                    lastPreviewSequence = Long.MIN_VALUE
                                    lastPreviewCursor = null
                                    onPreviewFrame(null)
                                }
                            }
                            updateStream(background, started, video.lastFrameBlack, lastSentAt)
                        }
                    }
                    val idleBackoff = staticFrames >= STATIC_BACKOFF_FRAMES
                    val period =
                        when (backend) {
                            "portal" -> {
                                if (idleBackoff) 700L else 400L
                            }

                            "accessibility" -> {
                                if (Build.VERSION.SDK_INT >= 35) {
                                    if (idleBackoff) 700L else 350L
                                } else {
                                    1_050L
                                }
                            }

                            else -> {
                                if (idleBackoff) 250L else 100L
                            }
                        }
                    val remaining = period - (SystemClock.elapsedRealtime() - started)
                    if (remaining > 0L) {
                        if (sentGeneration == inputGeneration) {
                            val woken = withTimeoutOrNull(remaining) { inputCompleted.receive() }
                            if (woken != null) staticFrames = 0
                        } else {
                            delay(minOf(remaining, 25L))
                        }
                    }
                }
            } finally {
                pauses?.cancel()
                if (previewActive) onPreviewFrame(null)
                activeVideo = null
                video.close()
            }
        }

    override fun send(event: String) = peer.send(event)

    @Volatile private var sampleAt = 0L
    private var warnAfter = 0L
    private var microphoneIssue: String? = null

    @Volatile private var mediaHealthy = false
    private var lastObservedSentFrames = -1L
    private var lastVideoCounterKind = 0
    private var lastProcessedStatsGen = -1L
    private var resumeStatsGen = -1L
    private var resumeMinSentFrames = 0L
    private var staleStatsSamples = 0
    private var lastFramesAdvancedAt = 0L
    private var blackSince = 0L

    @Volatile private var blackScreenWarning: String? = null
    private var videoStallLogged = false

    private fun videoProgressSample(stats: SkydiveMediaStats?): Pair<Int, Long>? =
        when {
            stats == null -> null
            stats.sentFrames != null -> 1 to stats.sentFrames
            stats.framesEncoded != null -> 2 to stats.framesEncoded
            stats.bytesSent != null -> 3 to stats.bytesSent
            else -> null
        }

    private suspend fun updateStream(
        background: Long,
        now: Long,
        frameIsBlack: Boolean,
        lastVideoPushAt: Long,
    ) {
        frameStarted = now
        val resuming = frameFor != background
        if (resuming) {
            mediaHealthy = false
            resumeStatsGen = peer.mediaStatsGeneration
            val initialProgress = videoProgressSample(peer.mediaStats)
            lastVideoCounterKind = initialProgress?.first ?: 0
            resumeMinSentFrames = initialProgress?.second ?: 0L
            lastObservedSentFrames = initialProgress?.second ?: -1L
            staleStatsSamples = 0
            lastFramesAdvancedAt = now
            videoStallLogged = false
        }
        val previousIssue = microphoneIssue
        val listening = microphoneProblem == null
        val statsGen = peer.mediaStatsGeneration
        val currentStats = peer.mediaStats
        val sentFrames = currentStats?.sentFrames
        val progressSample = videoProgressSample(currentStats)
        if (currentStats != null && statsGen != lastProcessedStatsGen) {
            lastProcessedStatsGen = statsGen
            if (progressSample != null) {
                val (counterKind, videoProgress) = progressSample
                if (counterKind != lastVideoCounterKind) {
                    lastVideoCounterKind = counterKind
                    lastObservedSentFrames = videoProgress
                    resumeMinSentFrames = if (statsGen > resumeStatsGen) 0L else videoProgress
                    lastFramesAdvancedAt = now
                    staleStatsSamples = 0
                    videoStallLogged = false
                } else if (videoProgress > lastObservedSentFrames) {
                    lastObservedSentFrames = videoProgress
                    lastFramesAdvancedAt = now
                    staleStatsSamples = 0
                    videoStallLogged = false
                } else if (lastObservedSentFrames >= 0L && lastVideoPushAt > 0L && now - lastVideoPushAt <= STATIC_KEEPALIVE_MS * 3) {
                    staleStatsSamples++
                }
            }
            val currentProgress = progressSample?.second ?: 0L
            if (!mediaHealthy &&
                statsGen > resumeStatsGen &&
                currentProgress > resumeMinSentFrames &&
                (
                    !listening ||
                        ((currentStats.sentAudioPackets ?: 0L) > 0L && (screenLevel.hasSignal || currentStats.hasAudioSignal == true))
                )
            ) {
                mediaHealthy = true
            }
        }
        if (resuming || now >= sampleAt) {
            sampleAt = now + if (mediaHealthy) HEALTHY_SAMPLE_INTERVAL_MS else 2_000L
            peer.sampleMedia()
            microphoneIssue = microphoneProblem ?: if (!ttsSpeaking) recordingProblem() else null
        }
        if (frameIsBlack) {
            if (blackSince == 0L) {
                blackSince = now
            } else if (now - blackSince >= BLACK_FRAME_WARN_MS && blackScreenWarning == null) {
                Log.w(
                    TAG,
                    "Black screen captured for ${now - blackSince}ms " +
                        "(route=${route.name}, virtual=$isVirtual, display=${display.width}x${display.height}, " +
                        "sentFrames=$sentFrames, encoded=${currentStats?.framesEncoded}, " +
                        "keyFrames=${currentStats?.keyFramesEncoded}, bytes=${currentStats?.bytesSent}, " +
                        "pli=${currentStats?.pliCount}, fir=${currentStats?.firCount})",
                )
                blackScreenWarning = if (isVirtual) BLACK_VIRTUAL_WARNING else BLACK_MAIN_WARNING
            }
        } else {
            if (blackScreenWarning != null) {
                Log.i(TAG, "Screen capture recovered from black screen (route=${route.name}, virtual=$isVirtual)")
                visibilityFloorMillis = System.currentTimeMillis()
            }
            blackSince = 0L
            blackScreenWarning = null
        }
        val videoStalled =
            staleStatsSamples >= 2 &&
                lastVideoPushAt > 0L &&
                now - lastVideoPushAt <= STATIC_KEEPALIVE_MS * 3 &&
                lastFramesAdvancedAt > 0L &&
                now - lastFramesAdvancedAt >= VIDEO_STALL_WARN_MS
        if (videoStalled && !videoStallLogged) {
            videoStallLogged = true
            Log.w(
                TAG,
                "WebRTC video frames stalled for ${now - lastFramesAdvancedAt}ms " +
                    "(route=${route.name}, virtual=$isVirtual, black=$frameIsBlack, " +
                    "sentFrames=$sentFrames, encoded=${currentStats?.framesEncoded}, " +
                    "keyFrames=${currentStats?.keyFramesEncoded}, bytes=${currentStats?.bytesSent}, " +
                    "pli=${currentStats?.pliCount}, fir=${currentStats?.firCount})",
            )
        }
        val problem = microphoneIssue
        val changed = resuming || previousIssue != problem
        if (changed) warnAfter = now + 5_000
        val stats = currentStats?.takeIf { now >= warnAfter }
        val statsProblem = stats?.problem(problem == null, screenLevel.hasSignal)
        val videoWarning =
            blackScreenWarning
                ?: "No video sent".takeIf { videoStalled }
                ?: statsProblem?.takeIf { it == "No video sent" }
        val micWarning =
            if (userMuted) {
                null
            } else {
                problem ?: statsProblem?.takeIf { it != "No video sent" }
            }
        val warning = videoWarning ?: micWarning
        if (!changed && streamProblem == warning) {
            if (hasVisibleFrame) visibleFrameEpoch.value += 1L
            return
        }
        withContext(Dispatchers.Main.immediate) {
            val currentToken = if (isVirtual) virtualSince else backgroundSince.value
            if (currentToken != background) return@withContext
            frameFor = background
            streamProblem = warning
            if (hasVisibleFrame) visibleFrameEpoch.value += 1L
            syncMicrophone()
            onMuteChanged(microphoneProblem != null)
            onMicrophoneIssue(micWarning)
            onStreamIssue(videoWarning)
            val shown = if (isVirtual) false else updateHud(listening = problem == null)
            if (announceListening && (!shown || problem != null) && !isVirtual) {
                val cue = problem?.let(::hebrewStatusText) ?: "Freefall מקשיב. אפשר לקרוא תשובות באפליקציה או בהתראה."
                Toast.makeText(app, cue, Toast.LENGTH_LONG).show()
            }
            announceListening = false
        }
    }

    private fun ensureInkOverlay(): SkydiveInkOverlay? {
        if (Build.VERSION.SDK_INT < 26 || overlayProblem != null) return null
        val existing = inkOverlay
        if (existing != null) return existing
        return SkydiveInkOverlay(
            context = app,
            display = display,
            detail = ::currentDetail,
            occupiedBounds = { hudOverlay?.currentBounds() },
            onOpened = { hudOverlay?.bringToFront() },
        ).also {
            it.setMarksVisible(settings.current.showInk)
            inkOverlay = it
        }
    }

    private fun ensureHudOverlay(): FreefallHudOverlay? {
        if (Build.VERSION.SDK_INT < 26 || overlayProblem != null || !settings.current.floatingPill) return null
        return hudOverlay ?: FreefallHudOverlay(
            context = app,
            actions = hudActions,
            settings = { settings.current },
            loadPosition = settings::loadHudPosition,
            savePosition = settings::saveHudPosition,
            canSwitchDisplay = supportsBackgroundSwitch,
        ).also { hudOverlay = it }
    }

    private fun updateHud(
        listening: Boolean = microphoneProblem == null,
        tone: HudTone = if (streamProblem != null || !listening) HudTone.MUTED_OR_WARN else activeTone,
        statusOverride: String? = null,
    ): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        val initialPlacement = hudOverlay == null
        val hud = ensureHudOverlay() ?: return false
        val status =
            statusOverride
                ?: streamProblem?.let(::hebrewStatusText)
                ?: serviceLabel
                ?: if (listening) "מקשיב" else "מיקרופון כבוי"
        return hud.show(
            status = status,
            tone = tone,
            micActive = listening,
            level = level.takeIf { listening },
            hasWarning = streamProblem != null,
            lastAction = lastActionLabel,
            detail = if (initialPlacement) currentDetail() else null,
        )
    }

    override suspend fun showLabel(text: String?) {
        withContext(Dispatchers.Main.immediate) {
            if (overlayProblem != null) return@withContext
            checkScreen()
            serviceLabel = text
            updateHud()
        }
    }

    override suspend fun showReply(text: String?) {
        val clean = text?.trim()?.takeIf { it.isNotEmpty() } ?: return
        withContext(Dispatchers.Main.immediate) {
            speakIfEnabled(clean)
            if (Build.VERSION.SDK_INT >= 26 && overlayProblem == null) {
                ensureHudOverlay()?.showReplyPeek(clean)
            }
        }
    }

    override suspend fun showStopReason(reason: String) {
        withContext(Dispatchers.Main.immediate) {
            val translated = hebrewStatusText(reason)
            speakIfEnabled(translated)
            if (backgroundSince.value == null) return@withContext
            if (Build.VERSION.SDK_INT >= 26 && overlayPermissionGranted(app)) {
                inkOverlay?.close()
                inkOverlay = null
                val hud =
                    hudOverlay ?: FreefallHudOverlay(
                        context = app,
                        actions = hudActions,
                        settings = { settings.current },
                        loadPosition = settings::loadHudPosition,
                        savePosition = settings::saveHudPosition,
                    ).also { hudOverlay = it }
                keepBannerOnClose = hud.showStopBanner("Freefall נעצר", translated, isError = true)
            } else {
                Toast.makeText(app, translated, Toast.LENGTH_LONG).show()
            }
        }
    }

    override suspend fun showInput(visual: InputVisual) {
        withContext(Dispatchers.Main.immediate) {
            if (Build.VERSION.SDK_INT < 26 || overlayProblem != null) return@withContext
            hudOverlay?.stepAsideFor(visual)
            if (visual is InputVisual.Swipe) {
                val distPx = hypot((visual.end.x - visual.start.x).toDouble(), (visual.end.y - visual.start.y).toDouble())
                if (distPx > 24.0 * density) {
                    inkOverlay?.fadeAndClearMarks()
                }
            } else if (visual is InputVisual.Pinch) {
                inkOverlay?.fadeAndClearMarks()
            }
            if (settings.current.tapFeedback) {
                ensureInkOverlay()?.showInput(visual)
            }
            activeTone = HudTone.ACTING
            lastActionLabel =
                when (visual) {
                    is InputVisual.Tap -> {
                        val verb = if (visual.longPress) "לחיצה ארוכה" else "הקשה"
                        "$verb (${visual.at.x}, ${visual.at.y})"
                    }

                    is InputVisual.Swipe -> {
                        "החלקה (${visual.start.x}, ${visual.start.y}) -> (${visual.end.x}, ${visual.end.y})"
                    }

                    is InputVisual.Pinch -> {
                        val verb = if (visual.zoomIn) "הגדלה" else "הקטנה"
                        val cx = (visual.startA.x + visual.startB.x) / 2
                        val cy = (visual.startA.y + visual.startB.y) / 2
                        "$verb ($cx, $cy)"
                    }
                }
            updateHud(
                tone = HudTone.ACTING,
                statusOverride =
                    when (visual) {
                        is InputVisual.Tap -> if (visual.longPress) "לחיצה ארוכה" else "מקיש"
                        is InputVisual.Swipe -> "מחליק"
                        is InputVisual.Pinch -> if (visual.zoomIn) "מגדיל" else "מקטין"
                    },
            )
        }
    }

    override suspend fun draw(ink: SkydiveInk): String? =
        withContext(Dispatchers.Main.immediate) {
            if (ink == SkydiveInk.Clear) {
                if (Build.VERSION.SDK_INT >= 26) inkOverlay?.apply(ink)
                return@withContext null
            }
            overlayProblem?.let { return@withContext it }
            if (Build.VERSION.SDK_INT < 26) return@withContext "Freefall drawings require Android 8 or later"
            checkScreen()
            val layer = ensureInkOverlay() ?: return@withContext "Android refused the drawing overlay"
            if (layer.apply(ink)) null else "Android refused the drawing overlay"
        }

    override fun moveCursor(
        x: Int,
        y: Int,
    ) {
        cursor = ScreenPoint(x, y)
    }

    override suspend fun perform(
        command: PortalCommand,
        current: () -> Boolean,
    ): Boolean {
        checkScreen()
        if (!peer.connected) throw SkydiveDisconnected()
        if (command.method == "keyboard/input" || command.method == "keyboard/key") {
            withContext(Dispatchers.Main.immediate) {
                if (Build.VERSION.SDK_INT >= 26 && overlayProblem == null) {
                    activeTone = HudTone.ACTING
                    lastActionLabel = if (command.method == "keyboard/input") "מקליד" else "לחיצת מקש"
                    updateHud(tone = HudTone.ACTING, statusOverride = "מקליד")
                }
            }
        }
        try {
            return inputs.withLock {
                checkScreen()
                if (!current() || connecting) return@withLock false
                if (!peer.connected) throw SkydiveDisconnected()
                inputGenerationFlow.value = inputGenerationFlow.value + 1L
                try {
                    val canStillDispatch = {
                        !stopped &&
                            unavailable() == null &&
                            (isVirtual || (!keyguard.isKeyguardLocked && power.isInteractive)) &&
                            current() &&
                            !connecting &&
                            peer.connected
                    }
                    route.transport.command(command, canRetry = canStillDispatch)
                } catch (error: ShizukuUnavailableException) {
                    val detail = error.message?.takeIf { it.isNotBlank() } ?: ShizukuControlHost.SERVER_STOPPED
                    route.report(detail)
                    throw SkydiveFailure(detail, inputUncertain = error.inputUncertain)
                } catch (error: PortalCommandFailure) {
                    val message = formatScreenControlFailure(route.name, error)
                    if (error.recoverable) route.report(message)
                    throw SkydiveFailure(message, inputUncertain = error.dispatched)
                } catch (error: IOException) {
                    val raw = error.message?.trim()?.takeIf { it.isNotEmpty() }
                    val detail =
                        if (raw != null) {
                            "${route.name} lost contact during input ($raw). Check the screen before retrying."
                        } else {
                            "${route.name} stopped responding during input. Check the screen before retrying."
                        }
                    route.report(detail)
                    throw SkydiveFailure(detail, inputUncertain = true)
                } finally {
                    inputGenerationFlow.value = inputGenerationFlow.value + 1L
                    inputCompleted.trySend(Unit)
                }
            }
        } finally {
            withContext(Dispatchers.Main.immediate) {
                activeTone = HudTone.LISTENING
                if (Build.VERSION.SDK_INT >= 26 && overlayProblem == null) {
                    updateHud(tone = if (microphoneProblem == null && streamProblem == null) HudTone.LISTENING else HudTone.MUTED_OR_WARN)
                }
            }
        }
    }

    override suspend fun close() {
        onPreviewFrame(null)
        withContext(Dispatchers.Main.immediate) {
            deactivate()
            hideOverlays(keepBanner = keepBannerOnClose)
        }
        if (::route.isInitialized) {
            try {
                route.release()
            } catch (error: Exception) {
                Log.w("FreefallSession", "Could not release screen control", error)
            }
        }
        withContext(Dispatchers.IO) {
            try {
                if (::peer.isInitialized) peer.close()
            } finally {
                listening?.close()
            }
        }
    }

    private companion object {
        const val TAG = "FreefallSession"
        const val EARLY_GATE_POLL_MS = 100L
        const val EARLY_OVERFLOW = "החיבור ארך יותר מדי והשמע שנקלט בזמן ההמתנה נמחק. נסה שוב."
        const val PREVIEW_INTERVAL_MS = 140L
        const val HEALTHY_SAMPLE_INTERVAL_MS = 5_000L
        const val STATIC_KEEPALIVE_MS = 1_000L
        const val STATIC_BACKOFF_FRAMES = 10
        const val BLACK_FRAME_WARN_MS = 2_000L
        const val VIDEO_STALL_WARN_MS = 12_000L
        const val BLACK_MAIN_WARNING = "המסך שנלכד שחור (ייתכן שהאפליקציה חוסמת צילום מסך)"
        const val BLACK_VIRTUAL_WARNING = "המסך הווירטואלי שחור (אפליקציה מוגנת או שאין אפליקציה פתוחה ברקע)"
    }
}

internal fun formatScreenControlFailure(
    routeName: String,
    error: PortalCommandFailure,
): String {
    val detail = error.detail.trim().ifBlank { "unknown error" }
    val isShizuku = routeName == "shizuku" || routeName == "shizuku-virtual"
    return when {
        isShizuku && error.dispatched -> {
            "Screen control could not finish the gesture ($detail). Check the screen, and restart Shizuku if taps keep failing."
        }

        !isShizuku && error.dispatched -> {
            "Screen control reported an error ($detail). Check the screen before retrying."
        }

        !error.recoverable -> {
            "Screen control refused the command: $detail."
        }

        isShizuku && error.repaired -> {
            "Screen control failed ($detail) even after restarting Freefall's Shizuku helper. Open Shizuku and restart it, then try again."
        }

        isShizuku -> {
            "Screen control failed ($detail). Try restarting Freefall's Shizuku helper or restarting Shizuku."
        }

        else -> {
            "Screen control refused the command ($detail). Check $routeName and try again."
        }
    }
}

/** Physical screen rectangle with exclusive right and bottom edges. */
internal data class ScreenRegion(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

internal object FrameDiff {
    /** Compare the app content on a full-size luma or subsampled chroma plane. */
    fun sameContent(
        a: ByteBuffer,
        b: ByteBuffer,
        display: SkydiveDisplay,
        stride: Int,
        subsampling: Int,
        ignored: List<ScreenRegion>,
    ): Boolean {
        if (a == b) return true
        val width = (display.width + subsampling - 1) / subsampling
        val height = (display.height + subsampling - 1) / subsampling
        val masks =
            ignored.map {
                ScreenRegion(
                    it.left * width / display.screenWidth,
                    it.top * height / display.screenHeight,
                    (it.right * width + display.screenWidth - 1) / display.screenWidth,
                    (it.bottom * height + display.screenHeight - 1) / display.screenHeight,
                )
            }
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                val offset = y * stride + x
                if (x + 8 <= width && a.getLong(offset) == b.getLong(offset)) {
                    x += 8
                    continue
                }
                if (a.get(offset) != b.get(offset) &&
                    masks.none { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
                ) {
                    return false
                }
                x++
            }
        }
        return true
    }

    /** Full byte-exact RGBA comparison with zero allocations; catches any single-pixel change. */
    fun sameRgba(
        a: ByteBuffer,
        b: ByteBuffer,
        byteCount: Int,
    ): Boolean {
        var offset = 0
        val longLimit = byteCount - 7
        while (offset < longLimit) {
            if (a.getLong(offset) != b.getLong(offset)) return false
            offset += 8
        }
        while (offset < byteCount) {
            if (a.get(offset) != b.get(offset)) return false
            offset++
        }
        return true
    }

    /**
     * Fast 8x8 interior grid check to detect solid-black captures (e.g. FLAG_SECURE under Shizuku
     * or empty virtual display), ignoring Freefall's own HUD overlay bounds and drawn cursor circle.
     */
    fun isMostlyBlack(
        rgba: ByteBuffer,
        display: SkydiveDisplay,
        ignoredHud: ScreenRegion? = null,
        ignoredPointer: ScreenPoint? = null,
    ): Boolean {
        val width = display.width
        val height = display.height
        if (width <= 0 || height <= 0) return false
        val rowBytes = width * 4
        if (rgba.capacity() < rowBytes * height) return false
        val hudMask =
            ignoredHud?.let {
                ScreenRegion(
                    (it.left * width / display.screenWidth - 2).coerceAtLeast(0),
                    (it.top * height / display.screenHeight - 2).coerceAtLeast(0),
                    ((it.right * width + display.screenWidth - 1) / display.screenWidth + 2).coerceAtMost(width),
                    ((it.bottom * height + display.screenHeight - 1) / display.screenHeight + 2).coerceAtMost(height),
                )
            }
        val minX = (width * 8) / 100
        val maxX = ((width * 92) / 100).coerceAtLeast(minX)
        val minY = (height * 10) / 100
        val maxY = ((height * 90) / 100).coerceAtLeast(minY)
        val grid = 8
        var checked = 0
        for (gy in 0 until grid) {
            val y = minY + (maxY - minY) * gy / (grid - 1)
            val rowOffset = y * rowBytes
            for (gx in 0 until grid) {
                val x = minX + (maxX - minX) * gx / (grid - 1)
                if (hudMask != null && x >= hudMask.left && x < hudMask.right && y >= hudMask.top && y < hudMask.bottom) {
                    continue
                }
                if (ignoredPointer != null) {
                    val dx = x - ignoredPointer.x
                    val dy = y - ignoredPointer.y
                    if (dx * dx + dy * dy <= CURSOR_MASK_RADIUS_SQ) continue
                }
                checked++
                val offset = rowOffset + x * 4
                val r = rgba.get(offset).toInt() and 0xFF
                val g = rgba.get(offset + 1).toInt() and 0xFF
                val b = rgba.get(offset + 2).toInt() and 0xFF
                if (r > BLACK_CHANNEL_MAX || g > BLACK_CHANNEL_MAX || b > BLACK_CHANNEL_MAX) {
                    return false
                }
            }
        }
        return checked > 0
    }

    private const val BLACK_CHANNEL_MAX = 8
    private const val CURSOR_MASK_RADIUS_SQ = 12 * 12
}

/** Bounds and pixels belong to the same capture, even if the live HUD has since changed. */
internal class CapturedScreen(
    val buffer: JavaI420Buffer,
    val hud: ScreenRegion?,
) {
    fun matches(
        other: CapturedScreen,
        display: SkydiveDisplay,
        statusBar: ScreenRegion,
    ): Boolean {
        val ignored = listOfNotNull(statusBar, hud, other.hud)
        val next = other.buffer
        return FrameDiff.sameContent(buffer.dataY, next.dataY, display, next.strideY, 1, ignored) &&
            FrameDiff.sameContent(buffer.dataU, next.dataU, display, next.strideU, 2, ignored) &&
            FrameDiff.sameContent(buffer.dataV, next.dataV, display, next.strideV, 2, ignored)
    }
}

private class ScreenVideo(
    private val display: SkydiveDisplay,
    private val placeText: Boolean,
) {
    private val rowBytes = display.width * 4
    private val byteCount = rowBytes * display.height
    private var image: Bitmap? = null
    private var canvas: Canvas? = null
    private val destRect = Rect(0, 0, display.width, display.height)
    private val rgba = ByteBuffer.allocateDirect(byteCount)
    private var lastRgba: ByteBuffer? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val lumaLock = Any()
    private var cachedFrame: CapturedScreen? = null
    private var cachedDetail: ScreenDetail? = null
    private var imageUpToDate = false
    private var hasLastFrame = false
    private var lastPointer: ScreenPoint? = null

    @Volatile var lastFrameBlack: Boolean = false
        private set

    /**
     * Encodes and sends [bitmap], or skips/reuses the cached I420 frame only when [!forceEncode]
     * and every pixel + cursor match byte-for-byte. Returns true if the frame content changed.
     */
    fun send(
        bitmap: Bitmap,
        pointer: ScreenPoint?,
        peer: SkydivePeer,
        capturedHud: ScreenRegion?,
        forceEncode: Boolean = true,
        allowKeepalive: Boolean = false,
    ): Boolean {
        val directCopy =
            pointer == null &&
                bitmap.width == display.width &&
                bitmap.height == display.height &&
                bitmap.config == Bitmap.Config.ARGB_8888 &&
                bitmap.rowBytes == rowBytes
        rgba.clear()
        if (directCopy) {
            imageUpToDate = false
            bitmap.copyPixelsToBuffer(rgba)
        } else {
            val target = image ?: createBitmap(display.width, display.height).also { image = it }
            val drawCanvas = canvas ?: Canvas(target).also { canvas = it }
            drawCanvas.drawBitmap(bitmap, null, destRect, null)
            pointer?.let {
                paint.color = Color.BLACK
                paint.strokeWidth = 4f
                drawCanvas.drawCircle(it.x.toFloat(), it.y.toFloat(), 7f, paint)
                paint.color = Color.WHITE
                paint.strokeWidth = 2f
                drawCanvas.drawCircle(it.x.toFloat(), it.y.toFloat(), 7f, paint)
            }
            imageUpToDate = true
            target.copyPixelsToBuffer(rgba)
        }
        val prev = lastRgba
        val unchanged =
            !forceEncode &&
                hasLastFrame &&
                prev != null &&
                pointer == lastPointer &&
                cachedFrame != null && cachedFrame?.hud == capturedHud &&
                FrameDiff.sameRgba(rgba, prev, byteCount)
        if (unchanged) {
            if (allowKeepalive) resendCached(peer)
            return false
        }
        lastFrameBlack = FrameDiff.isMostlyBlack(rgba, display, capturedHud, pointer)
        val snapshotBuffer = prev ?: ByteBuffer.allocateDirect(byteCount).also { lastRgba = it }
        rgba.clear()
        snapshotBuffer.clear()
        snapshotBuffer.put(rgba)
        rgba.rewind()
        val buffer = JavaI420Buffer.allocate(display.width, display.height)
        try {
            YuvHelper.ABGRToI420(
                rgba,
                rowBytes,
                buffer.dataY,
                buffer.strideY,
                buffer.dataU,
                buffer.strideU,
                buffer.dataV,
                buffer.strideV,
                display.width,
                display.height,
            )
        } catch (error: Throwable) {
            buffer.release()
            throw error
        }
        synchronized(lumaLock) {
            cachedFrame?.buffer?.release()
            cachedFrame = CapturedScreen(buffer, capturedHud)
            cachedDetail = null
        }
        lastPointer = pointer
        hasLastFrame = true
        buffer.retain()
        val frame = VideoFrame(buffer, 0, System.nanoTime())
        try {
            peer.frame(frame)
        } finally {
            frame.release()
        }
        return true
    }

    fun retainFrame(): CapturedScreen? = synchronized(lumaLock) { cachedFrame?.also { it.buffer.retain() } }

    fun matches(
        previous: CapturedScreen,
        statusBar: ScreenRegion,
    ): Boolean {
        val current = retainFrame() ?: return false
        try {
            return previous.matches(current, display, statusBar)
        } finally {
            current.buffer.release()
        }
    }

    fun resendCached(peer: SkydivePeer): Boolean {
        val buffer = retainFrame()?.buffer ?: return false
        val frame = VideoFrame(buffer, 0, System.nanoTime())
        try {
            peer.frame(frame)
        } finally {
            frame.release()
        }
        return true
    }

    fun detail(): ScreenDetail? =
        synchronized(lumaLock) {
            if (!placeText) return null
            cachedDetail?.let { return it }
            val buffer = cachedFrame?.buffer ?: return null
            ScreenDetail(display, buffer.dataY.duplicate(), buffer.strideY).also { cachedDetail = it }
        }

    fun snapshot(source: Bitmap): Bitmap {
        val rendered = image
        val origin = if (imageUpToDate && rendered != null) rendered else source
        return checkNotNull(origin.copy(Bitmap.Config.ARGB_8888, false))
    }

    fun close() {
        synchronized(lumaLock) {
            cachedFrame?.buffer?.release()
            cachedFrame = null
            cachedDetail = null
        }
        lastRgba = null
        hasLastFrame = false
        lastFrameBlack = false
        image?.recycle()
        image = null
        canvas = null
    }
}
