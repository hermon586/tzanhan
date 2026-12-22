package io.github.colonelpanic8.freefall.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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
                                .padding(horizontal = 18.dp, vertical = 12.dp),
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

                    // Soft elevated bottom dock
                    Surface(
                        color = colors.surfaceContainerLow,
                        shadowElevation = 6.dp,
                        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (session.active) {
                                val extra = LocalFreefallColors.current
                                val canInterrupt = session.canInterrupt
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        onClick = onEndSession,
                                        modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                        shape = MaterialTheme.shapes.small,
                                        colors = ButtonDefaults.buttonColors(containerColor = extra.danger, contentColor = Color.White),
                                    ) {
                                        LeadGlyph(LeadGlyphKind.SQUARE, Color.White)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = if (canInterrupt && !session.virtualDisplay) "סיום" else "סיים סשן",
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (canInterrupt) {
                                        FilledTonalButton(
                                            onClick = onInterrupt,
                                            modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                            shape = MaterialTheme.shapes.small,
                                        ) {
                                            Text(
                                                text = "עצור פעולה",
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (!session.virtualDisplay) {
                                        Button(
                                            onClick = onResume,
                                            modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                            shape = MaterialTheme.shapes.small,
                                        ) {
                                            Icon(PlayArrowIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("המשך", style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                                if (virtualDisplaySupported && screenControl.shizukuReady && session.phase != SessionPhase.CONNECTING) {
                                    FilledTonalButton(
                                        onClick = { onSwitchDisplayMode(!session.virtualDisplay) },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                                        shape = MaterialTheme.shapes.small,
                                    ) {
                                        Text(
                                            text = if (session.virtualDisplay) "החזר למסך שלי" else "העבר למסך ברקע + קול",
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                    }
                                }
                            } else if (ready) {
                                if (draft.isBlank()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        if (settings.liveMic) {
                                            Button(
                                                onClick = { onSubmit(null) },
                                                modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                                shape = MaterialTheme.shapes.small,
                                            ) {
                                                LeadGlyph(LeadGlyphKind.FILLED, colors.onPrimary)
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = if (virtualDisplaySupported) "שתף מסך" else "התחל להקשיב",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        val shizukuInstalled = screenControl.isShizukuInstalled(shizukuSupported)
                                        val virtualDisplayReady = virtualDisplaySupported && screenControl.shizukuReady
                                        val canStartVoice =
                                            virtualDisplayReady ||
                                                screenControl.activeRoute?.id == "accessibility"
                                        if (canStartVoice || (virtualDisplaySupported && shizukuInstalled)) {
                                            FilledTonalButton(
                                                onClick = if (canStartVoice) onStartVoiceAssistant else onRequestShizuku,
                                                modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                                shape = MaterialTheme.shapes.small,
                                            ) {
                                                Icon(
                                                    DictateIcon,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text =
                                                        when {
                                                            virtualDisplayReady -> "מסך ברקע + קול"
                                                            canStartVoice -> "עוזר קולי"
                                                            else -> "הגדר Shizuku"
                                                        },
                                                    style = MaterialTheme.typography.labelLarge,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (session.active || ready) {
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
private fun FreefallTopBar(
    session: SessionUiState,
    ready: Boolean,
    onOpenSettings: () -> Unit,
) {
    val extra = LocalFreefallColors.current
    val colors = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        FreefallWordmark()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (session.active) {
                val activeVirtual = session.virtualDisplay && session.phase != SessionPhase.CONNECTING
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (activeVirtual) colors.primaryContainer else colors.tertiaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LeadGlyph(
                            kind = if (session.phase == SessionPhase.CONNECTING) LeadGlyphKind.SPINNER else LeadGlyphKind.FILLED,
                            color = if (activeVirtual) colors.primary else extra.amber,
                        )
                        Text(
                            text =
                                when {
                                    session.phase == SessionPhase.CONNECTING -> "מתחבר"
                                    session.speaking -> "מדבר"
                                    session.virtualDisplay -> "מסך ברקע"
                                    else -> "מושהה"
                                },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (activeVirtual) colors.onPrimaryContainer else colors.onTertiaryContainer,
                        )
                    }
                }
            } else if (ready) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = colors.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LeadGlyph(LeadGlyphKind.FILLED, extra.success)
                        Text(
                            text = "מוכן",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurface,
                        )
                    }
                }
            }
            Surface(
                onClick = onOpenSettings,
                shape = MaterialTheme.shapes.small,
                color = colors.surfaceContainerLow,
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        SettingsIcon,
                        contentDescription = "הגדרות",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(21.dp),
                    )
                }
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

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text =
                when {
                    account == null -> "ברוכים הבאים"
                    !screenControl.ready -> "הגדרת השליטה במסך"
                    else -> "איך אפשר לעזור?"
                },
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.weight(1f),
        )
        Canvas(Modifier.width(62.dp).height(44.dp)) {
            val bars = listOf(0.16f, 0.42f, 0.76f, 0.5f, 0.92f, 0.6f, 0.32f, 0.12f)
            bars.forEachIndexed { index, fraction ->
                val x = size.width * (index + 0.5f) / bars.size
                val half = center.y * fraction
                drawLine(
                    color = if (index == bars.lastIndex) colors.tertiary else colors.primary.copy(alpha = 0.45f + fraction * 0.55f),
                    start = Offset(x, center.y - half),
                    end = Offset(x, center.y + half),
                    strokeWidth = 4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
    }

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
                    if (shizukuInstalled) {
                        "הפעל נגישות מובנית כדי לעבוד מיד — או חבר את Shizuku למסך ברקע."
                    } else {
                        "הפעל נגישות מובנית כדי שצנחן יוכל לראות ולפעול על המסך — בלי אפליקציות חיצוניות."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                if (Build.VERSION.SDK_INT >= 33) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text =
                                "באנדרואיד 13+: קודם נסה להפעיל את הנגישות. אם המתג חסום באפור ('הגדרה מוגבלת'), " +
                                    "לחץ על 'פרטי אפליקציה' ← 3 נקודות (⋮) ← אפשר הגדרות מוגבלות, וחזור להפעיל.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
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
                    FilledTonalButton(
                        onClick = onOpenSettings,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("עוד אפשרויות")
                    }
                }
            }
        }
    }

    // Main controls card
    SurfaceGroup {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .toggleable(value = settings.liveMic, role = Role.Switch, onValueChange = onLiveMicChange)
                        .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(DictateIcon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("מיקרופון חי", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (settings.liveMic) "דבר בעברית מעל כל אפליקציה" else "הקלד או הכתיב בקשות ידנית",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
                Switch(checked = settings.liveMic, onCheckedChange = null)
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.7f))
            Row(
                modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenSettings).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.secondaryContainer,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        FreefallMark(size = 20.dp)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("שכבת Skydive ורמת חשיבה", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (canDrawOverlay) {
                            buildList {
                                if (settings.showInk) add("ציורים")
                                if (settings.tapFeedback) add("חיווי הקשות")
                                if (settings.floatingPill) add("בועה צפה")
                            }.ifEmpty { listOf("שכבת תצוגה פעילה") }.joinToString(", ")
                        } else {
                            "תשובות בתוך צנחן ובהתראה"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (!canDrawOverlay && Build.VERSION.SDK_INT >= 26) {
                    TextButton(onClick = { context.openOverlayPermissionSettings() }) { Text("אפשר") }
                } else {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = colors.surfaceContainer,
                    ) {
                        Text(
                            effortLabelHebrew(settings.effort),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurface,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                        )
                    }
                }
            }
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
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("אפשר להתחיל כאן")
            suggestions.forEach { sample ->
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { onPickSuggestion(sample) }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(sample, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text("↙", style = MaterialTheme.typography.titleLarge, color = colors.primary)
                }
            }
        }
    }

    SectionLabel("חיבורים והרשאות")
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusChip(
            label =
                account?.plan?.let { "ChatGPT ${it.replaceFirstChar(Char::uppercase)}" } ?: if (account != null) "ChatGPT" else "התחברות",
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
            label = if (canDrawOverlay) "שכבת ציור פעילה" else "שכבת ציור כבויה",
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
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    SurfaceGroup {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("התחברות עם ChatGPT", style = MaterialTheme.typography.titleMedium)
            when (signInState) {
                SignInState.Idle -> {
                    Text(
                        "צנחן מתחבר ישירות ל-OpenAI Skydive באמצעות מנוי ה-ChatGPT שלך.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Button(
                        onClick = onStartSignIn,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("התחבר עם קוד מכשיר", style = MaterialTheme.typography.labelLarge)
                    }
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
                        "הזן את הקוד החד-פעמי הזה בדפדפן כדי לאשר את צנחן:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = colors.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SelectionContainer {
                            Text(
                                text = signInState.userCode,
                                style = DeviceCodeTextStyle,
                                color = colors.onSurface,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { copyText(context, signInState.userCode, "קוד התחברות") },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) {
                            Text("העתק קוד")
                        }
                        Button(
                            onClick = {
                                copyText(context, signInState.userCode, "קוד התחברות")
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, signInState.verificationUrl.toUri()))
                                }
                            },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) {
                            Text("פתח בדפדפן")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Text("ממתין לאישור…", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                        TextButton(onClick = onCancelSignIn) { Text("ביטול") }
                    }
                }

                is SignInState.Failed -> {
                    Text(signInState.message, style = MaterialTheme.typography.bodyMedium, color = colors.error)
                    Button(
                        onClick = onStartSignIn,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("נסה שוב")
                    }
                }
            }
        }
    }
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
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text =
                when {
                    session.phase == SessionPhase.CONNECTING -> "מתחבר…"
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

                    session.micIssue != null -> {
                        hebrewStatusText(session.micIssue)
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    HorizontalDivider(color = colors.outlineVariant)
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
        color = colors.errorContainer,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) {
                    Text("סגור", color = colors.onErrorContainer)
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
                            Text("אתחל שירות עזר", color = colors.onErrorContainer)
                        }
                    }
                    if (onOpenShizuku != null) {
                        FilledTonalButton(
                            onClick = onOpenShizuku,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text("פתח Shizuku", color = colors.onErrorContainer)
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
        shape = MaterialTheme.shapes.small,
        color = if (active) accent.copy(alpha = 0.09f) else colors.surfaceContainer,
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = onDraftChange,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            placeholder = { Text(placeholder, color = colors.onSurfaceVariant) },
            maxLines = 3,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            colors =
                OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceContainer,
                    unfocusedContainerColor = colors.surfaceContainer,
                    focusedBorderColor = colors.primary,
                    unfocusedBorderColor = Color.Transparent,
                ),
        )
        val hasText = draft.isNotBlank()
        Surface(
            onClick = if (hasText) onSend else onDictate,
            shape = MaterialTheme.shapes.small,
            color = if (hasText) colors.primary else colors.surfaceContainerHigh,
            modifier = Modifier.size(48.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (hasText) SendIcon else DictateIcon,
                    contentDescription = if (hasText) "שלח" else "הכתבה",
                    tint = if (hasText) colors.onPrimary else colors.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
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

    SurfaceGroup {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "תצוגה חיה של המסך ברקע",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.primary,
                )
                if (preview != null) {
                    TextButton(onClick = { expanded = true }) {
                        Text("הגדל")
                    }
                }
            }

            if (preview != null && !preview.bitmap.isRecycled) {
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
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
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
