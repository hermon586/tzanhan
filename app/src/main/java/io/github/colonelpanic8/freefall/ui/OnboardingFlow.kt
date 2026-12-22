package io.github.colonelpanic8.freefall.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.colonelpanic8.freefall.auth.ChatGptAccount
import io.github.colonelpanic8.freefall.auth.SignInState
import io.github.colonelpanic8.freefall.control.ScreenControlStatus
import io.github.colonelpanic8.freefall.control.ShizukuControlHost

internal enum class OnboardingStep(
    val number: Int,
) {
    SIGN_IN(1),
    PERMISSIONS(2),
    SCREEN_CONTROL(3),
    EXTRAS(4),
}

internal object OnboardingLogic {
    fun shouldShow(
        onboardingDone: Boolean,
        sessionActive: Boolean,
        alreadyReady: Boolean = false,
    ): Boolean = !onboardingDone && !sessionActive && !alreadyReady

    fun currentStep(
        signedIn: Boolean,
        microphoneGranted: Boolean,
        skippedMicrophone: Boolean,
        screenControlReady: Boolean,
        skippedScreenControl: Boolean = false,
    ): OnboardingStep =
        when {
            !signedIn -> OnboardingStep.SIGN_IN
            !microphoneGranted && !skippedMicrophone -> OnboardingStep.PERMISSIONS
            !screenControlReady && !skippedScreenControl -> OnboardingStep.SCREEN_CONTROL
            else -> OnboardingStep.EXTRAS
        }
}

