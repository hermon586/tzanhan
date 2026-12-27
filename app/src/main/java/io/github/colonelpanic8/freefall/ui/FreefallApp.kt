package io.github.colonelpanic8.freefall.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import io.github.colonelpanic8.freefall.SessionUiState
import io.github.colonelpanic8.freefall.auth.ChatGptAccount
import io.github.colonelpanic8.freefall.auth.SignInState
import io.github.colonelpanic8.freefall.control.ScreenControlStatus
import io.github.colonelpanic8.freefall.control.ScreenPrimitives
import io.github.colonelpanic8.freefall.control.ScreenRouteStatus
import io.github.colonelpanic8.freefall.control.ShizukuControlHost
import io.github.colonelpanic8.freefall.data.AvailableUpdate
import io.github.colonelpanic8.freefall.data.MemoryEntry
import io.github.colonelpanic8.freefall.data.OverlayRestMode
import io.github.colonelpanic8.freefall.data.SettingsSnapshot
import io.github.colonelpanic8.freefall.data.ThemeMode
import io.github.colonelpanic8.freefall.data.TtsMode
import io.github.colonelpanic8.freefall.skydive.SessionPhase
import io.github.colonelpanic8.freefall.skydive.VirtualPreviewFrame
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.hypot

@Composable
internal fun FreefallApp(
    session: SessionUiState,
    virtualPreview: StateFlow<VirtualPreviewFrame?>,
    settings: SettingsSnapshot,
    memoryEntries: List<MemoryEntry>,
    account: ChatGptAccount?,
    signInState: SignInState,
    screenControl: ScreenControlStatus,
    availableUpdate: AvailableUpdate? = null,
    onDismissUpdate: () -> Unit = {},
    canDrawOverlay: Boolean,
    canReadNotifications: Boolean,
    ignoringBatteryOptimizations: Boolean,
    shizukuSupported: Boolean,
    virtualDisplaySupported: Boolean,
    settingsOpen: Boolean,
    onOpenSettings: () -> Unit,
    onCloseSettings: () -> Unit,
    onStartSignIn: () -> Unit,
    onCancelSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onRequestShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onRestartShizuku: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRefreshRoutes: () -> Unit,
    onSavePortal: (Int, String) -> Unit,
    onLiveMicChange: (Boolean) -> Unit,
    onEffortChange: (String) -> Unit,
    onPreferredRouteChange: (String) -> Unit,
    onVirtualDisplayChange: (Boolean) -> Unit,
    onAssistantHandsFreeChange: (Boolean) -> Unit,
    onAllowLockedChange: (Boolean) -> Unit,
    onNotificationSummaryChange: (Boolean) -> Unit,
    onRequestMicrophone: () -> Unit,
    microphoneGranted: Boolean,
    defaultAssistant: Boolean,
    onTtsModeChange: (TtsMode) -> Unit,
    onVolumeInterruptChange: (Boolean) -> Unit,
    onAssistantRetriggerInterruptChange: (Boolean) -> Unit,
    onCustomInstructionsChange: (String) -> Unit,
    onRememberMemory: (String, String) -> Unit,
    onForgetMemory: (String) -> Unit,
    onClearMemory: () -> Unit,
    contactsGranted: Boolean,
    callGranted: Boolean,
    onRequestContacts: () -> Unit,
    onRequestCall: () -> Unit,
    onRequestCorePermissions: () -> Unit = {},
    onRequestShortcutPermissions: () -> Unit = {},
    onCompleteOnboarding: () -> Unit = {},
    onSwitchDisplayMode: (Boolean) -> Unit,
    onVirtualTap: (Float, Float) -> Unit,
    onVirtualSwipe: (Float, Float, Float, Float) -> Unit,
    onVirtualGlobal: (Int) -> Unit,
    onFloatingPillChange: (Boolean) -> Unit,
    onRestModeChange: (OverlayRestMode) -> Unit,
    onTapFeedbackChange: (Boolean) -> Unit,
    onShowInkChange: (Boolean) -> Unit,
    onClearOnStopChange: (Boolean) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onSubmit: (String?) -> Unit,
    onStartVoiceAssistant: () -> Unit,
    onDictate: () -> Unit,
    onResume: () -> Unit,
    onInterrupt: () -> Unit,
    onToggleMute: (() -> Unit)?,
    onEndSession: () -> Unit,
    onDismissError: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf("") }
    val signedIn = account != null
    val ready = signedIn && screenControl.ready
    val colors = MaterialTheme.colorScheme
    val startedAlreadyReady = rememberSaveable { ready }
    val showOnboarding =
        OnboardingLogic.shouldShow(
            onboardingDone = settings.onboardingDone,
            sessionActive = session.active,
            alreadyReady = startedAlreadyReady,
        )

    if (showOnboarding) {
        OnboardingScreen(
            account = account,
            signInState = signInState,
            screenControl = screenControl,
            microphoneGranted = microphoneGranted,
            canDrawOverlay = canDrawOverlay,
            defaultAssistant = defaultAssistant,
            contactsGranted = contactsGranted,
            callGranted = callGranted,
            ignoringBatteryOptimizations = ignoringBatteryOptimizations,
            shizukuSupported = shizukuSupported,
            onStartSignIn = onStartSignIn,
            onCancelSignIn = onCancelSignIn,
            onRequestCorePermissions = onRequestCorePermissions,
            onSkipMicrophone = { onLiveMicChange(false) },
            onOpenAccessibilitySettings = onOpenAccessibilitySettings,
            onRequestShizuku = onRequestShizuku,
            onOpenShizuku = onOpenShizuku,
            onOpenAdvancedSettings = onOpenSettings,
            onRequestShortcutPermissions = onRequestShortcutPermissions,
            onComplete = onCompleteOnboarding,
        )
    } else {
        Scaffold(
            containerColor = colors.background,
            topBar = {
                FreefallTopBar(
                    session = session,
                    ready = ready,
                    onOpenSettings = onOpenSettings,
                )
            },
        ) { innerPadding ->
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
                ) {
                    Column(
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (!session.active && availableUpdate != null) {
                            val context = LocalContext.current
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = colors.primaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "גרסה חדשה של צנחן זמינה (v${availableUpdate.versionName})",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = colors.onPrimaryContainer,
                                        )
                                        Text(
                                            "הורד את ה־APK המעודכן מ־GitHub Releases.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onPrimaryContainer.copy(alpha = 0.85f),
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, availableUpdate.downloadUrl.toUri())
                                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                )
                                            }
                                        },
                                    ) {
                                        Text("הורד", color = colors.onPrimaryContainer)
                                    }
                                    TextButton(onClick = onDismissUpdate) {
                                        Text("סגור", color = colors.onPrimaryContainer)
                                    }
                                }
                            }
                        }

                        session.errorBanner?.let { error ->
                            val shizukuRoute = screenControl.routes.firstOrNull { it.id == "shizuku" }
                            val duplicatedByCard =
                                !session.active &&
                                    account != null &&
                                    !screenControl.ready &&
                                    error == shizukuRoute?.detail
                            if (!duplicatedByCard) {
                                val shizukuIssue =
                                    shizukuRoute?.health == ScreenRouteStatus.Health.ERROR ||
                                        screenControl.shizukuAccess == ShizukuControlHost.SERVER_STOPPED
                                val showShizukuRecovery = !session.active && shizukuSupported && screenControl.ready && shizukuIssue
                                ErrorBanner(
                                    message = hebrewStatusText(error),
                                    onDismiss = onDismissError,
                                    onRestartShizuku = if (showShizukuRecovery && screenControl.shizukuReady) onRestartShizuku else null,
                                    onOpenShizuku = if (showShizukuRecovery) onOpenShizuku else null,
                                )
                            }
                        }

                        if (session.active) {
                            ActiveSessionContent(
                                session = session,
                                virtualPreview = virtualPreview,
                                onVirtualTap = onVirtualTap,
                                onVirtualSwipe = onVirtualSwipe,
                                onVirtualGlobal = onVirtualGlobal,
                            )
                        } else {
                            ReadyAndSetupContent(
                                settings = settings,
                                account = account,
                                signInState = signInState,
                                screenControl = screenControl,
                                canDrawOverlay = canDrawOverlay,
                                shizukuSupported = shizukuSupported,
                                virtualDisplaySupported = virtualDisplaySupported,
                                lastReply = session.latestReply,
                                lastSummary = session.lastResult?.summary,
                                onStartSignIn = onStartSignIn,
                                onCancelSignIn = onCancelSignIn,
                                onRequestShizuku = onRequestShizuku,
                                onOpenShizuku = onOpenShizuku,
                                onRestartShizuku = onRestartShizuku,
                                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                                onOpenSettings = onOpenSettings,
                                onLiveMicChange = onLiveMicChange,
                                onPickSuggestion = { draft = it },
                            )
                        }
                    }

                    if (session.active || ready) {
                        CommandDock {
                            if (session.active) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    FilledTonalButton(
                                        onClick = onEndSession,
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        contentPadding = PaddingValues(4.dp),
                                        shape = MaterialTheme.shapes.small,
                                        colors =
                                            ButtonDefaults.filledTonalButtonColors(
                                                containerColor = colors.errorContainer,
                                                contentColor = colors.onErrorContainer,
                                            ),
                                    ) {
                                        LeadGlyph(LeadGlyphKind.SQUARE, colors.error)
                                        Spacer(Modifier.width(4.dp))
                                        Text("סיום")
                                    }
                                    if (session.canInterrupt) {
                                        FilledTonalButton(
                                            onClick = onInterrupt,
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                            contentPadding = PaddingValues(4.dp),
                                            shape = MaterialTheme.shapes.small,
                                        ) { Text("עצור") }
                                    }
                                    if (onToggleMute != null && session.phase != SessionPhase.CONNECTING) {
                                        FilledTonalButton(
                                            onClick = onToggleMute,
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                            contentPadding = PaddingValues(4.dp),
                                            shape = MaterialTheme.shapes.small,
                                        ) {
                                            Text(
                                                if (session.micMuted) "בטל השתקה" else "השתק",
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                    }
                                    if (!session.virtualDisplay) {
                                        Button(
                                            onClick = onResume,
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                            contentPadding = PaddingValues(4.dp),
                                        ) { Text("המשך") }
                                    }
                                }
                                if (virtualDisplaySupported && (screenControl.shizukuReady || session.virtualDisplay) &&
                                    session.phase != SessionPhase.CONNECTING
                                ) {
                                    TextButton(
                                        onClick = { onSwitchDisplayMode(!session.virtualDisplay) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(if (session.virtualDisplay) "החזר למסך שלי" else "העבר למסך ברקע עם קול")
                                    }
                                }
                            } else if (draft.isBlank()) {
                                val shizukuInstalled = screenControl.isShizukuInstalled(shizukuSupported)
                                val virtualDisplayReady = virtualDisplaySupported && screenControl.shizukuReady
                                val canStartVoice = virtualDisplayReady || screenControl.activeRoute?.id == "accessibility"
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (settings.liveMic) {
                                        Button(
                                            onClick = { onSubmit(null) },
                                            modifier = Modifier.weight(1.12f).heightIn(min = 52.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
                                        ) {
                                            Icon(PlayArrowIcon, contentDescription = null, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(if (virtualDisplaySupported) "שתף מסך" else "התחל להקשיב")
                                        }
                                    }
                                    if (canStartVoice || (virtualDisplaySupported && shizukuInstalled)) {
                                        FilledTonalButton(
                                            onClick = if (canStartVoice) onStartVoiceAssistant else onRequestShizuku,
                                            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
                                            shape = MaterialTheme.shapes.small,
                                        ) {
                                            Icon(DictateIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                when {
                                                    virtualDisplayReady -> "מסך ברקע"
                                                    canStartVoice -> "עוזר קולי"
                                                    else -> "הגדר Shizuku"
                                                },
                                            )
                                        }
                                    }
                                }
                            }

                            ComposerBar(
                                draft = draft,
                                onDraftChange = { draft = it },
                                placeholder = if (session.active) "כתוב בקשת המשך…" else "כתוב בקשה…",
                                onSend = {
                                    val text = draft.trim()
                                    if (text.isNotEmpty()) {
                                        draft = ""
                                        onSubmit(text)
                                    }
                                },
                                onDictate = onDictate,
                            )
                        }
                    }
                }
            }
        }
    }

    if (settingsOpen) {
        SettingsSheet(
            settings = settings,
            memoryEntries = memoryEntries,
            account = account,
            screenControl = screenControl,
            canDrawOverlay = canDrawOverlay,
            canReadNotifications = canReadNotifications,
            ignoringBatteryOptimizations = ignoringBatteryOptimizations,
            shizukuSupported = shizukuSupported,
            virtualDisplaySupported = virtualDisplaySupported,
            onDismiss = onCloseSettings,
            onEffortChange = onEffortChange,
            onPreferredRouteChange = onPreferredRouteChange,
            onVirtualDisplayChange = onVirtualDisplayChange,
            onAssistantHandsFreeChange = onAssistantHandsFreeChange,
            onAllowLockedChange = onAllowLockedChange,
            onNotificationSummaryChange = onNotificationSummaryChange,
            onRequestMicrophone = onRequestMicrophone,
            microphoneGranted = microphoneGranted,
            defaultAssistant = defaultAssistant,
            onTtsModeChange = onTtsModeChange,
            onVolumeInterruptChange = onVolumeInterruptChange,
            onAssistantRetriggerInterruptChange = onAssistantRetriggerInterruptChange,
            onCustomInstructionsChange = onCustomInstructionsChange,
            onRememberMemory = onRememberMemory,
            onForgetMemory = onForgetMemory,
            onClearMemory = onClearMemory,
            contactsGranted = contactsGranted,
            callGranted = callGranted,
            onRequestContacts = onRequestContacts,
            onRequestCall = onRequestCall,
            onRequestShizuku = onRequestShizuku,
            onOpenShizuku = onOpenShizuku,
            onRestartShizuku = onRestartShizuku,
            onOpenAccessibilitySettings = onOpenAccessibilitySettings,
            onRefreshRoutes = onRefreshRoutes,
            onSavePortal = onSavePortal,
            onFloatingPillChange = onFloatingPillChange,
            onRestModeChange = onRestModeChange,
            onTapFeedbackChange = onTapFeedbackChange,
            onShowInkChange = onShowInkChange,
            onClearOnStopChange = onClearOnStopChange,
            onThemeModeChange = onThemeModeChange,
            onSignOut = onSignOut,
        )
    }
}

