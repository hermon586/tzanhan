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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.colonelpanic8.freefall.auth.ChatGptAccount
import io.github.colonelpanic8.freefall.control.ScreenControlStatus
import io.github.colonelpanic8.freefall.control.ScreenRouteStatus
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
    var portalPortText by remember(settings.portalPort) { mutableStateOf(settings.portalPort.toString()) }
    var portalTokenText by remember { mutableStateOf("") }
    var showPortalEditor by remember { mutableStateOf(false) }
    var instructionsDraft by remember(settings.customInstructions) { mutableStateOf(settings.customInstructions) }
    var memoryKeyDraft by remember { mutableStateOf("") }
    var memoryValueDraft by remember { mutableStateOf("") }
    var showMemoryEditor by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (instructionsDraft.isNotBlank() || settings.customInstructions.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    instructionsDraft = ""
                                    onCustomInstructionsChange("")
                                },
                            ) {
                                Text("נקה")
                            }
                        }
                        Button(
                            onClick = {
                                onCustomInstructionsChange(instructionsDraft)
                                Toast.makeText(context, "ההוראות האישיות נשמרו.", Toast.LENGTH_SHORT).show()
                            },
                            enabled = dirty,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 42.dp),
                        ) {
                            Text("שמור")
                        }
                    }
                }
            }

            // 1c. Quick shortcuts permissions & on-device memory
            SectionLabel("קיצורים מהירים וזיכרון אישי", trailing = "${memoryEntries.size}/${MemoryLogic.MAX_ENTRIES}")
            SurfaceGroup {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("אנשי קשר (לווצאפ וחיוג לפי שם)", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (contactsGranted) {
                                    "מאושר — אפשר לומר \"שלח לדני בווצאפ\" או \"תתקשר לאמא\"."
                                } else {
                                    "מאפשר פתיחת צ׳אט ווצאפ וחיוג מיידי לפי שם איש קשר."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!contactsGranted) {
                            TextButton(onClick = onRequestContacts) { Text("אפשר") }
                        } else {
                            LeadGlyph(LeadGlyphKind.FILLED, LocalFreefallColors.current.success)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("חיוג ישיר", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (callGranted) {
                                    "מאושר — המודל מוציא את השיחה מיד."
                                } else {
                                    "אופציונלי. בלעדיו החייגן ייפתח עם המספר מוכן ללחיצה."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!callGranted) {
                            TextButton(onClick = onRequestCall) { Text("אפשר") }
                        } else {
                            LeadGlyph(LeadGlyphKind.FILLED, LocalFreefallColors.current.success)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                    if (showMemoryEditor) {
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
                                modifier = Modifier.heightIn(min = 42.dp),
                            ) {
                                Text("שמור בזיכרון")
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

            // 2. Screen control
            SectionLabel("שליטה במסך")
            val primaryBackend = settings.backends.firstOrNull() ?: "shizuku"
            SegmentedRow(
                options = listOf("shizuku" to "Shizuku", "accessibility" to "נגישות", "portal" to "Portal"),
                selected = primaryBackend,
                onSelect = onPreferredRouteChange,
            )

            if (virtualDisplaySupported) {
                SurfaceGroup {
                    SettingSwitchRow(
                        title = "מסך ברקע כברירת מחדל",
                        subtitle =
                            "כל שיחה תתחיל במסך נפרד. אפשר לעבור בין המסכים בקול בכל רגע.",
                        checked = settings.virtualDisplay,
                        onCheckedChange = onVirtualDisplayChange,
                    )
                }
            }

            SurfaceGroup {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    screenControl.routes.forEachIndexed { index, route ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
                        if (shizukuSupported) {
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
                            FilledTonalButton(
                                onClick = onRestartShizuku,
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text("אתחל", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        FilledTonalButton(
                            onClick = { showPortalEditor = !showPortalEditor },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Text("Portal", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    if (showPortalEditor) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
                                value = portalPortText,
                                onValueChange = { portalPortText = it.filter(Char::isDigit).take(5) },
                                label = { Text("פורט") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(0.35f),
                            )
                            OutlinedTextField(
                                value = portalTokenText,
                                onValueChange = { portalTokenText = it },
                                label = { Text(if (settings.hasPortalToken) "החלף אסימון" else "אסימון (Token)") },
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
                                onClick = {
                                    val port = portalPortText.toIntOrNull()?.coerceIn(1, 65535) ?: settings.portalPort
                                    onSavePortal(port, portalTokenText)
                                    portalTokenText = ""
                                    showPortalEditor = false
                                    onRefreshRoutes()
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("שמור Portal")
                            }
                        }
                    }
                }
            }

            // 2b. Voice Assistant
            SectionLabel("עוזר קולי ודיבור")
            val assistantSummary =
                buildList {
                    if (virtualDisplaySupported && settings.assistantHandsFree) add("מסך ברקע ללא ידיים")
                    if (settings.allowLockedAssistant) add("פועל גם כשנעול")
                    if (canReadNotifications && settings.shareNotificationSummary) add("תקציר התראות פעיל")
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
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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

            // 3. Overlay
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
                                if (canDrawOverlay) "מאושר — ציורים ובועה צפה פעילים" else "נדרש להצגת ציורים ובועת השליטה",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!canDrawOverlay && Build.VERSION.SDK_INT >= 26) {
                            TextButton(onClick = { context.openOverlayPermissionSettings() }) { Text("אפשר") }
                        } else {
                            LeadGlyph(LeadGlyphKind.FILLED, LocalFreefallColors.current.success)
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitchRow(
                        title = "בועת שליטה צפה",
                        subtitle = "כפתורי שליטה קומפקטיים הניתנים לגרירה מעל המסך",
                        checked = settings.floatingPill,
                        onCheckedChange = onFloatingPillChange,
                    )
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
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
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitchRow(
                        title = "הצג הקשות של Skydive",
                        subtitle = "אנימציית אדוות והחלקות בזמן פעולה",
                        checked = settings.tapFeedback,
                        onCheckedChange = onTapFeedbackChange,
                    )
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitchRow(
                        title = "הצג ציורים והערות",
                        subtitle = "מסתיר ציורים בלי למחוק אותם",
                        checked = settings.showInk,
                        onCheckedChange = onShowInkChange,
                    )
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitchRow(
                        title = "נקה ציורים בסיום",
                        subtitle = "מסיר סימונים אוטומטית כשהסשן מסתיים",
                        checked = settings.clearOnStop,
                        onCheckedChange = onClearOnStopChange,
                    )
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
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text("התנתק")
                        }
                    }
                }
            }

            // 6. About & MIT attribution
            SectionLabel("אודות וקרדיטים")
            SurfaceGroup {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("צנחן (Tzanhan)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "מבוסס על פרויקט הקוד הפתוח Freefall מאת Ivan Malison, תחת רישיון MIT.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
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
    Row(verticalAlignment = Alignment.CenterVertically) {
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
        if (!granted) TextButton(onClick = { request.launch(permission) }) { Text("אפשר") }
    }
}

@Composable
private fun VoiceAssistantSettingsPage(
    settings: SettingsSnapshot,
    signedIn: Boolean,
    screenControl: ScreenControlStatus,
    defaultAssistant: Boolean,
    microphoneGranted: Boolean,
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
    onAssistantRetriggerInterruptChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(onClick = onBack) { Text("חזרה") }
        Text("עוזר קולי", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onDone) { Text("סיום") }
    }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionLabel("הגדרה והרשאות")
        SurfaceGroup {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (signedIn) "מחובר לחשבון ChatGPT" else "התחבר לחשבון ChatGPT מהמסך הראשי.",
                    style = MaterialTheme.typography.titleMedium,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("מיקרופון", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (microphoneGranted) "ההרשאה אושרה" else "נדרש לבקשות קוליות",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!microphoneGranted) TextButton(onClick = onRequestMicrophone) { Text("אפשר") }
                }
                if (Build.VERSION.SDK_INT >= 37) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    HeadsetPermissionRow()
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Shizuku", style = MaterialTheme.typography.titleMedium)
                        Text(
                            screenControl.shizukuAccess?.let(::hebrewStatusText) ?: "בודק זמינות…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (virtualDisplaySupported && !screenControl.shizukuReady) {
                        TextButton(onClick = onRequestShizuku) { Text("הגדר") }
                    }
                }
                Text("תצוגה וירטואלית (מסך ברקע)", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        !virtualDisplaySupported -> "נדרש אנדרואיד 13 ומעלה עם Shizuku."
                        !screenControl.shizukuReady -> "הפעל את Shizuku ואשר את צנחן."
                        else -> screenControl.virtualDisplayStatus?.let(::hebrewStatusText) ?: "נבדק אוטומטית בהפעלת סשן."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("עוזר דיגיטלי ברירת מחדל", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (defaultAssistant) "צנחן מוגדר כעוזר ברירת המחדל שלך." else "בחר בצנחן כדי להפעיל ממחוות העוזר.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { context.openAssistantSettings() }) { Text("בחר") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
        SectionLabel("הפעלה והקראה קולית")
        SurfaceGroup {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (virtualDisplaySupported) {
                    SettingSwitchRow(
                        title = "מסך ברקע ללא ידיים",
                        subtitle =
                            "מפעיל ממחוות העוזר ישירות על מסך פרטי ברקע עם מיקרופון והקראה קולית. " +
                                "כשזה כבוי, מחוות העוזר פועלת על המסך שלך ועדיין אפשר לעבור לרקע בפקודה קולית.",
                        checked = settings.assistantHandsFree,
                        onCheckedChange = onAssistantHandsFreeChange,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitchRow(
                        title = "אפשר שימוש כשהמסך נעול",
                        subtitle =
                            "כל מי שיפעיל את צנחן יוכל להשתמש באפליקציות המחוברות ולשמוע תשובות בלי לפתוח נעילה.",
                        checked = settings.allowLockedAssistant,
                        onCheckedChange = onAllowLockedChange,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitchRow(
                        title = "שתף תקציר התראות",
                        subtitle =
                            "שולח עד 10 התראות אחרונות ל-Skydive בתחילת כל סשן במסך ברקע.",
                        checked = settings.shareNotificationSummary,
                        onCheckedChange = onNotificationSummaryChange,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("הקראת תשובות (TTS) על המסך הראשי", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "במסך ברקע התשובות תמיד מוקראות בקול. במצב רכב (Android Auto) נעשה שימוש בערוץ הניווט כדי שלא יושתק.",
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

        // 3. Interrupting
        SectionLabel("עצירה באמצע")
        SurfaceGroup {
            SettingSwitchRow(
                title = "מחוות העוזר קוטעת פעולה",
                subtitle =
                    "לחיצה נוספת על מחוות העוזר עוצרת דיבור ופעולות ממתינות ומתחילה בקשה חדשה.",
                checked = settings.assistantRetriggerInterrupt,
                onCheckedChange = onAssistantRetriggerInterruptChange,
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
internal fun SectionLabel(
    title: String,
    trailing: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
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
        color = MaterialTheme.colorScheme.surfaceContainerLow,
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
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LeadGlyph(glyph, color)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                .clip(RoundedCornerShape(14.dp))
                .background(colors.surfaceContainer)
                .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (isSelected) colors.surfaceContainerLow else Color.Transparent)
                        .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(value) }
                        .padding(horizontal = 2.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) colors.primary else colors.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}