@Composable
internal fun OnboardingScreen(
    account: ChatGptAccount?,
    signInState: SignInState,
    screenControl: ScreenControlStatus,
    microphoneGranted: Boolean,
    canDrawOverlay: Boolean,
    defaultAssistant: Boolean,
    contactsGranted: Boolean,
    callGranted: Boolean,
    ignoringBatteryOptimizations: Boolean,
    shizukuSupported: Boolean,
    onStartSignIn: () -> Unit,
    onCancelSignIn: () -> Unit,
    onRequestCorePermissions: () -> Unit,
    onSkipMicrophone: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onOpenAdvancedSettings: () -> Unit,
    onRequestShortcutPermissions: () -> Unit,
    onComplete: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val extra = LocalFreefallColors.current
    var skippedMic by rememberSaveable { mutableStateOf(false) }
    var skippedScreenControl by rememberSaveable { mutableStateOf(false) }
    var askedCorePermissions by rememberSaveable { mutableStateOf(false) }
    var showRestrictedGuide by rememberSaveable { mutableStateOf(false) }

    val step =
        OnboardingLogic.currentStep(
            signedIn = account != null,
            microphoneGranted = microphoneGranted,
            skippedMicrophone = skippedMic,
            screenControlReady = screenControl.ready,
            skippedScreenControl = skippedScreenControl,
        )

    Scaffold(
        containerColor = colors.background,
    ) { innerPadding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxSize()) {
                val stepScroll = key(step) { rememberScrollState() }
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(stepScroll)
                            .padding(horizontal = 20.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    // Step progress header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        FreefallWordmark()
                        Text(
                            text = "שלב ${step.number} מתוך ${OnboardingStep.entries.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }

                    // Segmented progress bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OnboardingStep.entries.forEach { item ->
                            val tint by animateColorAsState(
                                targetValue = if (item.number <= step.number) colors.primary else colors.outlineVariant,
                                animationSpec = tween(200),
                                label = "Step progress",
                            )
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(tint),
                            )
                        }
                    }

                    when (step) {
                        OnboardingStep.SIGN_IN -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "ברוכים הבאים לצנחן",
                                    style = MaterialTheme.typography.headlineMedium,
                                )
                                Text(
                                    text = "צנחן רואה את המסך ויכול לבצע פעולות בטלפון לפי בקשה בקול או בכתב.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            SignInCard(
                                signInState = signInState,
                                onStartSignIn = onStartSignIn,
                                onCancelSignIn = onCancelSignIn,
                                dockedAction = true,
                            )
                        }

                        OnboardingStep.PERMISSIONS -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "מיקרופון והתראות",
                                    style = MaterialTheme.typography.headlineMedium,
                                )
                                Text(
                                    text = "אפשר לדבר עם צנחן בזמן שיתוף מסך, או להמשיך בהקלדה בלבד.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            SurfaceGroup {
                                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    OnboardingBullet(
                                        title = "מיקרופון",
                                        subtitle = "לדיבור בעברית מעל כל אפליקציה ובנהיגה.",
                                    )
                                    Hairline()
                                    OnboardingBullet(
                                        title = "התראות סשן",
                                        subtitle = "לשמירה על חיבור יציב ברקע וכיבוי מהיר מווילון ההתראות.",
                                    )
                                    if (askedCorePermissions && !microphoneGranted) {
                                        TextButton(
                                            onClick = { context.openAppDetailsSettings() },
                                            modifier = Modifier.align(Alignment.CenterHorizontally),
                                        ) {
                                            Text("לא קפץ חלון אישור? פתח פרטי אפליקציה")
                                        }
                                    }
                                    TextButton(
                                        onClick = {
                                            skippedMic = true
                                            onSkipMicrophone()
                                        },
                                        modifier = Modifier.align(Alignment.CenterHorizontally),
                                    ) {
                                        Text("אמשיך בלי מיקרופון (הקלדה בלבד)")
                                    }
                                }
                            }
                        }

                        OnboardingStep.SCREEN_CONTROL -> {
                            val shizukuInstalled =
                                shizukuSupported &&
                                    screenControl.shizukuAccess != null &&
                                    screenControl.shizukuAccess != ShizukuControlHost.NOT_INSTALLED
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "שליטה במסך",
                                    style = MaterialTheme.typography.headlineMedium,
                                )
                                Text(
                                    text =
                                        if (Build.VERSION.SDK_INT >= 30) {
                                            "הפעל את שירות הנגישות המובנה כדי שצנחן יראה את המסך וילחץ/יקליד בשבילך, בלי אפליקציות חיצוניות."
                                        } else {
                                            "חבר שרת Portal מקומי כדי שצנחן יראה את המסך וילחץ/יקליד בשבילך."
                                        },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            SurfaceGroup {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (Build.VERSION.SDK_INT >= 30) {
                                        Text(
                                            text = "הפעל את ״שליטה מובנית במסך (צנחן)״. נחזור להקמה כשתשוב לאפליקציה.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                        )
                                    } else {
                                        Text(
                                            text = "באנדרואיד 10 ומטה שליטה במסך פועלת דרך שרת Portal מקומי בהגדרות.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.onSurfaceVariant,
                                        )
                                    }

                                    if (Build.VERSION.SDK_INT >= 33) {
                                        Hairline()
                                        Row(
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .clickable { showRestrictedGuide = !showRestrictedGuide }
                                                    .heightIn(min = 48.dp)
                                                    .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = "המתג חסום באפור ('הגדרה מוגבלת')?",
                                                modifier = Modifier.weight(1f),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = colors.primary,
                                            )
                                            Icon(
                                                if (showRestrictedGuide) KeyboardArrowUpIcon else KeyboardArrowDownIcon,
                                                contentDescription = null,
                                                tint = colors.primary,
                                            )
                                        }
                                        AnimatedVisibility(visible = showRestrictedGuide) {
                                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                Text(
                                                    text =
                                                        "באנדרואיד 13+ אפליקציות שהותקנו מ־APK נחסמות עד אישור חד־פעמי: " +
                                                            "אחרי שראית את הודעת החסימה בנגישות, לחץ כאן ← 3 נקודות (⋮) למעלה ← " +
                                                            "'אפשר הגדרות מוגבלות' ← חזור להפעיל נגישות.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = colors.onSurfaceVariant,
                                                )
                                                FilledTonalButton(
                                                    onClick = { context.openAppDetailsSettings() },
                                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                                    shape = MaterialTheme.shapes.small,
                                                ) {
                                                    Text("פתח פרטי אפליקציה", style = MaterialTheme.typography.labelLarge)
                                                }
                                            }
                                        }
                                    }

                                    if (shizukuInstalled) {
                                        Hairline()
                                        TextButton(
                                            onClick = {
                                                if (screenControl.shizukuAccess == ShizukuControlHost.SERVER_STOPPED) {
                                                    onOpenShizuku()
                                                } else {
                                                    onRequestShizuku()
                                                }
                                            },
                                            modifier = Modifier.align(Alignment.CenterHorizontally),
                                        ) {
                                            Text("או התחבר דרך Shizuku שכבר מותקן")
                                        }
                                    }
                                    Hairline()
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        if (Build.VERSION.SDK_INT >= 30) {
                                            TextButton(onClick = onOpenAdvancedSettings) {
                                                Text("הגדרות מתקדמות")
                                            }
                                        }
                                        TextButton(onClick = { skippedScreenControl = true }) {
                                            Text("אגדיר אחר כך")
                                        }
                                    }
                                }
                            }
                        }

                        OnboardingStep.EXTRAS -> {
                            val shortcutsReady = contactsGranted && callGranted
                            val shortcutsSubtitle =
                                when {
                                    shortcutsReady -> "אנשי קשר וחיוג ישיר מאושרים."
                                    contactsGranted -> "אנשי קשר מאושרים · חסר אישור לחיוג ישיר."
                                    callGranted -> "חיוג ישיר מאושר · חסר אישור לאנשי קשר."
                                    else -> "מאשר אנשי קשר וחיוג ישיר בלחיצה אחת."
                                }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "מוכן לדרך",
                                    style = MaterialTheme.typography.headlineMedium,
                                )
                                Text(
                                    text = "כל האפשרויות כאן לבחירתך. אפשר לשנות אותן גם בהגדרות.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            SurfaceGroup {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (Build.VERSION.SDK_INT >= 26) {
                                        OptionalSetupRow(
                                            title = "בועה צפה וציורים על המסך",
                                            subtitle = "שליטה והשתקה מהירה מעל כל אפליקציה.",
                                            done = canDrawOverlay,
                                            actionLabel = "הפעל",
                                            onAction = { context.openOverlayPermissionSettings() },
                                        )
                                        Hairline()
                                    }
                                    OptionalSetupRow(
                                        title = "הפעלה מכפתור הצד",
                                        subtitle = "הגדר את צנחן כעוזר ברירת המחדל שלך.",
                                        done = defaultAssistant,
                                        actionLabel = "בחר",
                                        onAction = { context.openAssistantSettings() },
                                    )
                                    Hairline()
                                    OptionalSetupRow(
                                        title = "קיצורי ווצאפ וחיוג לפי שם",
                                        subtitle = shortcutsSubtitle,
                                        done = shortcutsReady,
                                        actionLabel = "אשר",
                                        onAction = onRequestShortcutPermissions,
                                    )
                                    Hairline()
                                    OptionalSetupRow(
                                        title = "סוללה ללא הגבלה",
                                        subtitle = "חיבור מהיר יותר אחרי שהטלפון היה בכיס.",
                                        done = ignoringBatteryOptimizations,
                                        actionLabel = "אפשר",
                                        onAction = { context.openBatteryOptimizationSettings() },
                                    )
                                }
                            }

                            Text(
                                text = "תמיד אפשר לשנות הרשאות והגדרות דרך גלגל השיניים למעלה.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    // Helpful hint about active route when already connected in Extras
                    if (step == OnboardingStep.EXTRAS && screenControl.activeRoute != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier.size(8.dp).clip(CircleShape).background(extra.success),
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = "שליטה במסך פעילה: ${screenControl.activeRoute?.label}",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                CommandDock {
                    when (step) {
                        OnboardingStep.SIGN_IN -> {
                            SignInAction(signInState, onStartSignIn)
                        }

                        OnboardingStep.PERMISSIONS -> {
                            Button(
                                onClick = {
                                    askedCorePermissions = true
                                    onRequestCorePermissions()
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            ) { Text("אשר מיקרופון והתראות") }
                        }

                        OnboardingStep.SCREEN_CONTROL -> {
                            Button(
                                onClick = if (Build.VERSION.SDK_INT >= 30) onOpenAccessibilitySettings else onOpenAdvancedSettings,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            ) { Text(if (Build.VERSION.SDK_INT >= 30) "הפעל נגישות מובנית" else "הגדר Portal") }
                        }

                        OnboardingStep.EXTRAS -> {
                            Button(
                                onClick = onComplete,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            ) { Text("בוא נתחיל") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingBullet(
    title: String,
    subtitle: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun OptionalSetupRow(
    title: String,
    subtitle: String,
    done: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    val extra = LocalFreefallColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (done) {
            Surface(
                shape = CircleShape,
                color = extra.success.copy(alpha = 0.10f),
            ) {
                Text(
                    text = "פעיל",
                    style = MaterialTheme.typography.labelMedium,
                    color = extra.success,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        } else {
            FilledTonalButton(
                onClick = onAction,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
