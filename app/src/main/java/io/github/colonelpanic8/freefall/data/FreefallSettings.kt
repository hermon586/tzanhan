package io.github.colonelpanic8.freefall.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.colonelpanic8.freefall.auth.SecretStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class OverlayRestMode {
    BEAD,
    PILL,
}

enum class TtsMode {
    OFF,
    LOCKED,
    BLUETOOTH,
    ALWAYS,
}

data class SettingsSnapshot(
    val liveMic: Boolean = true,
    val effort: String = "low",
    val backends: List<String> = FreefallSettings.DEFAULT_BACKENDS,
    val virtualDisplay: Boolean = false,
    val assistantHandsFree: Boolean = false,
    val allowLockedAssistant: Boolean = false,
    val shareNotificationSummary: Boolean = false,
    val ttsMode: TtsMode = TtsMode.LOCKED,
    val assistantRetriggerInterrupt: Boolean = true,
    val volumeInterrupt: Boolean = false,
    val customInstructions: String = "",
    val portalPort: Int = 8080,
    val hasPortalToken: Boolean = false,
    val floatingPill: Boolean = true,
    val restMode: OverlayRestMode = OverlayRestMode.BEAD,
    val tapFeedback: Boolean = true,
    val showInk: Boolean = true,
    val clearOnStop: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val onboardingDone: Boolean = false,
)