@Composable
internal fun CommandDock(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainer,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        border = LocalFreefallColors.current.border,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { content() }
    }
}

@Composable
private fun FreefallTopBar(
    session: SessionUiState,
    ready: Boolean,
    onOpenSettings: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extra = LocalFreefallColors.current
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FreefallWordmark()
        Spacer(Modifier.weight(1f))
        if (session.active || ready) {
            val connecting = session.active && session.phase == SessionPhase.CONNECTING
            val paused = session.active && !session.virtualDisplay && !session.speaking && !connecting
            val accent by animateColorAsState(
                targetValue = if (paused) extra.amber else extra.success,
                animationSpec = tween(200),
                label = "Session status",
            )
            Row(
                modifier = Modifier.background(accent.copy(alpha = 0.09f), CircleShape).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LeadGlyph(if (connecting) LeadGlyphKind.RING else LeadGlyphKind.FILLED, accent)
                Text(
                    text =
                        when {
                            !session.active -> "מוכן"
                            connecting -> "מתחבר"
                            session.speaking -> "מדבר"
                            paused -> "מושהה"
                            session.phase == SessionPhase.THINKING -> "חושב"
                            session.phase == SessionPhase.ACTING -> "פועל"
                            else -> "מסך ברקע"
                        },
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurface,
                )
            }
        }
        Surface(
            onClick = onOpenSettings,
            shape = MaterialTheme.shapes.small,
            color = colors.surfaceContainer,
            border = extra.border,
            modifier = Modifier.size(48.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(SettingsIcon, contentDescription = "הגדרות", tint = colors.onSurfaceVariant, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun ReadyAndSetupContent(
    settings: SettingsSnapshot,
    account: ChatGptAccount?,
    signInState: SignInState,
    screenControl: ScreenControlStatus,
    availableUpdate: AvailableUpdate? = null,
    onDismissUpdate: () -> Unit = {},
    canDrawOverlay: Boolean,
    shizukuSupported: Boolean,
    virtualDisplaySupported: Boolean,
    lastReply: String?,
    lastSummary: String?,
    onStartSignIn: () -> Unit,
    onCancelSignIn: () -> Unit,
    onRequestShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onRestartShizuku: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenSettings: () -> Unit,
    onLiveMicChange: (Boolean) -> Unit,
    onPickSuggestion: (String) -> Unit,
) {
    val context = LocalContext.current
    val extra = LocalFreefallColors.current
    val colors = MaterialTheme.colorScheme
    val shizukuInstalled = screenControl.isShizukuInstalled(shizukuSupported)
    val virtualDisplayReady = virtualDisplaySupported && screenControl.shizukuReady

    Text(
        text =
            when {
                account == null -> "ברוכים הבאים"
                !screenControl.ready -> "הגדרת השליטה במסך"
                else -> "איך אפשר לעזור?"
            },
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
    )

    if (account == null) {
        SignInCard(
            signInState = signInState,
            onStartSignIn = onStartSignIn,
            onCancelSignIn = onCancelSignIn,
        )
    } else if (!screenControl.ready) {
        val shizukuRoute = screenControl.routes.firstOrNull { it.id == "shizuku" }
        val shizukuErrored = shizukuInstalled && shizukuRoute?.health == ScreenRouteStatus.Health.ERROR
        val shizukuStopped = shizukuInstalled && screenControl.shizukuAccess == ShizukuControlHost.SERVER_STOPPED
        val showOpenShizuku =
            shizukuInstalled &&
                (shizukuStopped || shizukuErrored || shizukuRoute?.detail == ShizukuControlHost.PERMISSION_DENIED)
        SurfaceGroup {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    when {
                        shizukuErrored -> "שליטה במסך דורשת תשומת לב"
                        shizukuStopped -> "Shizuku אינו פועל"
                        else -> "הפעל שליטה במסך"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    when {
                        Build.VERSION.SDK_INT < 30 -> "חבר שרת Portal מקומי דרך הגדרות השליטה במסך."
                        shizukuInstalled -> "הפעל נגישות מובנית כדי לעבוד מיד, או חבר את Shizuku למסך ברקע."
                        else -> "הפעל נגישות מובנית כדי שצנחן יוכל לראות ולפעול על המסך, בלי אפליקציות חיצוניות."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                if (Build.VERSION.SDK_INT >= 33) {
                    Hairline()
                    Text(
                        text =
                            "באנדרואיד 13+: קודם נסה להפעיל את הנגישות. אם המתג חסום באפור ('הגדרה מוגבלת'), " +
                                "לחץ על 'פרטי אפליקציה' ← 3 נקודות (⋮) ← אפשר הגדרות מוגבלות, וחזור להפעיל.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (Build.VERSION.SDK_INT >= 30) {
                        Button(
                            onClick = onOpenAccessibilitySettings,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("הפעל נגישות מובנית")
                        }
                    }
                    if (Build.VERSION.SDK_INT >= 33) {
                        FilledTonalButton(
                            onClick = { context.openAppDetailsSettings() },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("פרטי אפליקציה")
                        }
                    }
                    if (shizukuErrored) {
                        FilledTonalButton(
                            onClick = onRestartShizuku,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("אתחל Shizuku")
                        }
                    } else if (shizukuStopped) {
                        FilledTonalButton(
                            onClick = onOpenShizuku,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("פתח Shizuku")
                        }
                    } else if (shizukuInstalled) {
                        FilledTonalButton(
                            onClick = onRequestShizuku,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("אשר Shizuku")
                        }
                    }
                    if (showOpenShizuku && !shizukuStopped) {
                        FilledTonalButton(
                            onClick = onOpenShizuku,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("פתח Shizuku")
                        }
                    }
                    if (Build.VERSION.SDK_INT < 30) {
                        Button(onClick = onOpenSettings, modifier = Modifier.heightIn(min = 48.dp)) { Text("הגדר Portal") }
                    } else {
                        TextButton(onClick = onOpenSettings) { Text("עוד אפשרויות") }
                    }
                }
            }
        }
    }

    val micTint by animateColorAsState(
        targetValue = if (settings.liveMic) colors.primary else colors.onSurfaceVariant,
        animationSpec = tween(200),
        label = "Microphone",
    )
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(colors.surfaceContainer)
                .border(extra.border, MaterialTheme.shapes.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .toggleable(value = settings.liveMic, role = Role.Switch, onValueChange = onLiveMicChange)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("מיקרופון", style = MaterialTheme.typography.titleSmall, color = micTint, modifier = Modifier.weight(1f))
            Switch(
                checked = settings.liveMic,
                onCheckedChange = null,
                thumbContent = { Icon(DictateIcon, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
        }
        Spacer(Modifier.width(1.dp).height(32.dp).background(extra.hairline))
        Column(
            modifier = Modifier.weight(1f).clickable(onClick = onOpenSettings).padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
            Text("חשיבה · ${effortLabelHebrew(settings.effort)}", style = MaterialTheme.typography.titleSmall)
            Text(
                text =
                    if (canDrawOverlay) {
                        buildList {
                            if (settings.showInk) add("ציור")
                            if (settings.tapFeedback) add("הקשות")
                            if (settings.floatingPill) add("בועה")
                        }.ifEmpty { listOf("שכבה פעילה") }.joinToString(" · ")
                    } else {
                        "ללא שכבת ציור"
                    },
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
    if (virtualDisplayReady) {
        Text(
            text = "אפשר לומר ״תעבור למסך ברקע״ או ״תחזור למסך שלי״.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }

    if (account != null && screenControl.ready) {
        val suggestions =
            remember(virtualDisplayReady) {
                if (virtualDisplayReady) {
                    listOf(
                        "תסביר מה יש על המסך",
                        "תעבור למסך ברקע ותבדוק התראות",
                        "פתח הגדרות Wi-Fi",
                    )
                } else {
                    listOf(
                        "תסביר מה יש על המסך",
                        "פתח ווצאפ ותבדוק הודעות חדשות",
                        "פתח הגדרות Wi-Fi",
                    )
                }
            }
        Column {
            SectionLabel("אפשר להתחיל כאן")
            Spacer(Modifier.height(8.dp))
            suggestions.forEachIndexed { index, sample ->
                if (index > 0) Hairline()
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { onPickSuggestion(sample) }
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(sample, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Icon(InsertPromptIcon, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("חיבורים והרשאות")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusChip(
                label =
                    account?.plan?.let { "ChatGPT ${it.replaceFirstChar(Char::uppercase)}" }
                        ?: if (account != null) "ChatGPT" else "התחברות",
                active = account != null,
                accent = if (account != null) extra.success else extra.amber,
                onClick = { if (account == null) onStartSignIn() else onOpenSettings() },
            )
            StatusChip(
                label = screenControl.activeRoute?.label ?: "שליטה במסך",
                active = screenControl.ready,
                accent = if (screenControl.ready) extra.success else extra.amber,
                onClick = {
                    when {
                        screenControl.ready -> onOpenSettings()
                        shizukuInstalled -> onRequestShizuku()
                        Build.VERSION.SDK_INT >= 30 -> onOpenAccessibilitySettings()
                        else -> onOpenSettings()
                    }
                },
            )
            StatusChip(
                label =
                    if (canDrawOverlay) {
                        "שכבת ציור פעילה"
                    } else if (Build.VERSION.SDK_INT >= 26) {
                        "אפשר שכבת ציור"
                    } else {
                        "שכבת ציור כבויה"
                    },
                active = canDrawOverlay,
                accent = if (canDrawOverlay) colors.primary else colors.onSurfaceVariant,
                onClick = {
                    if (!canDrawOverlay && Build.VERSION.SDK_INT >= 26) context.openOverlayPermissionSettings() else onOpenSettings()
                },
            )
            if (virtualDisplayReady && settings.virtualDisplay) {
                StatusChip(
                    label = "מסך ברקע כברירת מחדל",
                    active = true,
                    accent = colors.primary,
                    onClick = onOpenSettings,
                )
            }
        }
    }
    if (!lastReply.isNullOrBlank()) {
        ReplyCard(reply = lastReply, label = "תשובה אחרונה")
    }
    if (!lastSummary.isNullOrBlank()) {
        Text(
            text = hebrewStatusText(lastSummary),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        )
    }
}

@Composable
internal fun SignInCard(
    signInState: SignInState,
    onStartSignIn: () -> Unit,
    onCancelSignIn: () -> Unit,
    dockedAction: Boolean = false,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    SurfaceGroup {
        Column(
            modifier = Modifier.fillMaxWidth().animateContentSize(tween(200)),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("התחברות עם ChatGPT", style = MaterialTheme.typography.titleLarge)
            when (signInState) {
                SignInState.Idle -> {
                    Text(
                        "החיבור ל־OpenAI Skydive נעשה באמצעות מנוי ה־ChatGPT שלך. בשלב הבא יופיע קוד חד־פעמי לאישור בדפדפן.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }

                SignInState.Requesting -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("מבקש קוד התחברות…", style = MaterialTheme.typography.bodyMedium)
                    }
                }

                is SignInState.Waiting -> {
                    Text(
                        "הקוד יועתק בפתיחת הדפדפן. יש להדביק אותו שם כדי לאשר את החיבור.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Hairline()
                    SelectionContainer {
                        Text(
                            text = signInState.userCode,
                            style = DeviceCodeTextStyle,
                            color = colors.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Hairline()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LeadGlyph(LeadGlyphKind.RING, colors.primary)
                        Text(
                            "ממתין לאישור",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { copyText(context, signInState.userCode, "קוד התחברות") }) { Text("העתק קוד") }
                        TextButton(onClick = onCancelSignIn) { Text("ביטול") }
                    }
                }

                is SignInState.Failed -> {
                    Text(signInState.message, style = MaterialTheme.typography.bodyMedium, color = colors.error)
                }
            }
            if (!dockedAction) SignInAction(signInState, onStartSignIn)
        }
    }
}

@Composable
internal fun SignInAction(
    state: SignInState,
    onStartSignIn: () -> Unit,
) {
    val context = LocalContext.current
    val label =
        when (state) {
            SignInState.Idle -> "התחבר עם קוד מכשיר"
            SignInState.Requesting -> "מבקש קוד…"
            is SignInState.Waiting -> "פתח בדפדפן"
            is SignInState.Failed -> "נסה שוב"
        }
    Button(
        onClick = {
            if (state is SignInState.Waiting) {
                copyText(context, state.userCode, "קוד התחברות")
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, state.verificationUrl.toUri())) }
            } else {
                onStartSignIn()
            }
        },
        enabled = state != SignInState.Requesting,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) { Text(label) }
}

@Composable
private fun ActiveSessionContent(
    session: SessionUiState,
    virtualPreview: StateFlow<VirtualPreviewFrame?>,
    onVirtualTap: (Float, Float) -> Unit,
    onVirtualSwipe: (Float, Float, Float, Float) -> Unit,
    onVirtualGlobal: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text =
                when {
                    session.phase == SessionPhase.CONNECTING -> "מתחבר…"
                    session.streamIssue != null -> "בעיה בשיתוף המסך"
                    session.micIssue != null -> "המיקרופון לא זמין"
                    session.speaking -> if (session.virtualDisplay) "מקריא תשובה מהרקע" else "מקריא תשובה…"
                    session.virtualDisplay -> "פעיל במסך פרטי ברקע"
                    else -> "שיתוף המסך מושהה"
                },
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text =
                when {
                    session.phase == SessionPhase.CONNECTING -> {
                        session.statusLine.takeIf { it.isNotBlank() }?.let(::hebrewStatusText) ?: "מתחבר ל-OpenAI Skydive…"
                    }

                    session.streamIssue != null -> {
                        hebrewStatusText(session.streamIssue)
                    }

                    session.micIssue != null -> {
                        hebrewStatusText(session.micIssue)
                    }

                    session.statusLine.contains("ייתכן שההודעה האחרונה") -> {
                        hebrewStatusText(session.statusLine)
                    }

                    session.virtualDisplay -> {
                        session.statusLine.takeIf { it.isNotBlank() }?.let(::hebrewStatusText)
                            ?: "Skydive עובד על מסך פרטי ברקע עם הקראה קולית. אפשר להישאר כאן או לעבור לכל אפליקציה אחרת."
                    }

                    else -> {
                        "Skydive לא רואה את המסך ולא שומע כשצנחן פתוח. לחץ 'המשך' או שלח בקשה כדי לחזור לאפליקציה שלך."
                    }
                },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
    }
    if (session.virtualDisplay) {
        VirtualDisplayPreviewCard(
            previewFlow = virtualPreview,
            onTap = onVirtualTap,
            onSwipe = onVirtualSwipe,
            onBack = { onVirtualGlobal(ScreenPrimitives.GLOBAL_BACK) },
            onHome = { onVirtualGlobal(ScreenPrimitives.GLOBAL_HOME) },
            onNotifications = { onVirtualGlobal(ScreenPrimitives.GLOBAL_NOTIFICATIONS) },
        )
    }

    session.latestReply?.takeIf { it.isNotBlank() }?.let { reply ->
        ReplyCard(reply = reply, label = "תשובה אחרונה")
    }

    if (session.steps.isNotEmpty()) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        SurfaceGroup {
            Column(modifier = Modifier.animateContentSize(tween(200)), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { expanded = !expanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "פעולות בטלפון (${session.steps.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant,
                    )
                    Icon(
                        if (expanded) KeyboardArrowUpIcon else KeyboardArrowDownIcon,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                    )
                }
                if (expanded) {
                    Hairline()
                    session.steps.takeLast(30).forEach { step ->
                        Text(
                            text = "#${step.number} [${step.status}] ${step.detail}",
                            style = ActionLogTextStyle,
                            color = if (step.status == "ok") colors.onSurface else colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplyCard(
    reply: String,
    label: String,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var copied by remember(reply) { mutableStateOf(false) }
    SurfaceGroup {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                TextButton(
                    onClick = {
                        copyText(context, reply, "תשובת צנחן")
                        copied = true
                    },
                ) {
                    Text(if (copied) "הועתק" else "העתק")
                }
            }
            SelectionContainer {
                Text(reply, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            }
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    onDismiss: () -> Unit,
    onRestartShizuku: (() -> Unit)? = null,
    onOpenShizuku: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainer,
        border = BorderStroke(0.5.dp, colors.tertiary.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LeadGlyph(LeadGlyphKind.FILLED, colors.tertiary)
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(CloseIcon, contentDescription = "סגור", tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
            if (onRestartShizuku != null || onOpenShizuku != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (onRestartShizuku != null) {
                        FilledTonalButton(
                            onClick = onRestartShizuku,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text("אתחל שירות עזר", color = colors.onSurface)
                        }
                    }
                    if (onOpenShizuku != null) {
                        FilledTonalButton(
                            onClick = onOpenShizuku,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text("פתח Shizuku", color = colors.onSurface)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusChip(
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = colors.surfaceContainerLow,
        border = LocalFreefallColors.current.border,
        modifier = Modifier.heightIn(min = 40.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            LeadGlyph(if (active) LeadGlyphKind.FILLED else LeadGlyphKind.RING, accent)
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ComposerBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    placeholder: String,
    onSend: () -> Unit,
    onDictate: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val hasText = draft.isNotBlank()
    val fill by animateColorAsState(
        targetValue = if (hasText) colors.primary else colors.surfaceContainerHigh,
        animationSpec = tween(180),
        label = "Composer action",
    )
    OutlinedTextField(
        value = draft,
        onValueChange = onDraftChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text(placeholder, color = colors.onSurfaceVariant) },
        maxLines = 3,
        shape = RoundedCornerShape(28.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { onSend() }),
        trailingIcon = {
            IconButton(
                onClick = if (hasText) onSend else onDictate,
                modifier = Modifier.padding(end = 4.dp).size(48.dp).background(fill, CircleShape),
            ) {
                Icon(
                    imageVector = if (hasText) SendIcon else DictateIcon,
                    contentDescription = if (hasText) "שלח" else "הכתבה",
                    tint = if (hasText) colors.onPrimary else colors.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        colors =
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceContainerLow,
                unfocusedContainerColor = colors.surfaceContainerLow,
                focusedBorderColor = colors.primary,
                unfocusedBorderColor = LocalFreefallColors.current.hairline,
            ),
    )
}

@Composable
private fun VirtualDisplayPreviewCard(
    previewFlow: StateFlow<VirtualPreviewFrame?>,
    onTap: (Float, Float) -> Unit,
    onSwipe: (Float, Float, Float, Float) -> Unit,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onNotifications: () -> Unit,
) {
    val preview = previewFlow.collectAsState().value
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable { mutableStateOf(false) }

    val live = preview != null && !preview.bitmap.isRecycled
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        border = LocalFreefallColors.current.border,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LeadGlyph(if (live) LeadGlyphKind.FILLED else LeadGlyphKind.RING, colors.primary)
                Text(
                    text = if (live) "תצוגה חיה" else "מסך ברקע",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                if (live) {
                    Text(
                        "${preview.screenWidth} × ${preview.screenHeight}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                    TextButton(onClick = { expanded = true }) { Text("הגדל") }
                }
            }

            if (live) {
                VirtualDisplayViewport(
                    preview = preview,
                    modifier = Modifier.heightIn(max = 420.dp),
                    onTap = onTap,
                    onSwipe = onSwipe,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onBack,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    ) {
                        Text("אחורה", style = MaterialTheme.typography.labelLarge)
                    }
                    FilledTonalButton(
                        onClick = onHome,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    ) {
                        Text("אפליקציות", style = MaterialTheme.typography.labelLarge)
                    }
                    FilledTonalButton(
                        onClick = onNotifications,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    ) {
                        Text("התראות", style = MaterialTheme.typography.labelLarge)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        text = "ממתין לתמונה מהמסך ברקע…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (expanded && preview != null && !preview.bitmap.isRecycled) {
        Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = colors.background,
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        VirtualDisplayViewport(
                            preview = preview,
                            modifier = Modifier.fillMaxSize(),
                            onTap = onTap,
                            onSwipe = onSwipe,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onBack,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) {
                            Text("אחורה")
                        }
                        FilledTonalButton(
                            onClick = onHome,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) {
                            Text("אפליקציות")
                        }
                        FilledTonalButton(
                            onClick = onNotifications,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) {
                            Text("התראות")
                        }
                        Button(
                            onClick = { expanded = false },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) {
                            Text("סגור")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VirtualDisplayViewport(
    preview: VirtualPreviewFrame,
    modifier: Modifier = Modifier,
    onTap: (Float, Float) -> Unit,
    onSwipe: (Float, Float, Float, Float) -> Unit,
) {
    val aspect = (preview.screenWidth.toFloat() / preview.screenHeight.coerceAtLeast(1).toFloat()).coerceIn(0.3f, 3f)
    val imageBitmap = remember(preview.bitmap) { preview.bitmap.asImageBitmap() }
    val shape = RoundedCornerShape(14.dp)
    Image(
        bitmap = imageBitmap,
        contentDescription = "תצוגה חיה של המסך ברקע",
        contentScale = ContentScale.FillBounds,
        modifier =
            modifier
                .aspectRatio(aspect)
                .clip(shape)
                .border(LocalFreefallColors.current.border, shape)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = down.position
                        var last = start
                        var moved = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            last = change.position
                            if (hypot((last.x - start.x).toDouble(), (last.y - start.y).toDouble()) > 24.0) {
                                moved = true
                            }
                            if (moved) change.consume()
                            if (!change.pressed) break
                        }
                        if (size.width > 0 && size.height > 0) {
                            val sx = (start.x / size.width).coerceIn(0f, 1f)
                            val sy = (start.y / size.height).coerceIn(0f, 1f)
                            if (moved) {
                                val ex = (last.x / size.width).coerceIn(0f, 1f)
                                val ey = (last.y / size.height).coerceIn(0f, 1f)
                                onSwipe(sx, sy, ex, ey)
                            } else {
                                onTap(sx, sy)
                            }
                        }
                    }
                },
    )
}

private fun copyText(
    context: Context,
    value: String,
    label: String,
) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, "הועתק: $label", Toast.LENGTH_SHORT).show()
}
