package io.github.colonelpanic8.freefall.skydive

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

internal val HEBREW_SPEECH_LOCALE: Locale = Locale.forLanguageTag("he-IL")

internal fun isCarModeActive(context: Context): Boolean {
    val uiMode = context.getSystemService(UiModeManager::class.java) ?: return false
    return uiMode.currentModeType == Configuration.UI_MODE_TYPE_CAR
}

@RequiresApi(26)
private object TtsAudioAttributesApi26 {
    val assistantSpeech: AudioAttributes =
        AudioAttributes
            .Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
}

internal fun isBluetoothOrCarAudioActive(context: Context): Boolean {
    if (isCarModeActive(context)) return true
    val manager = context.getSystemService(AudioManager::class.java) ?: return false
    val outputs =
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { manager.getAudioDevicesForAttributes(TtsAudioAttributesApi26.assistantSpeech) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.toTypedArray()
                ?: manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        } else {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        }
    return outputs.any { device ->
        when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            -> {
                true
            }

            else -> {
                Build.VERSION.SDK_INT >= 31 &&
                    (
                        device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                            device.type == AudioDeviceInfo.TYPE_HEARING_AID
                    )
            }
        }
    }
}

/** Selects Hebrew TTS whenever the reply contains Hebrew letters, otherwise restores the default (or English for Latin text). */
internal fun selectSpeechLocale(
    text: String,
    defaultLocale: Locale,
): Locale {
    var hasHebrew = false
    var hasLatin = false
    for (ch in text) {
        if (ch in '\u0590'..'\u05FF') {
            hasHebrew = true
            break
        }
        if (ch in 'A'..'Z' || ch in 'a'..'z') hasLatin = true
    }
    return when {
        hasHebrew -> HEBREW_SPEECH_LOCALE
        hasLatin && (defaultLocale.language == "he" || defaultLocale.language == "iw") -> Locale.US
        else -> defaultLocale
    }
}

/** Holds at most one active audio-focus grant and releases it cleanly when speech ends. */
internal class AudioFocusLease(
    private val acquireFocus: () -> (() -> Unit)?,
) {
    private var releaseFocus: (() -> Unit)? = null
    val held get() = releaseFocus != null

    fun acquire() {
        if (releaseFocus != null) return
        releaseFocus = acquireFocus()
    }

    fun release() {
        val action = releaseFocus ?: return
        releaseFocus = null
        action()
    }
}

