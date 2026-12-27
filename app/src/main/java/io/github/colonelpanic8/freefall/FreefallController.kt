package io.github.colonelpanic8.freefall

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.widget.Toast
import androidx.core.content.ContextCompat
import io.github.colonelpanic8.freefall.assistant.AssistantCuePlayer
import io.github.colonelpanic8.freefall.assistant.AssistantCueTracker
import io.github.colonelpanic8.freefall.assistant.HeadsetRequest
import io.github.colonelpanic8.freefall.auth.ChatGptAccount
import io.github.colonelpanic8.freefall.auth.ChatGptAccountStore
import io.github.colonelpanic8.freefall.auth.ChatGptSignIn
import io.github.colonelpanic8.freefall.auth.SignInState
import io.github.colonelpanic8.freefall.auth.SubscriptionAccess
import io.github.colonelpanic8.freefall.control.AccessibilityScreenTransport
import io.github.colonelpanic8.freefall.control.FreefallAccessibilityService
import io.github.colonelpanic8.freefall.control.PortalClient
import io.github.colonelpanic8.freefall.control.PortalHealth
import io.github.colonelpanic8.freefall.control.ScreenControlStatus
import io.github.colonelpanic8.freefall.control.ScreenPoint
import io.github.colonelpanic8.freefall.control.ScreenPrimitives
import io.github.colonelpanic8.freefall.control.ScreenRouteStatus
import io.github.colonelpanic8.freefall.control.ShizukuControlHost
import io.github.colonelpanic8.freefall.control.ShizukuRouteTracker
import io.github.colonelpanic8.freefall.data.AppUpdateChecker
import io.github.colonelpanic8.freefall.data.AvailableUpdate
import io.github.colonelpanic8.freefall.data.FreefallMemoryStore
import io.github.colonelpanic8.freefall.data.FreefallSettings
import io.github.colonelpanic8.freefall.data.TtsMode
import io.github.colonelpanic8.freefall.notifications.FreefallNotificationListener
import io.github.colonelpanic8.freefall.service.FreefallService
import io.github.colonelpanic8.freefall.service.NotificationSnapshot
import io.github.colonelpanic8.freefall.service.ServiceCoverage
import io.github.colonelpanic8.freefall.skydive.AndroidSkydiveSession
import io.github.colonelpanic8.freefall.skydive.PhoneActionStep
import io.github.colonelpanic8.freefall.skydive.ScreenRoute
import io.github.colonelpanic8.freefall.skydive.ScreenWebRtcFactory
import io.github.colonelpanic8.freefall.skydive.SessionOutcome
import io.github.colonelpanic8.freefall.skydive.SessionPhase
import io.github.colonelpanic8.freefall.skydive.SessionResult
import io.github.colonelpanic8.freefall.skydive.SkydiveAgent
import io.github.colonelpanic8.freefall.skydive.SkydiveFailure
import io.github.colonelpanic8.freefall.skydive.SkydiveSignaling
import io.github.colonelpanic8.freefall.skydive.StartupBudget
import io.github.colonelpanic8.freefall.skydive.VirtualPreviewFrame
import io.github.colonelpanic8.freefall.skydive.overlay.ConfirmationPrompt
import io.github.colonelpanic8.freefall.skydive.overlay.overlayPermissionGranted
import io.github.colonelpanic8.freefall.ui.hebrewStatusText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

enum class SessionMode {
    SCREEN_SHARE,
    VOICE_ASSISTANT,
}

internal data class SessionProfile(
    val mode: SessionMode,
    val virtualDisplay: Boolean,
    val forceLiveMic: Boolean,
    val forceTts: Boolean,
    val headset: HeadsetRequest? = null,
    val fromAssistant: Boolean = false,
)

internal sealed interface DisplayDecision {
    data object Virtual : DisplayDecision

    data object Main : DisplayDecision

    data class Blocked(
        val reason: String,
    ) : DisplayDecision
}

internal enum class ShizukuPresence {
    READY,
    INSTALLED_STOPPED,
    NOT_INSTALLED,
    UNKNOWN,
}

internal object DisplaySelectionLogic {
    const val VIRTUAL_UNAVAILABLE =
        "מסך ברקע מופעל כברירת מחדל אך Shizuku אינו זמין כרגע. הפעל את Shizuku או כבה 'מסך ברקע כברירת מחדל' בהגדרות."
    const val ASSISTANT_SHIZUKU_REQUIRED =
        "מצב עוזר קולי במסך ברקע מופעל אך Shizuku אינו זמין כרגע. הפעל את Shizuku או כבה 'מסך ברקע ללא ידיים' בהגדרות."
    const val SHIZUKU_CHECKING = "בודק את זמינות Shizuku… נסה שוב בעוד רגע."

    fun shizukuPresence(
        virtualDisplaySupported: Boolean,
        shizukuAccess: String?,
    ): ShizukuPresence =
        when {
            !virtualDisplaySupported -> ShizukuPresence.NOT_INSTALLED
            shizukuAccess == null -> ShizukuPresence.UNKNOWN
            shizukuAccess == ShizukuControlHost.ALLOWED -> ShizukuPresence.READY
            shizukuAccess == ShizukuControlHost.NOT_INSTALLED -> ShizukuPresence.NOT_INSTALLED
            else -> ShizukuPresence.INSTALLED_STOPPED
        }

    fun forStandardSession(
        wantsVirtualDefault: Boolean,
        virtualDisplaySupported: Boolean,
        shizukuPresence: ShizukuPresence,
    ): DisplayDecision {
        if (!wantsVirtualDefault) return DisplayDecision.Main
        if (!virtualDisplaySupported) return DisplayDecision.Blocked(VIRTUAL_UNAVAILABLE)
        return when (shizukuPresence) {
            ShizukuPresence.READY -> DisplayDecision.Virtual
            ShizukuPresence.UNKNOWN -> DisplayDecision.Blocked(SHIZUKU_CHECKING)
            ShizukuPresence.INSTALLED_STOPPED, ShizukuPresence.NOT_INSTALLED -> DisplayDecision.Blocked(VIRTUAL_UNAVAILABLE)
        }
    }

