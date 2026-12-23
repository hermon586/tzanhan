@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.colonelpanic8.freefall.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.colonelpanic8.freefall.BuildConfig
import io.github.colonelpanic8.freefall.FreefallApplication
import io.github.colonelpanic8.freefall.auth.ChatGptAccount
import io.github.colonelpanic8.freefall.auth.SkydiveUsageClient
import io.github.colonelpanic8.freefall.auth.SkydiveUsageResult
import io.github.colonelpanic8.freefall.auth.SubscriptionAccess
import io.github.colonelpanic8.freefall.control.ScreenControlStatus
import io.github.colonelpanic8.freefall.control.ScreenRouteStatus
import io.github.colonelpanic8.freefall.control.ShizukuControlHost
import io.github.colonelpanic8.freefall.data.FreefallSettings
import io.github.colonelpanic8.freefall.data.MemoryEntry
import io.github.colonelpanic8.freefall.data.MemoryLogic
import io.github.colonelpanic8.freefall.data.OverlayRestMode
import io.github.colonelpanic8.freefall.data.SettingsSnapshot
import io.github.colonelpanic8.freefall.data.ThemeMode
import io.github.colonelpanic8.freefall.data.TtsMode

internal fun Context.openOverlayPermissionSettings() {
    try {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, "אשר לצנחן הצגה מעל אפליקציות אחרות בהגדרות אנדרואיד.", Toast.LENGTH_LONG).show()
    }
}

internal fun Context.openAssistantSettings() {
    try {
        startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "פתח הגדרות ← אפליקציות ← אפליקציות ברירת מחדל ← אפליקציית עוזר דיגיטלי.", Toast.LENGTH_LONG).show()
        }
    }
}

internal fun Context.openNotificationListenerSettings() {
    try {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, "פתח הגדרות ← התראות ← גישה להתראות.", Toast.LENGTH_LONG).show()
    }
}

internal fun Context.openAppDetailsSettings() {
    try {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, "פתח הגדרות ← אפליקציות ← צנחן ← 3 נקודות ← אפשר הגדרות מוגבלות.", Toast.LENGTH_LONG).show()
    }
}

internal fun Context.openBatteryOptimizationSettings() {
    try {
        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "הגדר את שימוש הסוללה של צנחן ל'ללא הגבלה' בהגדרות אנדרואיד.", Toast.LENGTH_LONG).show()
        }
    }
}

private enum class SettingsPage {
    MAIN,
    VOICE_ASSISTANT,
}