internal class FreefallTts(
    context: Context,
    onSpeakingChanged: (Boolean) -> Unit = {},
) {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var engine: TextToSpeech? = null
    private var ready = false
    private var closed = false
    private var latest: String? = null
    private var defaultLocale: Locale = Locale.getDefault()
    private var activeLocale: Locale? = null
    private var activeAttributes: AudioAttributes? = null
    private val focus = AudioFocusLease(::requestAudioFocus)
    private val playback =
        SpeechPlayback(scope, { withEngine { stop() } }) { speaking ->
            if (speaking) focus.acquire() else focus.release()
            onSpeakingChanged(speaking)
        }
    private val activeId get() = playback.activeId
    private val attributes: AudioAttributes
        get() {
            val usage =
                when {
                    isCarModeActive(app) -> AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
                    Build.VERSION.SDK_INT >= 26 -> AudioAttributes.USAGE_ASSISTANT
                    else -> AudioAttributes.USAGE_MEDIA
                }
            return AudioAttributes
                .Builder()
                .setUsage(usage)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        }

    @MainThread
    fun warmUp() {
        if (closed || ready || engine != null) return
        engine =
            runCatching {
                TextToSpeech(app) { status -> scope.launch { initialize(status) } }
            }.onFailure { Log.w(TAG, "TTS initialization failed", it) }.getOrNull()
    }

    @MainThread
    fun speak(rawText: String) {
        val text = rawText.replace(WHITESPACE_REGEX, " ").trim()
        if (closed || text.isEmpty() || (latest == text && activeId != null)) return
        latest = text
        if (ready) {
            play(text)
        } else {
            warmUp()
        }
    }

    @MainThread
    fun stop() {
        latest = null
        playback.stop()
    }

    @MainThread
    fun close() {
        if (closed) return
        closed = true
        stop()
        focus.release()
        scope.cancel()
        withEngine { shutdown() }
        engine = null
    }

    private fun requestAudioFocus(): (() -> Unit)? {
        val manager = audio ?: return null
        return runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                requestAudioFocusO(manager)
            } else {
                @Suppress("DEPRECATION")
                val granted =
                    manager.requestAudioFocus(
                        null,
                        AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
                    ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                if (granted) {
                    {
                        @Suppress("DEPRECATION")
                        try {
                            manager.abandonAudioFocus(null)
                        } catch (error: RuntimeException) {
                            Log.w(TAG, "Could not release audio focus", error)
                        }
                        Unit
                    }
                } else {
                    null
                }
            }
        }.onFailure { Log.w(TAG, "Audio focus request failed", it) }.getOrNull()
    }

    @RequiresApi(26)
    private fun requestAudioFocusO(manager: AudioManager): (() -> Unit)? {
        val request =
            AudioFocusRequest
                .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener {}
                .build()
        if (manager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return null
        return {
            try {
                manager.abandonAudioFocusRequest(request)
            } catch (error: RuntimeException) {
                Log.w(TAG, "Could not release audio focus", error)
            }
        }
    }

    private fun withEngine(action: TextToSpeech.() -> Unit) {
        try {
            engine?.action()
        } catch (error: RuntimeException) {
            Log.w(TAG, "TTS engine unavailable", error)
        }
    }

    private fun initialize(status: Int) {
        val current = engine ?: return
        val initialAttributes = attributes
        if (status != TextToSpeech.SUCCESS || current.setAudioAttributes(initialAttributes) != TextToSpeech.SUCCESS) {
            Log.w(TAG, "TTS unavailable")
            withEngine { shutdown() }
            engine = null
            latest = null
            return
        }
        activeAttributes = initialAttributes
        current.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    scope.launch { playback.finished(utteranceId) }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = onDone(utteranceId)

                override fun onError(
                    utteranceId: String?,
                    errorCode: Int,
                ) = onDone(utteranceId)

                override fun onStop(
                    utteranceId: String?,
                    interrupted: Boolean,
                ) = onDone(utteranceId)
            },
        )
        defaultLocale = runCatching { current.voice?.locale }.getOrNull() ?: Locale.getDefault()
        activeLocale = defaultLocale
        ready = true
        latest?.let(::play)
    }

    private fun applyLocale(
        current: TextToSpeech,
        text: String,
    ) {
        val target = selectSpeechLocale(text, defaultLocale)
        if (target == activeLocale) return
        val status = runCatching { current.setLanguage(target) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (status >= TextToSpeech.LANG_AVAILABLE) {
            activeLocale = target
        } else if (target == HEBREW_SPEECH_LOCALE) {
            val fallback = Locale.forLanguageTag("he")
            val fallbackStatus = runCatching { current.setLanguage(fallback) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (fallbackStatus >= TextToSpeech.LANG_AVAILABLE) {
                activeLocale = fallback
            } else {
                Log.w(TAG, "Hebrew TTS voice data is unavailable on this device (status=$status)")
                withEngine { setLanguage(defaultLocale) }
                activeLocale = defaultLocale
            }
        }
    }

    private fun play(text: String) {
        playback.start(text.length) { id ->
            val current = engine ?: return@start false
            val nextAttributes = attributes
            if (nextAttributes != activeAttributes) {
                withEngine { setAudioAttributes(nextAttributes) }
                activeAttributes = nextAttributes
            }
            applyLocale(current, text)
            runCatching { current.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS }
                .getOrDefault(false)
        }
    }

    private companion object {
        const val TAG = "FreefallTts"
        val WHITESPACE_REGEX = Regex("\\s+")
    }
}