class FreefallSettings(
    context: Context,
    private val secrets: SecretStore = SecretStore(context),
) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val access = context.applicationContext.getSharedPreferences("freefall.access", Context.MODE_PRIVATE)
    private val portalTokenLock = Any()

    @Volatile private var portalTokenLoaded = false

    @Volatile private var cachedPortalToken: String? = null
    private val mutable = MutableStateFlow(load(prefs, access, hasPortalToken = !portalToken().isNullOrBlank()))
    val state: StateFlow<SettingsSnapshot> = mutable.asStateFlow()

    val current: SettingsSnapshot get() = mutable.value

    fun setLiveMic(enabled: Boolean) {
        if (mutable.value.liveMic == enabled) return
        prefs.edit { putBoolean(KEY_LIVE_MIC, enabled) }
        mutable.value = mutable.value.copy(liveMic = enabled)
    }

    fun setEffort(effort: String) {
        if (effort !in EFFORTS || mutable.value.effort == effort) return
        prefs.edit { putString(KEY_EFFORT, effort) }
        mutable.value = mutable.value.copy(effort = effort)
    }

    fun setBackends(backends: List<String>) {
        val clean = normalizeBackends(backends)
        if (mutable.value.backends == clean) return
        prefs.edit { putString(KEY_BACKENDS, clean.joinToString(",")) }
        mutable.value = mutable.value.copy(backends = clean)
    }

    fun setVirtualDisplay(enabled: Boolean) {
        if (mutable.value.virtualDisplay == enabled) return
        prefs.edit { putBoolean(KEY_VIRTUAL_DISPLAY, enabled) }
        mutable.value = mutable.value.copy(virtualDisplay = enabled)
    }

    fun setAssistantHandsFree(enabled: Boolean) {
        if (mutable.value.assistantHandsFree == enabled) return
        prefs.edit { putBoolean(KEY_ASSISTANT_HANDS_FREE, enabled) }
        mutable.value = mutable.value.copy(assistantHandsFree = enabled)
    }

    fun setAllowLockedAssistant(enabled: Boolean) {
        if (mutable.value.allowLockedAssistant == enabled) return
        access.edit { putBoolean(KEY_LOCKED_ASSISTANT, enabled) }
        mutable.value = mutable.value.copy(allowLockedAssistant = enabled)
    }

    fun setShareNotificationSummary(enabled: Boolean) {
        if (mutable.value.shareNotificationSummary == enabled) return
        access.edit { putBoolean(KEY_NOTIFICATION_SUMMARY, enabled) }
        mutable.value = mutable.value.copy(shareNotificationSummary = enabled)
    }

    fun setTtsMode(mode: TtsMode) {
        if (mutable.value.ttsMode == mode) return
        prefs.edit { putString(KEY_TTS_MODE, mode.name) }
        mutable.value = mutable.value.copy(ttsMode = mode)
    }

    fun setVolumeInterrupt(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_VOLUME_INTERRUPT, enabled) }
        mutable.value = mutable.value.copy(volumeInterrupt = enabled)
    }

    fun setAssistantRetriggerInterrupt(enabled: Boolean) {
        if (mutable.value.assistantRetriggerInterrupt == enabled) return
        prefs.edit { putBoolean(KEY_ASSISTANT_RETRIGGER_INTERRUPT, enabled) }
        mutable.value = mutable.value.copy(assistantRetriggerInterrupt = enabled)
    }

    fun setCustomInstructions(text: String) {
        val clean = text.trim().take(MAX_CUSTOM_INSTRUCTIONS)
        if (mutable.value.customInstructions == clean) return
        access.edit { putString(KEY_CUSTOM_INSTRUCTIONS, clean) }
        if (prefs.contains(KEY_CUSTOM_INSTRUCTIONS)) {
            prefs.edit { remove(KEY_CUSTOM_INSTRUCTIONS) }
        }
        mutable.value = mutable.value.copy(customInstructions = clean)
    }

    fun setPortalPort(port: Int) {
        if (port !in 1..65535 || mutable.value.portalPort == port) return
        prefs.edit { putInt(KEY_PORTAL_PORT, port) }
        mutable.value = mutable.value.copy(portalPort = port)
    }

    fun portalToken(): String? {
        if (portalTokenLoaded) return cachedPortalToken
        synchronized(portalTokenLock) {
            if (!portalTokenLoaded) {
                cachedPortalToken = secrets.read(SECRET_PORTAL_TOKEN)?.takeIf { it.isNotBlank() }
                portalTokenLoaded = true
            }
            return cachedPortalToken
        }
    }

    fun setPortalToken(token: String) {
        val trimmed = token.trim().takeIf { it.isNotEmpty() }
        synchronized(portalTokenLock) {
            if (trimmed == null) {
                secrets.clear(SECRET_PORTAL_TOKEN)
            } else {
                secrets.write(SECRET_PORTAL_TOKEN, trimmed)
            }
            cachedPortalToken = trimmed
            portalTokenLoaded = true
        }
        val hasToken = trimmed != null
        if (mutable.value.hasPortalToken != hasToken) {
            mutable.value = mutable.value.copy(hasPortalToken = hasToken)
        }
    }

    fun setFloatingPill(enabled: Boolean) {
        if (mutable.value.floatingPill == enabled) return
        prefs.edit { putBoolean(KEY_FLOATING_PILL, enabled) }
        mutable.value = mutable.value.copy(floatingPill = enabled)
    }

    fun setRestMode(mode: OverlayRestMode) {
        if (mutable.value.restMode == mode) return
        prefs.edit { putString(KEY_REST_MODE, mode.name) }
        mutable.value = mutable.value.copy(restMode = mode)
    }

    fun setTapFeedback(enabled: Boolean) {
        if (mutable.value.tapFeedback == enabled) return
        prefs.edit { putBoolean(KEY_TAP_FEEDBACK, enabled) }
        mutable.value = mutable.value.copy(tapFeedback = enabled)
    }

    fun setShowInk(enabled: Boolean) {
        if (mutable.value.showInk == enabled) return
        prefs.edit { putBoolean(KEY_SHOW_INK, enabled) }
        mutable.value = mutable.value.copy(showInk = enabled)
    }

    fun setClearOnStop(enabled: Boolean) {
        if (mutable.value.clearOnStop == enabled) return
        prefs.edit { putBoolean(KEY_CLEAR_ON_STOP, enabled) }
        mutable.value = mutable.value.copy(clearOnStop = enabled)
    }

    fun setThemeMode(mode: ThemeMode) {
        if (mutable.value.themeMode == mode) return
        prefs.edit { putString(KEY_THEME, mode.name) }
        mutable.value = mutable.value.copy(themeMode = mode)
    }

    fun setOnboardingDone(done: Boolean) {
        if (mutable.value.onboardingDone == done) return
        prefs.edit { putBoolean(KEY_ONBOARDING_DONE, done) }
        mutable.value = mutable.value.copy(onboardingDone = done)
    }

    /** Per-orientation HUD pill anchor stored as UI state, not portable config. */
    fun loadHudPosition(landscape: Boolean): Pair<Boolean, Float>? {
        val prefix = if (landscape) "hud_land_" else "hud_port_"
        if (!prefs.contains("${prefix}y")) return null
        return prefs.getBoolean("${prefix}right", true) to prefs.getFloat("${prefix}y", 0.16f).coerceIn(0f, 1f)
    }

    fun saveHudPosition(
        landscape: Boolean,
        dockRight: Boolean,
        yFraction: Float,
    ) {
        val prefix = if (landscape) "hud_land_" else "hud_port_"
        prefs.edit {
            putBoolean("${prefix}right", dockRight)
            putFloat("${prefix}y", yFraction.coerceIn(0f, 1f))
        }
    }

    companion object {
        internal fun load(
            prefs: SharedPreferences,
            access: SharedPreferences,
            hasPortalToken: Boolean,
        ): SettingsSnapshot {
            val backends =
                normalizeBackends(
                    prefs
                        .getString(KEY_BACKENDS, DEFAULT_BACKENDS.joinToString(","))
                        .orEmpty()
                        .split(',')
                        .map(String::trim),
                )
            val effort = prefs.getString(KEY_EFFORT, "low").orEmpty().takeIf { it in EFFORTS } ?: "low"
            val rest =
                runCatching { OverlayRestMode.valueOf(prefs.getString(KEY_REST_MODE, OverlayRestMode.BEAD.name).orEmpty()) }
                    .getOrDefault(OverlayRestMode.BEAD)
            val theme =
                runCatching { ThemeMode.valueOf(prefs.getString(KEY_THEME, ThemeMode.SYSTEM.name).orEmpty()) }
                    .getOrDefault(ThemeMode.SYSTEM)
            val tts =
                runCatching { TtsMode.valueOf(prefs.getString(KEY_TTS_MODE, TtsMode.LOCKED.name).orEmpty()) }
                    .getOrDefault(TtsMode.LOCKED)
            // Persist initial defaults on first load so fresh installs never look like upgrades on subsequent launches.
            val missingOnboarding = !prefs.contains(KEY_ONBOARDING_DONE)
            val missingHandsFree = !prefs.contains(KEY_ASSISTANT_HANDS_FREE)
            val (migratedHandsFree, migratedOnboardingDone) =
                resolveInitialDefaults(
                    existingKeys = prefs.all.keys,
                    missingHandsFree = missingHandsFree,
                    missingOnboarding = missingOnboarding,
                )
            if (migratedHandsFree != null || migratedOnboardingDone != null) {
                prefs.edit {
                    migratedHandsFree?.let { putBoolean(KEY_ASSISTANT_HANDS_FREE, it) }
                    migratedOnboardingDone?.let { putBoolean(KEY_ONBOARDING_DONE, it) }
                }
            }
            return SettingsSnapshot(
                liveMic = prefs.getBoolean(KEY_LIVE_MIC, true),
                effort = effort,
                backends = backends,
                virtualDisplay = prefs.getBoolean(KEY_VIRTUAL_DISPLAY, false),
                assistantHandsFree = prefs.getBoolean(KEY_ASSISTANT_HANDS_FREE, migratedHandsFree ?: false),
                allowLockedAssistant = access.getBoolean(KEY_LOCKED_ASSISTANT, false),
                shareNotificationSummary = access.getBoolean(KEY_NOTIFICATION_SUMMARY, false),
                ttsMode = tts,
                volumeInterrupt = prefs.getBoolean(KEY_VOLUME_INTERRUPT, false),
                assistantRetriggerInterrupt = prefs.getBoolean(KEY_ASSISTANT_RETRIGGER_INTERRUPT, true),
                customInstructions =
                    access.getString(KEY_CUSTOM_INSTRUCTIONS, null)
                        ?: prefs.getString(KEY_CUSTOM_INSTRUCTIONS, "").orEmpty().also { legacy ->
                            if (legacy.isNotEmpty()) {
                                access.edit { putString(KEY_CUSTOM_INSTRUCTIONS, legacy) }
                                prefs.edit { remove(KEY_CUSTOM_INSTRUCTIONS) }
                            }
                        },
                portalPort = prefs.getInt(KEY_PORTAL_PORT, 8080).coerceIn(1, 65535),
                hasPortalToken = hasPortalToken,
                floatingPill = prefs.getBoolean(KEY_FLOATING_PILL, true),
                restMode = rest,
                tapFeedback = prefs.getBoolean(KEY_TAP_FEEDBACK, true),
                showInk = prefs.getBoolean(KEY_SHOW_INK, true),
                clearOnStop = prefs.getBoolean(KEY_CLEAR_ON_STOP, true),
                themeMode = theme,
                onboardingDone = prefs.getBoolean(KEY_ONBOARDING_DONE, migratedOnboardingDone ?: false),
            )
        }

        val EFFORTS = listOf("none", "xlow", "low", "medium", "high")
        val DEFAULT_BACKENDS = listOf("shizuku", "accessibility", "portal")
        private val ALLOWED_BACKENDS = DEFAULT_BACKENDS.toSet()

        fun preferredBackendOrder(primary: String): List<String> =
            when (primary) {
                "accessibility" -> listOf("accessibility", "shizuku", "portal")
                "portal" -> listOf("portal", "accessibility", "shizuku")
                else -> DEFAULT_BACKENDS
            }

        internal fun resolveInitialDefaults(
            existingKeys: Set<String>,
            missingHandsFree: Boolean,
            missingOnboarding: Boolean,
        ): Pair<Boolean?, Boolean?> {
            if (!missingHandsFree && !missingOnboarding) return null to null
            val isLegacyUpgrade = existingKeys.isNotEmpty() && missingOnboarding
            val handsFreeDefault = if (missingHandsFree) isLegacyUpgrade else null
            val onboardingDefault = if (missingOnboarding) isLegacyUpgrade else null
            return handsFreeDefault to onboardingDefault
        }

        internal fun normalizeBackends(raw: List<String>): List<String> {
            val filtered = raw.filter { it in ALLOWED_BACKENDS }.distinct()
            if (filtered.isEmpty()) return DEFAULT_BACKENDS
            return (filtered + DEFAULT_BACKENDS).distinct()
        }

        private const val FILE = "freefall.settings"
        private const val KEY_LIVE_MIC = "live_mic"
        private const val KEY_EFFORT = "effort"
        private const val KEY_BACKENDS = "backends"
        private const val KEY_VIRTUAL_DISPLAY = "virtual_display"
        private const val KEY_ASSISTANT_HANDS_FREE = "assistant_hands_free"
        private const val KEY_LOCKED_ASSISTANT = "allow_locked_assistant"
        private const val KEY_NOTIFICATION_SUMMARY = "share_notification_summary"
        private const val KEY_TTS_MODE = "tts_mode"
        private const val KEY_VOLUME_INTERRUPT = "volume_interrupt"
        private const val KEY_ASSISTANT_RETRIGGER_INTERRUPT = "assistant_retrigger_interrupt"
        private const val KEY_CUSTOM_INSTRUCTIONS = "custom_instructions"
        private const val MAX_CUSTOM_INSTRUCTIONS = 1000
        private const val KEY_PORTAL_PORT = "portal_port"
        private const val KEY_FLOATING_PILL = "floating_pill"
        private const val KEY_REST_MODE = "rest_mode"
        private const val KEY_TAP_FEEDBACK = "tap_feedback"
        private const val KEY_SHOW_INK = "show_ink"
        private const val KEY_CLEAR_ON_STOP = "clear_on_stop"
        private const val KEY_THEME = "theme"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val SECRET_PORTAL_TOKEN = "portal.token"
    }
}