    fun forAssistantLaunch(
        wantsVirtualDefault: Boolean,
        handsFree: Boolean,
        virtualDisplaySupported: Boolean,
        shizukuPresence: ShizukuPresence,
        mainRouteReady: Boolean,
        locked: Boolean,
    ): DisplayDecision {
        if (locked) {
            if (!virtualDisplaySupported) {
                return DisplayDecision.Blocked("Locked assistant mode requires Android 13 or later with Shizuku.")
            }
            if (!handsFree && !wantsVirtualDefault) {
                return DisplayDecision.Blocked(
                    "Enable Voice assistant mode or Virtual display in Freefall settings to use Freefall while locked.",
                )
            }
            return when (shizukuPresence) {
                ShizukuPresence.READY -> DisplayDecision.Virtual
                ShizukuPresence.UNKNOWN -> DisplayDecision.Blocked(SHIZUKU_CHECKING)
                else -> DisplayDecision.Blocked(ASSISTANT_SHIZUKU_REQUIRED)
            }
        }
        if (wantsVirtualDefault) {
            if (!virtualDisplaySupported) return DisplayDecision.Blocked(VIRTUAL_UNAVAILABLE)
            return when (shizukuPresence) {
                ShizukuPresence.READY -> DisplayDecision.Virtual
                ShizukuPresence.UNKNOWN -> DisplayDecision.Blocked(SHIZUKU_CHECKING)
                else -> DisplayDecision.Blocked(VIRTUAL_UNAVAILABLE)
            }
        }
        if (handsFree && virtualDisplaySupported) {
            when (shizukuPresence) {
                ShizukuPresence.READY -> return DisplayDecision.Virtual
                ShizukuPresence.UNKNOWN -> return DisplayDecision.Blocked(SHIZUKU_CHECKING)
                ShizukuPresence.INSTALLED_STOPPED -> return DisplayDecision.Blocked(ASSISTANT_SHIZUKU_REQUIRED)
                ShizukuPresence.NOT_INSTALLED -> Unit
            }
        }
        if (mainRouteReady) return DisplayDecision.Main
        return DisplayDecision.Blocked("Voice assistant requires Android 13 or later with Shizuku.")
    }
}

sealed interface AssistantLaunchResult {
    data class Started(
        val virtualDisplay: Boolean,
        val assistantMode: Boolean = false,
    ) : AssistantLaunchResult

    data object AlreadyActive : AssistantLaunchResult

    data class NeedsSetup(
        val reason: String,
    ) : AssistantLaunchResult
}

enum class SessionLifecycle { IDLE, STARTING, RUNNING, STOPPING }

data class SessionUiState(
    val lifecycle: SessionLifecycle = SessionLifecycle.IDLE,
    val virtualDisplay: Boolean = false,
    val assistantMode: Boolean = false,
    val fromAssistant: Boolean = false,
    val earlyListening: Boolean = false,
    val phase: SessionPhase = SessionPhase.CONNECTING,
    val statusLine: String = "",
    val latestReply: String? = null,
    val steps: List<PhoneActionStep> = emptyList(),
    val effects: Int = 0,
    val micMuted: Boolean = false,
    val speaking: Boolean = false,
    val lastResult: SessionResult? = null,
    val errorBanner: String? = null,
    val micIssue: String? = null,
    val streamIssue: String? = null,
) {
    val active get() = lifecycle == SessionLifecycle.STARTING || lifecycle == SessionLifecycle.RUNNING
    val canInterrupt get() =
        lifecycle == SessionLifecycle.RUNNING &&
            (speaking || phase == SessionPhase.ACTING || phase == SessionPhase.THINKING)
}

private class SessionAttempt(
    val profile: SessionProfile,
    host: ShizukuControlHost?,
    allowSharedWake: Boolean,
) {
    val id = SystemClock.elapsedRealtimeNanos()

    @Volatile var display: ShizukuControlHost.VirtualControl? =
        if (profile.virtualDisplay) host?.VirtualControl(id, allowSharedWake) else null
    var agent: SkydiveAgent? = null
    var session: AndroidSkydiveSession? = null
    var muted = false
    var releaseHeadset: (() -> Unit)? = null
    val followUps = mutableListOf<String>()
    lateinit var job: Job

    fun clearHeadsetRoute() {
        val release = releaseHeadset ?: return
        releaseHeadset = null
        release()
    }
}