@Composable
internal fun SettingsSheet(
    settings: SettingsSnapshot,
    memoryEntries: List<MemoryEntry>,
    account: ChatGptAccount?,
    screenControl: ScreenControlStatus,
    canDrawOverlay: Boolean,
    canReadNotifications: Boolean,
    ignoringBatteryOptimizations: Boolean,
    shizukuSupported: Boolean,
    virtualDisplaySupported: Boolean,
    onDismiss: () -> Unit,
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
    onRequestShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onRestartShizuku: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRefreshRoutes: () -> Unit,
    onSavePortal: (Int, String) -> Unit,
    onFloatingPillChange: (Boolean) -> Unit,
    onRestModeChange: (OverlayRestMode) -> Unit,
    onTapFeedbackChange: (Boolean) -> Unit,
    onShowInkChange: (Boolean) -> Unit,
    onClearOnStopChange: (Boolean) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onSignOut: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var page by remember { mutableStateOf(SettingsPage.MAIN) }
    var instructionsDraft by remember(settings.customInstructions) { mutableStateOf(settings.customInstructions) }
    var memoryKeyDraft by remember { mutableStateOf("") }
    var memoryValueDraft by remember { mutableStateOf("") }
    var showMemoryEditor by remember { mutableStateOf(false) }
    val virtualDisplayAvailable = virtualDisplaySupported && screenControl.shizukuReady

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        if (page == SettingsPage.VOICE_ASSISTANT) {
            VoiceAssistantSettingsPage(
                settings = settings,
                signedIn = account != null,
                screenControl = screenControl,
                defaultAssistant = defaultAssistant,
                microphoneGranted = microphoneGranted,
                shizukuSupported = shizukuSupported,
                onRequestShizuku = onRequestShizuku,
                onRequestMicrophone = onRequestMicrophone,
                onAllowLockedChange = onAllowLockedChange,
                onNotificationSummaryChange = onNotificationSummaryChange,
                canReadNotifications = canReadNotifications,
                ignoringBatteryOptimizations = ignoringBatteryOptimizations,
                virtualDisplaySupported = virtualDisplaySupported,
                onBack = { page = SettingsPage.MAIN },
                onDone = onDismiss,
                onAssistantHandsFreeChange = onAssistantHandsFreeChange,
                onTtsModeChange = onTtsModeChange,
                onVolumeInterruptChange = onVolumeInterruptChange,
                onAssistantRetriggerInterruptChange = onAssistantRetriggerInterruptChange,
            )
            return@ModalBottomSheet
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("הגדרות", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onDismiss) { Text("סיום") }
        }
        Hairline(Modifier.padding(top = 8.dp))
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Reasoning effort
            SectionLabel("רמת חשיבה", trailing = "מהסשן הבא")
            SegmentedRow(
                options = FreefallSettings.EFFORTS.map { it to effortLabelHebrew(it) },
                selected = settings.effort,
                onSelect = onEffortChange,
            )

            // 1b. Custom instructions
            SectionLabel("הוראות אישיות למודל", trailing = "אופציונלי")
            SurfaceGroup {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "מתווסף לכל סשן כדי לכוון את הסגנון או הכללים של Skydive.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = instructionsDraft,
                        onValueChange = { instructionsDraft = it.take(1000) },
                        placeholder = {
                            Text("לדוגמה: תמיד תענה במשפט קצר. לפני שליחת הודעה בווצאפ תשאל אישור.")
                        },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                    )
                    val dirty = instructionsDraft.trim() != settings.customInstructions.trim()
                    val hasAnyInstructions =
                        instructionsDraft.isNotBlank() || settings.customInstructions.isNotBlank()
                    AnimatedVisibility(visible = dirty || hasAnyInstructions) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (hasAnyInstructions) {
                                TextButton(
                                    onClick = {
                                        instructionsDraft = ""
                                        onCustomInstructionsChange("")
                                    },
                                ) {
                                    Text("נקה")
                                }
                            }
                            if (dirty) {
                                Button(
                                    onClick = {
                                        onCustomInstructionsChange(instructionsDraft)
                                        Toast.makeText(context, "ההוראות האישיות נשמרו.", Toast.LENGTH_SHORT).show()
                                    },
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("שמור")
                                }
                            }
                        }
                    }
                }
            }

            // 1c. Quick shortcuts permissions & on-device memory
            SectionLabel("קיצורים מהירים וזיכרון אישי", trailing = "${memoryEntries.size}/${MemoryLogic.MAX_ENTRIES}")
            SurfaceGroup {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (contactsGranted && callGranted) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("הרשאות קיצורי דרך", style = MaterialTheme.typography.titleMedium)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                GrantedPermissionBadge("אנשי קשר · מאושר")
                                GrantedPermissionBadge("חיוג ישיר · מאושר")
                            }
                        }
                    } else {
                        if (contactsGranted) {
                            CompactGrantedRow(title = "אנשי קשר (לווצאפ וחיוג לפי שם)")
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("אנשי קשר (לווצאפ וחיוג לפי שם)", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "מאפשר פתיחת צ׳אט ווצאפ וחיוג מיידי לפי שם איש קשר.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = onRequestContacts) { Text("אפשר") }
                            }
                        }
                        Hairline()
                        if (callGranted) {
                            CompactGrantedRow(title = "חיוג ישיר")
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("חיוג ישיר", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "אופציונלי. בלעדיו החייגן ייפתח עם המספר מוכן ללחיצה.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = onRequestCall) { Text("אפשר") }
                            }
                        }
                    }
                    Hairline()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("זיכרון מקומי על המכשיר", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "נשמר מקומית, נשלח ל-Skydive בתחילת כל סשן ונמחק בהתנתקות.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { showMemoryEditor = !showMemoryEditor }) {
                            Text(if (showMemoryEditor) "סגור" else "הוסף")
                        }
                    }
                    AnimatedVisibility(visible = showMemoryEditor) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = memoryKeyDraft,
                                onValueChange = { memoryKeyDraft = it.take(MemoryLogic.MAX_KEY_CHARS) },
                                label = { Text("מפתח (למשל: בית, אשתי, חניה)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.small,
                            )
                            OutlinedTextField(
                                value = memoryValueDraft,
                                onValueChange = { memoryValueDraft = it.take(MemoryLogic.MAX_VALUE_CHARS) },
                                label = { Text("ערך (למשל: רחוב הרצל 12, או 050...)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.small,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Button(
                                    onClick = {
                                        onRememberMemory(memoryKeyDraft, memoryValueDraft)
                                        memoryKeyDraft = ""
                                        memoryValueDraft = ""
                                        showMemoryEditor = false
                                    },
                                    enabled = memoryKeyDraft.isNotBlank() && memoryValueDraft.isNotBlank(),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("שמור בזיכרון")
                                }
                            }
                        }
                    }
                    if (memoryEntries.isEmpty()) {
                        Text(
                            "עדיין אין פריטים שמורים. אפשר גם לומר למודל \"תזכור שחניתי ב-B14\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        memoryEntries.forEach { entry ->
                            Hairline()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(entry.key, style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        entry.value,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { onForgetMemory(entry.key) }) { Text("מחק") }
                            }
                        }
                        if (memoryEntries.size > 1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(onClick = onClearMemory) {
                                    Text("נקה את כל הזיכרון", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }

            // 2. Screen control (context-aware progressive disclosure)
            ScreenControlSection(
                settings = settings,
                screenControl = screenControl,
                shizukuSupported = shizukuSupported,
                virtualDisplaySupported = virtualDisplaySupported,
                onPreferredRouteChange = onPreferredRouteChange,
                onVirtualDisplayChange = onVirtualDisplayChange,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onRequestShizuku = onRequestShizuku,
                onOpenShizuku = onOpenShizuku,
                onRestartShizuku = onRestartShizuku,
                onRefreshRoutes = onRefreshRoutes,
                onSavePortal = onSavePortal,
            )

            // 2b. Voice Assistant
            SectionLabel("עוזר קולי ודיבור")
            val ttsSummary =
                when (settings.ttsMode) {
                    TtsMode.ALWAYS -> "הקראה קולית: תמיד"
                    TtsMode.BLUETOOTH -> "הקראה קולית: רכב/BT"
                    TtsMode.LOCKED -> if (virtualDisplayAvailable) "הקראה קולית: כשנעול" else null
                    TtsMode.OFF -> null
                }
            val assistantSummary =
                buildList {
                    if (defaultAssistant) add("עוזר ברירת מחדל")
                    if (virtualDisplayAvailable && settings.assistantHandsFree) add("מסך ברקע ללא ידיים")
                    if (settings.canUseLockedAssistant(
                            defaultAssistant = defaultAssistant,
                            signedIn = account != null,
                            microphoneGranted = microphoneGranted,
                            virtualDisplayAvailable = virtualDisplayAvailable,
                        )
                    ) {
                        add("פועל גם כשנעול")
                    }
                    if (virtualDisplayAvailable && canReadNotifications && settings.shareNotificationSummary) {
                        add("תקציר התראות פעיל")
                    }
                    if (ttsSummary != null) add(ttsSummary)
                    if (isEmpty()) add("מחוות, הרשאות והקראה קולית")
                }.joinToString(" · ")
            SurfaceGroup(
                modifier = Modifier.clickable { page = SettingsPage.VOICE_ASSISTANT },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("עוזר קולי", style = MaterialTheme.typography.titleMedium)
                        Text(
                            assistantSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "הגדרה",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // 3. Overlay (context-aware progressive disclosure)
            SectionLabel("שכבת ציור ובועה צפה")
            SurfaceGroup {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("הצגה מעל אפליקציות אחרות", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (canDrawOverlay) {
                                    "מאושר: ציורים ובועה צפה פעילים"
                                } else {
                                    "נדרש להצגת ציורים ובועת השליטה"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!canDrawOverlay && Build.VERSION.SDK_INT >= 26) {
                            TextButton(onClick = { context.openOverlayPermissionSettings() }) { Text("אפשר") }
                        } else if (canDrawOverlay) {
                            LeadGlyph(LeadGlyphKind.FILLED, LocalFreefallColors.current.success)
                        }
                    }
                    AnimatedVisibility(visible = canDrawOverlay) {
                        Column {
                            Hairline(Modifier.padding(vertical = 8.dp))
                            SettingSwitchRow(
                                title = "בועת שליטה צפה",
                                subtitle = "כפתורי שליטה קומפקטיים הניתנים לגרירה מעל המסך",
                                checked = settings.floatingPill,
                                onCheckedChange = onFloatingPillChange,
                            )
                            AnimatedVisibility(visible = settings.floatingPill) {
                                Column {
                                    Hairline(Modifier.padding(vertical = 8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text("צורה במנוחה", style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                "איך הבועה נראית אחרי 4 שניות",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Box(Modifier.fillMaxWidth(0.45f)) {
                                            SegmentedRow(
                                                options = listOf("BEAD" to "נקודה", "PILL" to "בועה"),
                                                selected = settings.restMode.name,
                                                onSelect = { onRestModeChange(OverlayRestMode.valueOf(it)) },
                                            )
                                        }
                                    }
                                }
                            }
                            Hairline(Modifier.padding(vertical = 8.dp))
                            SettingSwitchRow(
                                title = "הצג הקשות של Skydive",
                                subtitle = "אנימציית אדוות והחלקות בזמן פעולה",
                                checked = settings.tapFeedback,
                                onCheckedChange = onTapFeedbackChange,
                            )
                            Hairline(Modifier.padding(vertical = 8.dp))
                            SettingSwitchRow(
                                title = "הצג ציורים והערות",
                                subtitle = "מסתיר ציורים בלי למחוק אותם",
                                checked = settings.showInk,
                                onCheckedChange = onShowInkChange,
                            )
                            AnimatedVisibility(visible = settings.showInk) {
                                Column {
                                    Hairline(Modifier.padding(vertical = 8.dp))
                                    SettingSwitchRow(
                                        title = "נקה ציורים בסיום",
                                        subtitle = "מסיר סימונים אוטומטית כשהסשן מסתיים",
                                        checked = settings.clearOnStop,
                                        onCheckedChange = onClearOnStopChange,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Appearance
            SectionLabel("מראה")
            SegmentedRow(
                options = listOf("SYSTEM" to "מערכת", "LIGHT" to "בהיר", "DARK" to "כהה"),
                selected = settings.themeMode.name,
                onSelect = { onThemeModeChange(ThemeMode.valueOf(it)) },
            )

            // 5. Account
            if (account != null) {
                SectionLabel("חשבון")
                SurfaceGroup {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(account.description, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "מנוי ChatGPT · חיבור Skydive WebRTC",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(
                                onClick = onSignOut,
                                border = LocalFreefallColors.current.border,
                                shape = MaterialTheme.shapes.small,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Text("התנתק")
                            }
                        }
                        Hairline()
                        AccountUsage(account)
                    }
                }
            }

            // 6. About & MIT attribution
            SectionLabel("אודות וקרדיטים")
            SurfaceGroup {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FreefallMark(size = 40.dp)
                        Column(Modifier.weight(1f)) {
                            Text("צנחן (Tzanhan) v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "עוזר קולי בעברית לאנדרואיד",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Hairline()
                    Text("פיתוח ותחזוקה", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ProjectLink("נאור חרמון (@hermon586)", "https://github.com/hermon586/tzanhan")
                    Hairline()
                    Text(
                        "מבוסס על פרויקט הקוד הפתוח Freefall מאת Ivan Malison, תחת רישיון MIT.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ProjectLink(
                        "פרויקט Freefall ב־GitHub",
                        "https://github.com/colonelpanic8/freefall",
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ProjectLink(
    label: String,
    url: String,
) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    Row(
        modifier =
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) {
                runCatching { uriHandler.openUri(url) }.onFailure {
                    Toast.makeText(context, "לא ניתן לפתוח את הקישור בדפדפן.", Toast.LENGTH_SHORT).show()
                }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        Text("↖", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    }
}

internal fun SettingsSnapshot.canUseLockedAssistant(
    defaultAssistant: Boolean,
    signedIn: Boolean,
    microphoneGranted: Boolean,
    virtualDisplayAvailable: Boolean,
): Boolean =
    defaultAssistant && signedIn && microphoneGranted && allowLockedAssistant &&
        virtualDisplayAvailable && (assistantHandsFree || (virtualDisplay && liveMic))

internal fun ScreenControlStatus.isShizukuInstalled(shizukuSupported: Boolean): Boolean =
    shizukuSupported &&
        shizukuAccess != null &&
        shizukuAccess != ShizukuControlHost.NOT_INSTALLED

@Composable
private fun ColumnScope.ScreenControlSection(
    settings: SettingsSnapshot,
    screenControl: ScreenControlStatus,
    shizukuSupported: Boolean,
    virtualDisplaySupported: Boolean,
    onPreferredRouteChange: (String) -> Unit,
    onVirtualDisplayChange: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onRestartShizuku: () -> Unit,
    onRefreshRoutes: () -> Unit,
    onSavePortal: (Int, String) -> Unit,
) {
    val primaryBackend = settings.backends.firstOrNull() ?: "shizuku"
    val accessibilityRoute = screenControl.routes.firstOrNull { it.id == "accessibility" }
    val shizukuRoute = screenControl.routes.firstOrNull { it.id == "shizuku" }
    val portalRoute = screenControl.routes.firstOrNull { it.id == "portal" }

    val shizukuInstalled = screenControl.isShizukuInstalled(shizukuSupported)
    val virtualDisplayAvailable = virtualDisplaySupported && screenControl.shizukuReady
    val shizukuInUse =
        shizukuSupported &&
            (screenControl.shizukuReady || (primaryBackend == "shizuku" && shizukuInstalled))
    val portalInUse = primaryBackend == "portal" || settings.hasPortalToken
    val advancedModeActive = shizukuInUse || portalInUse || accessibilityRoute == null

    var showAdvanced by remember { mutableStateOf(false) }
    var showPortalEditor by remember { mutableStateOf(false) }
    var portalPortText by remember(settings.portalPort) { mutableStateOf(settings.portalPort.toString()) }
    var portalTokenText by remember { mutableStateOf("") }

    SectionLabel("שליטה במסך")

    if (!advancedModeActive) {
        val context = LocalContext.current
        if (settings.virtualDisplay) {
            SurfaceGroup {
                SettingSwitchRow(
                    title = "מסך ברקע כברירת מחדל",
                    subtitle = "מופעל כרגע אך Shizuku אינו זמין. כבה כדי לעבוד על המסך הראשי או הפעל את Shizuku.",
                    checked = settings.virtualDisplay,
                    onCheckedChange = onVirtualDisplayChange,
                )
            }
        }
        SurfaceGroup {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                RouteStatusRow(checkNotNull(accessibilityRoute))
                if (Build.VERSION.SDK_INT >= 30) {
                    if (accessibilityRoute.health == ScreenRouteStatus.Health.READY) {
                        FilledTonalButton(
                            onClick = onOpenAccessibilitySettings,
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Text("הגדרות נגישות", style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        if (Build.VERSION.SDK_INT >= 33) {
                            Text(
                                text =
                                    "באנדרואיד 13+: קודם נסה להפעיל נגישות. אם המתג חסום באפור, " +
                                        "פתח 'פרטי אפליקציה' ← 3 נקודות (⋮) ← אפשר הגדרות מוגבלות, וחזור להפעיל.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onOpenAccessibilitySettings,
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text("הפעל נגישות מובנית", style = MaterialTheme.typography.labelLarge)
                            }
                            if (Build.VERSION.SDK_INT >= 33) {
                                FilledTonalButton(
                                    onClick = { context.openAppDetailsSettings() },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Text("פרטי אפליקציה", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
                Hairline()
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { showAdvanced = !showAdvanced }
                            .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "אפשרויות מתקדמות",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "מסך ברקע, שימוש כשהמכשיר נעול וחיבור לשרת מקומי",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        if (showAdvanced) KeyboardArrowUpIcon else KeyboardArrowDownIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AnimatedVisibility(visible = showAdvanced) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Hairline()
                        Text(
                            "עדיפות מסלול שליטה",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SegmentedRow(
                            options = listOf("accessibility" to "נגישות", "shizuku" to "Shizuku", "portal" to "Portal"),
                            selected = primaryBackend,
                            onSelect = onPreferredRouteChange,
                        )
                        if (shizukuSupported && shizukuRoute != null) {
                            Hairline()
                            RouteStatusRow(shizukuRoute)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = onRequestShizuku,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Text("אשר Shizuku", style = MaterialTheme.typography.labelLarge)
                                }
                                FilledTonalButton(
                                    onClick = onOpenShizuku,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Text("פתח Shizuku", style = MaterialTheme.typography.labelLarge)
                                }
                                if (shizukuInstalled) {
                                    FilledTonalButton(
                                        onClick = onRestartShizuku,
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        shape = MaterialTheme.shapes.small,
                                    ) {
                                        Text("אתחל", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                        if (portalRoute != null) {
                            Hairline()
                            RouteStatusRow(portalRoute)
                            FilledTonalButton(
                                onClick = { showPortalEditor = !showPortalEditor },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text(
                                    if (showPortalEditor) "סגור עורך Portal" else "הגדר Portal",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                            AnimatedVisibility(visible = showPortalEditor) {
                                PortalEditorBlock(
                                    portText = portalPortText,
                                    onPortChange = { portalPortText = it },
                                    tokenText = portalTokenText,
                                    onTokenChange = { portalTokenText = it },
                                    hasPortalToken = settings.hasPortalToken,
                                    onRefreshRoutes = onRefreshRoutes,
                                    onSave = {
                                        val port = portalPortText.toIntOrNull()?.coerceIn(1, 65535) ?: settings.portalPort
                                        onSavePortal(port, portalTokenText)
                                        portalTokenText = ""
                                        showPortalEditor = false
                                        onRefreshRoutes()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    if (accessibilityRoute != null || shizukuSupported) {
        SegmentedRow(
            options = listOf("shizuku" to "Shizuku", "accessibility" to "נגישות", "portal" to "Portal"),
            selected = primaryBackend,
            onSelect = onPreferredRouteChange,
        )
    }

    AnimatedVisibility(visible = virtualDisplayAvailable || settings.virtualDisplay) {
        SurfaceGroup {
            SettingSwitchRow(
                title = "מסך ברקע כברירת מחדל",
                subtitle =
                    if (virtualDisplayAvailable) {
                        "כל שיחה תתחיל במסך נפרד. אפשר לעבור בין המסכים בקול בכל רגע."
                    } else {
                        "מופעל כרגע אך Shizuku אינו זמין. כבה כדי לעבוד על המסך הראשי או הפעל את Shizuku."
                    },
                checked = settings.virtualDisplay,
                onCheckedChange = onVirtualDisplayChange,
            )
        }
    }

    val visibleRoutes =
        buildList {
            if (accessibilityRoute != null) add(accessibilityRoute)
            if (shizukuRoute != null && (shizukuInUse || showAdvanced)) add(shizukuRoute)
            if (portalRoute != null && (portalInUse || showPortalEditor || showAdvanced || accessibilityRoute == null)) {
                add(portalRoute)
            }
        }

    SurfaceGroup {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            visibleRoutes.forEachIndexed { index, route ->
                if (index > 0) Hairline()
                RouteStatusRow(route)
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (Build.VERSION.SDK_INT >= 30) {
                    FilledTonalButton(
                        onClick = onOpenAccessibilitySettings,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text("הגדרות נגישות", style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (shizukuInUse) {
                    if (!screenControl.shizukuReady) {
                        FilledTonalButton(
                            onClick = onRequestShizuku,
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Text("אשר Shizuku", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    FilledTonalButton(
                        onClick = onOpenShizuku,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text("פתח Shizuku", style = MaterialTheme.typography.labelLarge)
                    }
                    if (screenControl.shizukuReady || shizukuRoute?.health == ScreenRouteStatus.Health.ERROR) {
                        FilledTonalButton(
                            onClick = onRestartShizuku,
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Text("אתחל", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                } else if (shizukuSupported && showAdvanced) {
                    FilledTonalButton(
                        onClick = onRequestShizuku,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text("אשר Shizuku", style = MaterialTheme.typography.labelLarge)
                    }
                    FilledTonalButton(
                        onClick = onOpenShizuku,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text("פתח Shizuku", style = MaterialTheme.typography.labelLarge)
                    }
                } else if (shizukuSupported) {
                    TextButton(
                        onClick = { showAdvanced = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("הגדר Shizuku")
                    }
                }
                if (portalInUse || showPortalEditor || accessibilityRoute == null) {
                    FilledTonalButton(
                        onClick = { showPortalEditor = !showPortalEditor },
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            if (showPortalEditor) "סגור Portal" else "הגדר Portal",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                } else {
                    TextButton(
                        onClick = { showPortalEditor = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("הגדר Portal")
                    }
                }
            }

            AnimatedVisibility(visible = showPortalEditor) {
                PortalEditorBlock(
                    portText = portalPortText,
                    onPortChange = { portalPortText = it },
                    tokenText = portalTokenText,
                    onTokenChange = { portalTokenText = it },
                    hasPortalToken = settings.hasPortalToken,
                    onRefreshRoutes = onRefreshRoutes,
                    onSave = {
                        val port = portalPortText.toIntOrNull()?.coerceIn(1, 65535) ?: settings.portalPort
                        onSavePortal(port, portalTokenText)
                        portalTokenText = ""
                        showPortalEditor = false
                        onRefreshRoutes()
                    },
                )
            }
        }
    }
}

@Composable
private fun PortalEditorBlock(
    portText: String,
    onPortChange: (String) -> Unit,
    tokenText: String,
    onTokenChange: (String) -> Unit,
    hasPortalToken: Boolean,
    onRefreshRoutes: () -> Unit,
    onSave: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hairline()
        Text(
            "שרת Portal מקומי (127.0.0.1)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = portText,
                onValueChange = { onPortChange(it.filter(Char::isDigit).take(5)) },
                label = { Text("פורט") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(0.35f),
            )
            OutlinedTextField(
                value = tokenText,
                onValueChange = onTokenChange,
                label = { Text(if (hasPortalToken) "החלף אסימון" else "אסימון (Token)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.weight(0.65f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onRefreshRoutes) { Text("בדוק") }
            Button(
                onClick = onSave,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("שמור Portal")
            }
        }
    }
}

@Composable
private fun GrantedPermissionBadge(label: String) {
    val extra = LocalFreefallColors.current
    Surface(
        shape = CircleShape,
        color = extra.success.copy(alpha = 0.1f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LeadGlyph(LeadGlyphKind.FILLED, extra.success)
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun CompactGrantedRow(title: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        GrantedPermissionBadge("מאושר")
    }
}

@RequiresApi(37)
@Composable
private fun HeadsetPermissionRow() {
    val context = LocalContext.current
    val permission = Manifest.permission.BLUETOOTH_CONNECT

    fun allowed() = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = allowed() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text("אוזניות Bluetooth", style = MaterialTheme.typography.titleMedium)
            Text(
                if (granted) {
                    "גישה למכשירים קרובים מאושרת לפקודות קול מהאוזניות."
                } else {
                    "אופציונלי. מאפשר להשתמש במיקרופון של האוזניות שהפעילו את צנחן."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!granted) {
            TextButton(onClick = { request.launch(permission) }) { Text("אפשר") }
        } else {
            LeadGlyph(LeadGlyphKind.FILLED, LocalFreefallColors.current.success)
        }
    }
}

@Composable
private fun VoiceAssistantSettingsPage(
    settings: SettingsSnapshot,
    signedIn: Boolean,
    screenControl: ScreenControlStatus,
    defaultAssistant: Boolean,
    microphoneGranted: Boolean,
    shizukuSupported: Boolean,
    onRequestShizuku: () -> Unit,
    onRequestMicrophone: () -> Unit,
    onAllowLockedChange: (Boolean) -> Unit,
    onNotificationSummaryChange: (Boolean) -> Unit,
    canReadNotifications: Boolean,
    ignoringBatteryOptimizations: Boolean,
    virtualDisplaySupported: Boolean,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onAssistantHandsFreeChange: (Boolean) -> Unit,
    onTtsModeChange: (TtsMode) -> Unit,
    onVolumeInterruptChange: (Boolean) -> Unit,
    onAssistantRetriggerInterruptChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val virtualDisplayReady = virtualDisplaySupported && screenControl.shizukuReady
    val shizukuInstalled = screenControl.isShizukuInstalled(shizukuSupported)
    val showShizukuRow = shizukuSupported && (screenControl.shizukuReady || shizukuInstalled)

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(onClick = onBack) { Text("חזרה") }
        Text("עוזר קולי", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onDone) { Text("סיום") }
    }
    Hairline(Modifier.padding(top = 8.dp))
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionLabel("הגדרה והרשאות")
        SurfaceGroup {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        if (signedIn) "מחובר לחשבון ChatGPT" else "התחבר לחשבון ChatGPT מהמסך הראשי.",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (signedIn) {
                        LeadGlyph(LeadGlyphKind.FILLED, LocalFreefallColors.current.success)
                    }
                }
                Hairline()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("מיקרופון", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (microphoneGranted) "ההרשאה אושרה" else "נדרש לבקשות קוליות",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!microphoneGranted) {
                        TextButton(onClick = onRequestMicrophone) { Text("אפשר") }
                    } else {
                        LeadGlyph(LeadGlyphKind.FILLED, LocalFreefallColors.current.success)
                    }
                }
                if (Build.VERSION.SDK_INT >= 37) {
                    Hairline()
                    HeadsetPermissionRow()
                }
                Hairline()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("עוזר דיגיטלי ברירת מחדל", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (defaultAssistant) {
                                "צנחן מוגדר כעוזר ברירת המחדל שלך."
                            } else {
                                "בחר בצנחן כדי להפעיל ממחוות העוזר."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (defaultAssistant) {
                        LeadGlyph(LeadGlyphKind.FILLED, LocalFreefallColors.current.success)
                    }
                    TextButton(onClick = { context.openAssistantSettings() }) {
                        Text(if (defaultAssistant) "שנה" else "בחר")
                    }
                }
                if (showShizukuRow) {
                    Hairline()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Shizuku", style = MaterialTheme.typography.titleMedium)
                            val shizukuSubtitle =
                                if (screenControl.shizukuReady) {
                                    screenControl.shizukuAccess?.let(::hebrewStatusText) ?: "Shizuku פעיל ומאושר לצנחן."
                                } else {
                                    val base = screenControl.shizukuAccess?.let(::hebrewStatusText) ?: "בודק זמינות…"
                                    "$base (אופציונלי למסך ברקע ומכשיר נעול)"
                                }
                            Text(
                                shizukuSubtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!screenControl.shizukuReady) {
                            TextButton(onClick = onRequestShizuku) { Text("הגדר") }
                        } else {
                            LeadGlyph(LeadGlyphKind.FILLED, LocalFreefallColors.current.success)
                        }
                    }
                }
                AnimatedVisibility(visible = virtualDisplayReady) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Hairline()
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("תצוגה וירטואלית (מסך ברקע)", style = MaterialTheme.typography.titleMedium)
                            Text(
                                screenControl.virtualDisplayStatus?.let(::hebrewStatusText)
                                    ?: "נבדק אוטומטית בהפעלת סשן.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Hairline()
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("גישה להתראות", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    if (canReadNotifications) {
                                        "מאושר. פתיחת רשימת ההתראות במסך הווירטואלי חושפת את תוכנן ל-Skydive."
                                    } else {
                                        "אפשר לצנחן לקרוא, לפתוח ולנקות התראות במסך הרקע."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!canReadNotifications) {
                                TextButton(onClick = { context.openNotificationListenerSettings() }) { Text("אפשר") }
                            } else {
                                LeadGlyph(LeadGlyphKind.FILLED, LocalFreefallColors.current.success)
                            }
                        }
                    }
                }
                Hairline()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("סוללה ללא הגבלה", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (ignoringBatteryOptimizations) {
                                "החרגה פעילה. עוזר לחיבור מהיר יותר אחרי מצב שינה."
                            } else {
                                "החרגה מחיסכון בסוללה עוזרת לצנחן להתחבר מהר יותר."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!ignoringBatteryOptimizations) {
                        TextButton(onClick = { context.openBatteryOptimizationSettings() }) { Text("אפשר") }
                    } else {
                        LeadGlyph(LeadGlyphKind.FILLED, LocalFreefallColors.current.success)
                    }
                }
            }
        }

        // 2. Session & speech
        val showHandsFree = virtualDisplayReady || (virtualDisplaySupported && shizukuInstalled && settings.assistantHandsFree)
        val showAllowLocked = virtualDisplayReady || settings.allowLockedAssistant
        val showNotifSummary = (virtualDisplayReady && canReadNotifications) || settings.shareNotificationSummary
        SectionLabel("הפעלה והקראה קולית")
        SurfaceGroup {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AnimatedVisibility(visible = showHandsFree) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SettingSwitchRow(
                            title = "מסך ברקע ללא ידיים",
                            subtitle =
                                "מפעיל ממחוות העוזר ישירות על מסך פרטי ברקע עם מיקרופון והקראה קולית. " +
                                    "כשזה כבוי, מחוות העוזר פועלת על המסך שלך ועדיין אפשר לעבור לרקע בפקודה קולית.",
                            checked = settings.assistantHandsFree,
                            onCheckedChange = onAssistantHandsFreeChange,
                        )
                        Hairline()
                    }
                }
                AnimatedVisibility(visible = showAllowLocked) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SettingSwitchRow(
                            title = "אפשר שימוש כשהמסך נעול",
                            subtitle =
                                if (settings.allowLockedAssistant && !settings.assistantHandsFree && !settings.virtualDisplay) {
                                    "כדי שיעבוד כשהמסך נעול, הפעל גם 'מסך ברקע ללא ידיים' או 'מסך ברקע כברירת מחדל'."
                                } else {
                                    "כל מי שיפעיל את צנחן יוכל להשתמש באפליקציות המחוברות ולשמוע תשובות בלי לפתוח נעילה."
                                },
                            checked = settings.allowLockedAssistant,
                            onCheckedChange = onAllowLockedChange,
                        )
                        Hairline()
                    }
                }
                AnimatedVisibility(visible = showNotifSummary) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SettingSwitchRow(
                            title = "שתף תקציר התראות",
                            subtitle =
                                "שולח עד 10 התראות אחרונות ל-Skydive בתחילת כל סשן במסך ברקע.",
                            checked = settings.shareNotificationSummary,
                            onCheckedChange = onNotificationSummaryChange,
                        )
                        Hairline()
                    }
                }
                if (!virtualDisplayReady && virtualDisplaySupported) {
                    Text(
                        text = "מצב מסך ברקע, שימוש כשהמסך נעול ותקציר התראות זמינים כשמחברים את Shizuku.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Hairline()
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (virtualDisplayReady) "הקראת תשובות (TTS) על המסך הראשי" else "הקראת תשובות בקול (TTS)",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (virtualDisplayReady) {
                            "במסך ברקע התשובות תמיד מוקראות בקול. במצב רכב (Android Auto) נעשה שימוש בערוץ הניווט כדי שלא יושתק."
                        } else {
                            "קובע מתי צנחן יקריא תשובות בקול. במצב רכב (Android Auto) נעשה שימוש בערוץ הניווט כדי שלא יושתק."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SegmentedRow(
                    options = listOf("OFF" to "כבוי", "LOCKED" to "כשנעול", "BLUETOOTH" to "רכב/BT", "ALWAYS" to "תמיד"),
                    selected = settings.ttsMode.name,
                    onSelect = { onTtsModeChange(TtsMode.valueOf(it)) },
                )
            }
        }

        if (Build.VERSION.SDK_INT >= 30 || defaultAssistant) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionLabel("עצירה באמצע")
                SurfaceGroup {
                    if (Build.VERSION.SDK_INT >= 30) {
                        SettingSwitchRow(
                            title = "לחיצה כפולה על הנמכת עוצמה",
                            subtitle = "עוצרת את המשימה כשהנגישות המובנית פעילה. עוצמת השמע תרד כרגיל.",
                            checked = settings.volumeInterrupt,
                            onCheckedChange = onVolumeInterruptChange,
                        )
                    }
                    if (defaultAssistant) {
                        SettingSwitchRow(
                            title = "מחוות העוזר קוטעת פעולה",
                            subtitle =
                                "לחיצה נוספת על מחוות העוזר עוצרת דיבור ופעולות ממתינות ומתחילה בקשה חדשה.",
                            checked = settings.assistantRetriggerInterrupt,
                            onCheckedChange = onAssistantRetriggerInterruptChange,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** Checked once each time the account section opens; nothing outlives the section or the signed-in account. */
@Composable
private fun AccountUsage(account: ChatGptAccount) {
    val app = LocalContext.current.applicationContext as? FreefallApplication ?: return
    val client = remember(app) { SkydiveUsageClient(SubscriptionAccess(app.accountStore)) }
    var refreshes by remember(account) { mutableIntStateOf(0) }
    var result by remember(account) { mutableStateOf<SkydiveUsageResult?>(null) }
    LaunchedEffect(account, refreshes) {
        result = null
        result = client.fetch()
    }
    val now = remember(result) { System.currentTimeMillis() }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("שימוש ב-Skydive", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { refreshes++ }, enabled = result != null) { Text("רענן") }
    }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    when (val current = result) {
        null -> {
            Text("בודק את השימוש…", style = MaterialTheme.typography.bodySmall, color = secondary)
        }

        is SkydiveUsageResult.Failed -> {
            Text(usageFailureHebrew(current.failure), style = MaterialTheme.typography.bodySmall, color = secondary)
        }

        is SkydiveUsageResult.Reported -> {
            current.usage.windows.forEach { window ->
                Text(usageWindowHebrew(window, now), style = MaterialTheme.typography.bodyMedium)
            }
            usageWarningHebrew(current.usage)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
internal fun SectionLabel(
    title: String,
    trailing: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun SurfaceGroup(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = LocalFreefallColors.current.border,
    ) {
        Box(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
                .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun RouteStatusRow(route: ScreenRouteStatus) {
    val extra = LocalFreefallColors.current
    val (glyph, color) =
        when (route.health) {
            ScreenRouteStatus.Health.READY -> LeadGlyphKind.FILLED to extra.success
            ScreenRouteStatus.Health.SETUP_NEEDED -> LeadGlyphKind.RING to extra.amber
            ScreenRouteStatus.Health.ERROR -> LeadGlyphKind.FILLED to MaterialTheme.colorScheme.error
        }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LeadGlyph(glyph, color)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(route.label, style = MaterialTheme.typography.titleMedium)
            Text(
                hebrewStatusText(route.detail),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun SegmentedRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectableGroup()
                .clip(MaterialTheme.shapes.small)
                .background(colors.surfaceContainerLow)
                .border(LocalFreefallColors.current.border, MaterialTheme.shapes.small)
                .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            val fill by animateColorAsState(
                targetValue = if (isSelected) colors.primaryContainer else Color.Transparent,
                animationSpec = tween(180),
                label = "Option selection",
            )
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(fill)
                        .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(value) }
                        .padding(horizontal = 2.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}