class FreefallController(
    private val app: Context,
    val settings: FreefallSettings,
    val memoryStore: FreefallMemoryStore,
    val accountStore: ChatGptAccountStore,
    val shizukuHost: ShizukuControlHost?,
    private val webRtcFactory: ScreenWebRtcFactory,
    val backgroundSince: StateFlow<Long?>,
    private val recoverBackgroundIfNotStarted: () -> Unit = {},
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sharedHttp by lazy { OkHttpClient() }
    private val updateChecker = AppUpdateChecker(app) { sharedHttp }
    val availableUpdate: StateFlow<AvailableUpdate?> = updateChecker.availableUpdate
    private val signInHelper = ChatGptSignIn(save = accountStore::save)
    private var signInJob: Job? = null

    internal val confirmation = MutableStateFlow<ConfirmationPrompt?>(null)
    private val mutableSession = MutableStateFlow(SessionUiState())
    val sessionState: StateFlow<SessionUiState> = mutableSession.asStateFlow()

    private val mutableScreenControl = MutableStateFlow(ScreenControlStatus())
    val screenControl: StateFlow<ScreenControlStatus> = mutableScreenControl.asStateFlow()

    private val mutableVirtualPreview = MutableStateFlow<VirtualPreviewFrame?>(null)
    val virtualPreview: StateFlow<VirtualPreviewFrame?> = mutableVirtualPreview.asStateFlow()

    val account: StateFlow<ChatGptAccount?> = accountStore.account
    val signInState: StateFlow<SignInState> = signInHelper.state
    val virtualDisplaySupported: Boolean get() = shizukuHost != null && Build.VERSION.SDK_INT >= 33

    @Volatile private var current: SessionAttempt? = null
    private var lastAttemptId = 0L
    private val activeProfile get() = current?.profile
    private val keyguard = checkNotNull(app.getSystemService(KeyguardManager::class.java))
    private val power = checkNotNull(app.getSystemService(PowerManager::class.java))
    private val routeTracker = ShizukuRouteTracker()
    private val accessibilityTransport = AccessibilityScreenTransport()
    private var virtualDisplayStatus: String? = null
    private var refreshJob: Job? = null
    private var cachedPortalClientPort: Int = -1
    private var cachedPortalClient: PortalClient? = null
    private val assistantSurfaces = LinkedHashMap<Any, () -> Unit>()
    private val mutableAssistantVisible = MutableStateFlow(false)

    internal fun registerAssistantSurface(
        token: Any,
        dismiss: () -> Unit,
    ) {
        synchronized(assistantSurfaces) {
            assistantSurfaces[token] = dismiss
            mutableAssistantVisible.value = assistantSurfaces.isNotEmpty()
        }
    }

    internal fun unregisterAssistantSurface(token: Any) {
        synchronized(assistantSurfaces) {
            assistantSurfaces.remove(token)
            mutableAssistantVisible.value = assistantSurfaces.isNotEmpty()
        }
    }

    private suspend fun dismissAssistantSurfaces() {
        repeat(2) { attemptIndex ->
            val dismissers =
                synchronized(assistantSurfaces) {
                    assistantSurfaces.values.toList()
                }
            if (dismissers.isEmpty()) return
            withContext(Dispatchers.Main.immediate) {
                for (dismiss in dismissers) {
                    try {
                        dismiss()
                    } catch (error: RuntimeException) {
                        Log.w(TAG, "Assistant surface dismissal failed", error)
                    }
                }
            }
            val waitMs = if (attemptIndex == 0) 1_500L else 800L
            val cleared = withTimeoutOrNull(waitMs) { mutableAssistantVisible.first { !it } } != null
            if (cleared) {
                // Let WindowManager finish removing the FLAG_SECURE translucent surface before capturing Display 0.
                delay(80L)
                return
            }
            Log.w(TAG, "Assistant surface still registered after dismissal attempt ${attemptIndex + 1}")
        }
    }

    init {
        shizukuHost?.setOnAccessChanged(::refreshScreenControl)
        refreshScreenControl()
        scope.launch {
            combine(mutableSession, settings.state, FreefallAccessibilityService.connected) { session, prefs, connected ->
                connected && prefs.volumeInterrupt && session.lifecycle == SessionLifecycle.RUNNING
            }.collect { enabled ->
                FreefallAccessibilityService.activeService()?.listenForVolumeShortcut(enabled)
            }
        }
        val cues = AssistantCueTracker()
        val player = AssistantCuePlayer()
        scope.launch { mutableSession.collect { state -> cues.next(state)?.let(player::play) } }
        scope.launch {
            FreefallAccessibilityService.connected.collect { refreshScreenControl() }
        }
        scope.launch {
            combine(mutableSession, backgroundSince, settings.state, confirmation) { _, _, _, _ -> }.collect {
                FreefallService.refreshIfRunning()
            }
        }
    }

    fun checkForUpdatesIfDue() {
        scope.launch { updateChecker.checkIfDue() }
    }

    fun dismissUpdate() = updateChecker.dismiss()

    fun refreshScreenControl() {
        refreshJob?.cancel()
        refreshJob =
            scope.launch {
                val access = shizukuHost?.accessStatus()
                val recovered = routeTracker.onAccessUpdated(access)
                if (recovered && mutableSession.value.errorBanner?.let(ShizukuControlHost::startsWithAccessStatusMessage) == true) {
                    mutableSession.value = mutableSession.value.copy(errorBanner = null)
                }
                val routes =
                    settings.current.backends.map { id ->
                        when (id) {
                            "portal" -> probePortalRoute()
                            "accessibility" -> probeAccessibilityRoute()
                            else -> probeShizukuRoute(access)
                        }
                    }
                mutableScreenControl.value = ScreenControlStatus(routes, access, virtualDisplayStatus)
            }
    }

    fun openAccessibilitySettings() {
        if (!FreefallAccessibilityService.openSettings(app)) {
            Toast.makeText(app, "לא ניתן לפתוח את הגדרות הנגישות.", Toast.LENGTH_LONG).show()
        }
    }

    fun startSignIn() {
        if (signInJob?.isActive == true) return
        signInJob = scope.launch { signInHelper.run() }
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        signInJob = null
        signInHelper.reset()
    }

    fun signOut() {
        cancelSignIn()
        endSession()
        accountStore.clear()
        memoryStore.clear()
        settings.setCustomInstructions("")
    }

    fun requestShizukuAccess() {
        val host = shizukuHost ?: return
        scope.launch {
            val result = host.requestAccess()
            if (result == ShizukuControlHost.ALLOWED) {
                routeTracker.clearShizuku()
                mutableSession.value = mutableSession.value.copy(errorBanner = null)
            } else {
                if (host.accessStatus() == ShizukuControlHost.ALLOWED) {
                    routeTracker.report("shizuku", result)
                }
                mutableSession.value = mutableSession.value.copy(errorBanner = result)
                Toast.makeText(app, hebrewStatusText(result), Toast.LENGTH_LONG).show()
                if (result == ShizukuControlHost.SERVER_STOPPED) {
                    host.openShizukuApp()
                }
            }
            refreshScreenControl()
        }
    }

    fun openShizukuApp() {
        val host = shizukuHost ?: return
        if (!host.openShizukuApp()) {
            mutableSession.value = mutableSession.value.copy(errorBanner = ShizukuControlHost.NOT_INSTALLED)
            Toast.makeText(app, hebrewStatusText(ShizukuControlHost.NOT_INSTALLED), Toast.LENGTH_LONG).show()
        }
    }

    fun restartShizukuHelper() {
        val host = shizukuHost ?: return
        scope.launch {
            val outcome = runCatching { host.restartHelper() }
            if (outcome.isSuccess) {
                routeTracker.clearShizuku()
                mutableSession.value = mutableSession.value.copy(errorBanner = null)
                Toast.makeText(app, "שירות העזר של Shizuku אותחל מחדש.", Toast.LENGTH_SHORT).show()
            } else {
                val message = outcome.exceptionOrNull()?.message ?: ShizukuControlHost.SERVER_STOPPED
                if (host.accessStatus() == ShizukuControlHost.ALLOWED) {
                    routeTracker.report("shizuku", message)
                } else {
                    routeTracker.clearShizuku()
                }
                mutableSession.value = mutableSession.value.copy(errorBanner = message)
                Toast.makeText(app, hebrewStatusText(message), Toast.LENGTH_LONG).show()
                if (message == ShizukuControlHost.SERVER_STOPPED) {
                    host.openShizukuApp()
                }
            }
            refreshScreenControl()
        }
    }

    fun clearErrorBanner() {
        mutableSession.value = mutableSession.value.copy(errorBanner = null)
    }

    fun showSetupError(reason: String) {
        if (!mutableSession.value.active) {
            mutableSession.value = mutableSession.value.copy(errorBanner = reason)
        }
    }

    private fun currentShizukuPresence(): ShizukuPresence {
        val cached = mutableScreenControl.value.shizukuAccess
        if (cached == null && virtualDisplaySupported && shizukuHost?.isLiveReady() == true) {
            return ShizukuPresence.READY
        }
        return DisplaySelectionLogic.shizukuPresence(virtualDisplaySupported, cached)
    }

    fun startOrFollowUp(
        prompt: String?,
        returnToSharedApp: () -> Unit,
    ) {
        val clean = prompt?.trim().orEmpty()
        if (followUp(clean, returnToSharedApp)) return
        val decision =
            DisplaySelectionLogic.forStandardSession(
                wantsVirtualDefault = settings.current.virtualDisplay,
                virtualDisplaySupported = virtualDisplaySupported,
                shizukuPresence = currentShizukuPresence(),
            )
        val useVirtual =
            when (decision) {
                DisplayDecision.Virtual -> {
                    true
                }

                DisplayDecision.Main -> {
                    false
                }

                is DisplayDecision.Blocked -> {
                    mutableSession.value = mutableSession.value.copy(errorBanner = decision.reason)
                    return
                }
            }
        val profile =
            SessionProfile(
                mode = SessionMode.SCREEN_SHARE,
                virtualDisplay = useVirtual,
                forceLiveMic = false,
                forceTts = false,
            )
        startSession(clean, profile, returnToSharedApp)
    }

    fun startVoiceAssistant(
        prompt: String? = null,
        returnToSharedApp: () -> Unit = {},
    ) {
        val clean = prompt?.trim().orEmpty()
        if (followUp(clean, returnToSharedApp)) return
        val mainRouteReady =
            mutableScreenControl.value.ready ||
                FreefallAccessibilityService.isRunning ||
                shizukuHost?.isLiveReady() == true
        val decision =
            DisplaySelectionLogic.forAssistantLaunch(
                wantsVirtualDefault = settings.current.virtualDisplay,
                handsFree = true,
                virtualDisplaySupported = virtualDisplaySupported,
                shizukuPresence = currentShizukuPresence(),
                mainRouteReady = mainRouteReady,
                locked = false,
            )
        val useVirtual =
            when (decision) {
                DisplayDecision.Virtual -> {
                    true
                }

                DisplayDecision.Main -> {
                    false
                }

                is DisplayDecision.Blocked -> {
                    mutableSession.value = SessionUiState(errorBanner = decision.reason)
                    return
                }
            }
        val profile =
            SessionProfile(
                mode = SessionMode.VOICE_ASSISTANT,
                virtualDisplay = useVirtual,
                forceLiveMic = true,
                forceTts = useVirtual,
            )
        startSession(clean, profile, returnToSharedApp)
    }

    private fun followUp(
        text: String,
        returnToSharedApp: () -> Unit,
    ): Boolean {
        val attempt = current ?: return false
        if (!mutableSession.value.active) return false
        if (text.isNotBlank()) {
            attempt.agent?.sendFollowUp(text) ?: attempt.followUps.add(text)
        }
        if (!mutableSession.value.virtualDisplay) returnToSharedApp()
        return true
    }

    private fun owns(attempt: SessionAttempt) = current === attempt && mutableSession.value.active

    private fun startSession(
        cleanPrompt: String,
        profile: SessionProfile,
        returnToSharedApp: () -> Unit,
    ) {
        if (!accountStore.signedIn) {
            mutableSession.value = mutableSession.value.copy(errorBanner = "Sign in to ChatGPT before starting Freefall.")
            return
        }
        val assistantMode = profile.mode == SessionMode.VOICE_ASSISTANT
        val micWanted = profile.forceLiveMic || settings.current.liveMic
        if (profile.virtualDisplay && !lockedOperationAllowed()) {
            mutableSession.value = SessionUiState(errorBanner = LOCKED_SETUP)
            return
        }
        val attempt = SessionAttempt(profile, shizukuHost, settings.current.allowLockedAssistant)
        current = attempt
        lastAttemptId = attempt.id
        mutableSession.value =
            SessionUiState(
                lifecycle = SessionLifecycle.STARTING,
                virtualDisplay = profile.virtualDisplay,
                assistantMode = assistantMode,
                fromAssistant = profile.fromAssistant,
                statusLine = "Starting Freefall…",
                micMuted = !micWanted || !hasMicPermission(),
            )
        attempt.job =
            scope.launch(start = CoroutineStart.LAZY) {
                val budget =
                    StartupBudget(SystemClock::elapsedRealtime, { stage, elapsed ->
                        Log.i(TAG, "Session ${attempt.id} +${elapsed}ms $stage")
                        scope.launch {
                            if (owns(attempt) && mutableSession.value.lifecycle == SessionLifecycle.STARTING) {
                                mutableSession.value = mutableSession.value.copy(statusLine = "$stage…")
                            }
                        }
                    })

                fun startupWatchdog() =
                    scope.launch {
                        delay(budget.remainingMillis)
                        if (owns(attempt) && mutableSession.value.lifecycle == SessionLifecycle.STARTING) {
                            stopAttempt(attempt, budget.failure().message)
                        }
                    }
                var watchdog = startupWatchdog()
                try {
                    val binding = budget.run("Starting the background service", 5_000L) { FreefallService.ensureStarted(app, attempt.id) }
                    if (binding.coverage == ServiceCoverage.NONE) {
                        throw SkydiveFailure("Android did not allow Freefall to run in the background.")
                    }
                    if (!binding.microphone && (cleanPrompt.isBlank() || profile.forceLiveMic)) {
                        throw SkydiveFailure("Android did not allow microphone access. Open Freefall and check the microphone permission.")
                    }
                    if (!owns(attempt)) return@launch
                    attempt.releaseHeadset = profile.headset?.select(app)
                    val session = createSession(attempt, budget)
                    val agent = SkydiveAgent(session, logger = { Log.w(TAG, it) })
                    attempt.session = session
                    attempt.agent = agent
                    if (attempt.muted) session.toggleMute()
                    attempt.followUps.forEach(agent::sendFollowUp)
                    attempt.followUps.clear()
                    if (!profile.virtualDisplay) returnToSharedApp()
                    val result =
                        agent.run(cleanPrompt) { progress ->
                            if (owns(attempt)) {
                                val starting = progress.phase == SessionPhase.CONNECTING
                                if (starting && mutableSession.value.lifecycle == SessionLifecycle.RUNNING) {
                                    budget.restart()
                                    watchdog = startupWatchdog()
                                } else if (!starting) {
                                    watchdog.cancel()
                                }
                                mutableSession.value =
                                    mutableSession.value.copy(
                                        lifecycle = if (starting) SessionLifecycle.STARTING else SessionLifecycle.RUNNING,
                                        phase = progress.phase,
                                        earlyListening = starting && mutableSession.value.earlyListening,
                                        statusLine = progress.statusLine,
                                        latestReply = progress.latestReply,
                                        steps = progress.steps,
                                        effects = progress.effects,
                                    )
                            }
                        }
                    Log.i(TAG, "Session ${attempt.id} finished outcome=${result.outcome} effects=${result.effects}")
                    if (current === attempt && mutableSession.value.errorBanner == null) {
                        mutableSession.value =
                            SessionUiState(
                                latestReply = result.latestReply ?: mutableSession.value.latestReply,
                                steps = result.steps,
                                effects = result.effects,
                                lastResult = result,
                                errorBanner =
                                    result.summary.takeIf {
                                        result.outcome == SessionOutcome.FAILED || result.outcome == SessionOutcome.UNKNOWN
                                    },
                            )
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w(TAG, "Startup failed during ${budget.stage}: ${error.javaClass.simpleName}")
                    if (owns(attempt)) {
                        mutableSession.value =
                            SessionUiState(errorBanner = (error as? SkydiveFailure)?.message ?: "Freefall could not start. Try again.")
                    }
                } finally {
                    watchdog.cancel()
                    attempt.clearHeadsetRoute()
                    if (current === attempt) {
                        current = null
                        mutableSession.value = mutableSession.value.copy(lifecycle = SessionLifecycle.IDLE, speaking = false)
                        mutableVirtualPreview.value = null
                        FreefallService.stop(app, attempt.id)
                        refreshScreenControl()
                    }
                }
            }
        attempt.job.start()
    }

    private fun stopAttempt(
        attempt: SessionAttempt,
        reason: String? = null,
    ) {
        if (!owns(attempt)) return
        mutableSession.value = mutableSession.value.copy(lifecycle = SessionLifecycle.STOPPING, errorBanner = reason, speaking = false)
        mutableVirtualPreview.value = null
        attempt.agent?.cancel() ?: attempt.job.cancel()
        attempt.session?.deactivate()
        attempt.clearHeadsetRoute()
        FreefallService.stop(app, attempt.id)
    }

    fun endSession() {
        current?.let { stopAttempt(it) }
    }

    fun toggleMute() {
        val attempt = current ?: return
        if (!owns(attempt)) return
        val session = attempt.session
        if (session == null) {
            attempt.muted = !attempt.muted
            mutableSession.value = mutableSession.value.copy(micMuted = attempt.muted)
        } else {
            session.toggleMute()
        }
    }

    fun interruptCurrentOutput() {
        val attempt = current ?: return
        if (!owns(attempt) || mutableSession.value.lifecycle == SessionLifecycle.STARTING) return
        attempt.agent?.interruptCurrentWork()
    }

    fun switchDisplayMode(background: Boolean): Boolean {
        val attempt = current ?: return false
        if (!owns(attempt) || !virtualDisplaySupported) return false
        if (mutableSession.value.virtualDisplay == background) return false
        val blocked = attempt.session?.canSwitchDisplay(background)
        if (blocked != null) {
            Toast.makeText(app, hebrewStatusText(blocked), Toast.LENGTH_LONG).show()
            return false
        }
        val agent = attempt.agent ?: return false
        return agent.requestDisplaySwitch(background)
    }

    private fun lockedOperationAllowed(): Boolean =
        settings.current.allowLockedAssistant || (!keyguard.isKeyguardLocked && !keyguard.isDeviceLocked && power.isInteractive)

    fun isSessionDisplay(displayId: Int): Boolean = current?.display?.displayId == displayId

    internal fun allowsVirtualPanel(displayId: Int): Boolean =
        displayId > 0 && mutableSession.value.active && isSessionDisplay(displayId) && lockedOperationAllowed()

    internal fun onVirtualAppsReady(displayId: Int) {
        if (allowsVirtualPanel(displayId)) current?.display?.onAppsReady(displayId)
    }

    internal fun startFromAssistant(
        fromKeyguard: Boolean,
        headset: HeadsetRequest?,
    ): AssistantLaunchResult {
        val locked = fromKeyguard || keyguard.isKeyguardLocked || keyguard.isDeviceLocked || !power.isInteractive
        if (locked && !settings.current.allowLockedAssistant) return AssistantLaunchResult.NeedsSetup(LOCKED_SETUP)
        if (mutableSession.value.active) return AssistantLaunchResult.AlreadyActive
        recoverBackgroundIfNotStarted()
        if (!accountStore.signedIn) {
            return AssistantLaunchResult.NeedsSetup("Open Freefall to sign in to ChatGPT.")
        }
        val handsFree = settings.current.assistantHandsFree
        val mainRouteReady =
            mutableScreenControl.value.ready ||
                FreefallAccessibilityService.isRunning ||
                shizukuHost?.isLiveReady() == true
        if (!handsFree && !settings.current.liveMic) {
            return AssistantLaunchResult.NeedsSetup("Turn on Live microphone in Freefall to use voice assistant.")
        }
        if (!hasMicPermission()) {
            return AssistantLaunchResult.NeedsSetup("Open Freefall to allow microphone access.")
        }
        val decision =
            DisplaySelectionLogic.forAssistantLaunch(
                wantsVirtualDefault = settings.current.virtualDisplay,
                handsFree = handsFree,
                virtualDisplaySupported = virtualDisplaySupported,
                shizukuPresence = currentShizukuPresence(),
                mainRouteReady = mainRouteReady,
                locked = locked,
            )
        val useVirtual =
            when (decision) {
                DisplayDecision.Virtual -> true
                DisplayDecision.Main -> false
                is DisplayDecision.Blocked -> return AssistantLaunchResult.NeedsSetup(decision.reason)
            }
        val profile =
            SessionProfile(
                mode = if (useVirtual) SessionMode.VOICE_ASSISTANT else SessionMode.SCREEN_SHARE,
                virtualDisplay = useVirtual,
                forceLiveMic = handsFree,
                forceTts = useVirtual,
                headset = headset,
                fromAssistant = true,
            )
        startSession(cleanPrompt = "", profile = profile, returnToSharedApp = {})
        return AssistantLaunchResult.Started(virtualDisplay = useVirtual, assistantMode = useVirtual)
    }

    fun sendVirtualTap(
        normX: Float,
        normY: Float,
    ) {
        val frame = mutableVirtualPreview.value ?: return
        val x = (normX.coerceIn(0f, 1f) * (frame.screenWidth - 1)).toInt()
        val y = (normY.coerceIn(0f, 1f) * (frame.screenHeight - 1)).toInt()
        sendPreviewInput(ScreenPrimitives.tap(ScreenPoint(x, y)))
    }

    fun sendVirtualSwipe(
        normStartX: Float,
        normStartY: Float,
        normEndX: Float,
        normEndY: Float,
    ) {
        val frame = mutableVirtualPreview.value ?: return
        val start =
            ScreenPoint(
                (normStartX.coerceIn(0f, 1f) * (frame.screenWidth - 1)).toInt(),
                (normStartY.coerceIn(0f, 1f) * (frame.screenHeight - 1)).toInt(),
            )
        val end =
            ScreenPoint(
                (normEndX.coerceIn(0f, 1f) * (frame.screenWidth - 1)).toInt(),
                (normEndY.coerceIn(0f, 1f) * (frame.screenHeight - 1)).toInt(),
            )
        sendPreviewInput(ScreenPrimitives.swipe(start, end, 300))
    }

    fun sendVirtualGlobal(action: Int) = sendPreviewInput(ScreenPrimitives.global(action))

    private fun sendPreviewInput(command: io.github.colonelpanic8.freefall.control.PortalCommand) {
        val attempt = current ?: return
        val session = attempt.session ?: return
        if (!owns(attempt) || !mutableSession.value.virtualDisplay || mutableVirtualPreview.value == null) return
        scope.launch {
            try {
                session.perform(command) { owns(attempt) && mutableVirtualPreview.value != null }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (owns(attempt)) {
                    Log.w(TAG, "Preview input failed: ${error.javaClass.simpleName}")
                    Toast.makeText(app, "לא ניתן לשלוט במסך הרקע.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun interruptSession(reason: String) {
        current?.let { stopAttempt(it, reason) }
    }

    fun isSessionActive(): Boolean = mutableSession.value.active

    fun wantsMicrophone(): Boolean {
        val micWanted = activeProfile?.forceLiveMic == true || settings.current.liveMic
        return micWanted && hasMicPermission() && mutableSession.value.active
    }

    fun wantsWakeLock(): Boolean = mutableSession.value.active && mutableSession.value.virtualDisplay

    fun notificationSnapshot(): NotificationSnapshot {
        val state = mutableSession.value
        val virtual = state.virtualDisplay
        val paused = !virtual && backgroundSince.value == null
        val suffix =
            when {
                state.assistantMode -> "עוזר קולי"
                virtual -> "מסך ברקע"
                else -> "צנחן"
            }
        val title =
            when {
                confirmation.value != null -> "צנחן · נדרש אישור"
                state.earlyListening -> "מקשיב · מתחבר ל־Skydive"
                paused -> "מושהה · צנחן פתוח"
                state.phase == SessionPhase.CONNECTING -> "מתחבר · $suffix"
                state.speaking -> "מדבר · $suffix"
                state.phase == SessionPhase.ACTING -> "פועל · $suffix"
                state.streamIssue != null -> "בעיה בשיתוף המסך · $suffix"
                state.micIssue != null -> "מיקרופון לא זמין · $suffix"
                state.phase == SessionPhase.THINKING -> "חושב · $suffix"
                state.micMuted -> "מיקרופון מושתק · $suffix"
                else -> "מקשיב · $suffix"
            }
        val details =
            when {
                confirmation.value != null -> {
                    "פתח את צנחן כדי לאשר או לבטל."
                }

                state.streamIssue != null -> {
                    hebrewStatusText(state.streamIssue)
                }

                state.micIssue != null -> {
                    hebrewStatusText(state.micIssue)
                }

                state.phase == SessionPhase.CONNECTING -> {
                    hebrewStatusText(state.statusLine)
                }

                paused -> {
                    state.statusLine.takeIf { it.contains("ייתכן שההודעה האחרונה") }
                        ?: state.latestReply
                        ?: "שיתוף המסך מושהה כשצנחן פתוח."
                }

                state.assistantMode -> {
                    state.latestReply
                        ?: state.statusLine.takeIf { it.isNotBlank() }?.let(::hebrewStatusText)
                        ?: "פועל על מסך פרטי ברקע עם הקראה קולית."
                }

                virtual -> {
                    state.latestReply
                        ?: state.statusLine.takeIf { it.isNotBlank() }?.let(::hebrewStatusText)
                        ?: "עובד על מסך פרטי ברקע עם הקראה קולית."
                }

                else -> {
                    state.latestReply
                        ?: state.statusLine.takeIf { it.isNotBlank() }?.let(::hebrewStatusText)
                        ?: "משתף את המסך שלך עם Skydive."
                }
            }
        val micWanted = activeProfile?.forceLiveMic == true || settings.current.liveMic
        val canInterrupt = !paused && state.canInterrupt
        return NotificationSnapshot(
            title = title,
            details = details,
            pausedInApp = paused,
            micMuted = state.micMuted,
            canToggleMic = micWanted && hasMicPermission(),
            canInterrupt = canInterrupt,
        )
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun microphoneProblem(attempt: SessionAttempt): String? =
        when {
            !attempt.profile.forceLiveMic && !settings.current.liveMic -> "The microphone is off in Freefall."
            !hasMicPermission() -> "Allow Freefall to use the microphone."
            !FreefallService.coversMicrophone(attempt.id) -> "Android did not allow background microphone access."
            else -> null
        }

    private fun createSession(
        attempt: SessionAttempt,
        budget: StartupBudget,
    ): AndroidSkydiveSession {
        val profile = attempt.profile

        fun report(
            name: String,
            error: String?,
        ) {
            scope.launch {
                if (lastAttemptId == attempt.id) {
                    routeTracker.report(name, error)
                    if (name == "shizuku-virtual") {
                        virtualDisplayStatus = error ?: "Last connection succeeded."
                        mutableScreenControl.value = mutableScreenControl.value.copy(virtualDisplayStatus = virtualDisplayStatus)
                    }
                    if (this@FreefallController.current == null) refreshScreenControl()
                }
            }
        }
        val current = settings.current
        val virtual = profile.virtualDisplay
        val mainRoutes =
            current.backends.mapNotNull { name ->
                val routeReport: (String?) -> Unit = { report(name, it) }
                when (name) {
                    "portal" -> {
                        ScreenRoute(name, portalClient(), ::portalProblem, routeReport)
                    }

                    "accessibility" -> {
                        ScreenRoute(
                            name = name,
                            transport = accessibilityTransport,
                            problem = ::accessibilityProblem,
                            report = routeReport,
                            capture = accessibilityTransport::captureFrame,
                            supportsPinch = true,
                        )
                    }

                    else -> {
                        val host = shizukuHost ?: return@mapNotNull null
                        ScreenRoute(name, host.asTransport(), host::unavailableReason, routeReport, host::videoFrame, supportsPinch = true)
                    }
                }
            }
        val buildVirtualRoute: (() -> ScreenRoute)? =
            if (virtualDisplaySupported && shizukuHost != null) {
                {
                    val leaseId = SystemClock.elapsedRealtimeNanos()
                    val display = shizukuHost.VirtualControl(leaseId, settings.current.allowLockedAssistant)
                    attempt.display = display
                    ScreenRoute(
                        name = "shizuku-virtual",
                        transport = display,
                        problem = shizukuHost::unavailableReason,
                        report = { report("shizuku-virtual", it) },
                        capture = display::frame,
                        supportsPinch = true,
                        virtualDisplay = true,
                        prepare = display::open,
                        release = {
                            if (attempt.display === display) attempt.display = null
                            display.close()
                        },
                    )
                }
            } else {
                null
            }
        val routes =
            if (virtual) {
                val host = checkNotNull(shizukuHost)
                val display = checkNotNull(attempt.display)
                listOf(
                    ScreenRoute(
                        name = "shizuku-virtual",
                        transport = display,
                        problem = host::unavailableReason,
                        report = { report("shizuku-virtual", it) },
                        capture = display::frame,
                        supportsPinch = true,
                        virtualDisplay = true,
                        prepare = display::open,
                        release = {
                            if (attempt.display === display) attempt.display = null
                            display.close()
                        },
                    ),
                )
            } else {
                mainRoutes
            }
        val buildSignaler: (Boolean, Boolean, String?) -> SkydiveSignaling = { isVirt, ttsOn, continuationNote ->
            SkydiveSignaling(
                access = SubscriptionAccess(accountStore),
                effort = current.effort,
                client = sharedHttp,
                replies =
                    if (!isVirt && overlayPermissionGranted(app)) {
                        SkydiveSignaling.Replies.OVERLAY
                    } else {
                        SkydiveSignaling.Replies.IN_APP
                    },
                virtualDisplay = isVirt,
                ttsReplies = ttsOn,
                supportsBackgroundSwitch =
                    buildVirtualRoute != null && mainRoutes.isNotEmpty() && shizukuHost?.isLiveReady() == true,
                customInstructions = settings.current.customInstructions,
                memorySummary = memoryStore::promptSummary,
                continuationNote = continuationNote,
                notificationsSummary = {
                    if (isVirt && owns(attempt) && lockedOperationAllowed() && settings.current.shareNotificationSummary &&
                        FreefallNotificationListener.isPermissionGranted(app)
                    ) {
                        FreefallNotificationListener.formatPromptSummary()
                    } else {
                        null
                    }
                },
            )
        }
        val signaling = buildSignaler(virtual, virtual || profile.forceTts || current.ttsMode != TtsMode.OFF, null)
        return AndroidSkydiveSession(
            context = app,
            factory = webRtcFactory,
            signaler = signaling,
            routes = routes,
            settings = settings,
            memoryStore = memoryStore,
            backgroundSince = backgroundSince,
            forceTts = profile.forceTts,
            headset = profile.headset,
            fromAssistant = profile.fromAssistant,
            onEarlyListening = {
                val state = mutableSession.value
                if (owns(attempt) && state.lifecycle == SessionLifecycle.STARTING && !state.micMuted) {
                    budget.mark("קולט שמע בזמן החיבור")
                    mutableSession.value = mutableSession.value.copy(earlyListening = true)
                }
            },
            mainRoutes = mainRoutes,
            virtualRouteFactory = buildVirtualRoute,
            virtualDisplayAvailable = { virtualDisplaySupported && shizukuHost?.isLiveReady() == true },
            signalerFactory = buildSignaler,
            activeDisplayId = { attempt.display?.displayId ?: Display.DEFAULT_DISPLAY },
            budget = budget,
            microphone = { microphoneProblem(attempt) },
            unavailable = {
                when {
                    !owns(attempt) -> "This session has ended."
                    mutableSession.value.virtualDisplay && !lockedOperationAllowed() -> LOCKED_SETUP
                    !accountStore.signedIn -> "Freefall stopped because you signed out of ChatGPT."
                    else -> null
                }
            },
            onOpenApp = open@{ openSettings ->
                if ((!owns(attempt) && this@FreefallController.current != null) || keyguard.isKeyguardLocked) return@open
                val intent =
                    Intent(app, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        if (openSettings) putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                    }
                app.startActivity(intent)
            },
            onEndRequested = { if (owns(attempt)) endSession() },
            onSwitchToBackgroundRequested = { if (owns(attempt)) switchDisplayMode(background = true) },
            onMuteChanged = { muted ->
                if (owns(attempt)) mutableSession.value = mutableSession.value.copy(micMuted = muted, earlyListening = false)
            },
            onMicrophoneIssue = { issue ->
                if (owns(attempt)) mutableSession.value = mutableSession.value.copy(micIssue = issue)
            },
            onStreamIssue = { issue ->
                if (owns(attempt)) mutableSession.value = mutableSession.value.copy(streamIssue = issue)
            },
            onSpeakingChanged = { speaking ->
                if (owns(attempt)) mutableSession.value = mutableSession.value.copy(speaking = speaking)
            },
            onPreviewFrame = { frame ->
                scope.launch {
                    if (owns(attempt)) {
                        mutableVirtualPreview.value = frame
                    } else {
                        frame?.bitmap?.recycle()
                    }
                }
            },
            onConfirmation = confirm@{ request ->
                if (!owns(attempt)) return@confirm false
                val prompt = ConfirmationPrompt(request)
                val dialog = if (backgroundSince.value != null) prompt.showOverlay(app) else null
                if (dialog == null) confirmation.value = prompt
                val approved =
                    try {
                        prompt.answer.await()
                    } finally {
                        prompt.answer.cancel()
                        confirmation.compareAndSet(prompt, null)
                        dialog?.dismiss()
                    }
                approved && owns(attempt) && prompt.unlocked(app)
            },
            onDisplayModeChanged = { isVirt ->
                if (owns(attempt)) {
                    if (!isVirt) mutableVirtualPreview.value = null
                    mutableSession.value =
                        mutableSession.value.copy(
                            virtualDisplay = isVirt,
                            assistantMode = if (isVirt) mutableSession.value.assistantMode else false,
                        )
                }
            },
            recoverBackgroundIfNotStarted = recoverBackgroundIfNotStarted,
            dismissAssistantSurfaces = ::dismissAssistantSurfaces,
        )
    }

    private fun portalClient(): PortalClient {
        val port = settings.current.portalPort
        val existing = cachedPortalClient
        if (existing != null && cachedPortalClientPort == port) return existing
        return PortalClient(
            port = port,
            token = { settings.portalToken() ?: error("Save Portal's token in Freefall settings.") },
            client = sharedHttp,
        ).also {
            cachedPortalClientPort = port
            cachedPortalClient = it
        }
    }

    private suspend fun portalHealth(): PortalHealth? {
        if (settings.portalToken() == null) return null
        return portalClient().health()
    }

    private suspend fun portalProblem(): String? =
        when (portalHealth()) {
            null -> "Save Portal's token in settings to use Portal."
            PortalHealth.READY -> null
            PortalHealth.UNAUTHORIZED -> "Portal rejected the saved token."
            PortalHealth.UNREACHABLE -> "Portal is not responding on 127.0.0.1:${settings.current.portalPort}."
        }

    private fun accessibilityProblem(): String? =
        when {
            !FreefallAccessibilityService.supported -> {
                "נגישות מובנית דורשת אנדרואיד 11 ומעלה."
            }

            FreefallAccessibilityService.isRunning -> {
                null
            }

            FreefallAccessibilityService.isEnabledInSettings(app) -> {
                "שירות הנגישות המובנה מופעל בהגדרות אך לא מחובר. כבה והדלק אותו מחדש בהגדרות הנגישות."
            }

            else -> {
                "הפעל את שירות הנגישות המובנה בהגדרות. עובד בלי Shizuku ובלי אפליקציות חיצוניות."
            }
        }

    private fun probeAccessibilityRoute(): ScreenRouteStatus {
        val problem = accessibilityProblem()
        return when {
            problem == null -> {
                ScreenRouteStatus(
                    id = "accessibility",
                    label = "נגישות מובנית",
                    health = ScreenRouteStatus.Health.READY,
                    detail = "שירות הנגישות המובנה פעיל ומוכן.",
                )
            }

            FreefallAccessibilityService.isEnabledInSettings(app) -> {
                ScreenRouteStatus(
                    id = "accessibility",
                    label = "נגישות מובנית",
                    health = ScreenRouteStatus.Health.ERROR,
                    detail = problem,
                )
            }

            else -> {
                ScreenRouteStatus(
                    id = "accessibility",
                    label = "נגישות מובנית",
                    health = ScreenRouteStatus.Health.SETUP_NEEDED,
                    detail = problem,
                )
            }
        }
    }

    private fun probeShizukuRoute(status: String?): ScreenRouteStatus =
        routeTracker.probe(
            access = status,
            virtualDisplay = settings.current.virtualDisplay && virtualDisplaySupported,
        )

    private suspend fun probePortalRoute(): ScreenRouteStatus {
        val problem = portalProblem()
        return when {
            problem == null -> {
                ScreenRouteStatus(
                    "portal",
                    "Portal",
                    ScreenRouteStatus.Health.READY,
                    "Connected on port ${settings.current.portalPort}.",
                )
            }

            !settings.current.hasPortalToken -> {
                ScreenRouteStatus("portal", "Portal", ScreenRouteStatus.Health.SETUP_NEEDED, problem)
            }

            else -> {
                ScreenRouteStatus("portal", "Portal", ScreenRouteStatus.Health.ERROR, problem)
            }
        }
    }

    private companion object {
        const val TAG = "FreefallController"
        const val LOCKED_SETUP = "Unlock your phone and enable Allow use while locked in Freefall’s Voice assistant settings."
    }
}
