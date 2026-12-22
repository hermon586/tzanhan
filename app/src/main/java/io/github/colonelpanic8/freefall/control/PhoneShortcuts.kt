package io.github.colonelpanic8.freefall.control

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.view.Display
import androidx.core.net.toUri
import io.github.colonelpanic8.freefall.skydive.SkydiveRejected
import kotlin.math.roundToInt

internal object PhoneShortcuts {
    @Volatile
    private var cachedTorchCameraId: String? = null

    fun navigate(
        context: Context,
        destination: String,
        displayId: Int = Display.DEFAULT_DISPLAY,
        current: () -> Boolean = { true },
    ): String {
        val clean = destination.trim()
        if (clean.isEmpty()) throw SkydiveRejected("missing destination for @ff navigate")
        val encoded = Uri.encode(clean)
        val candidates =
            listOf(
                Intent(Intent.ACTION_VIEW, "https://waze.com/ul?q=$encoded&navigate=yes".toUri()).setPackage("com.waze"),
                Intent(Intent.ACTION_VIEW, "google.navigation:q=$encoded".toUri()).setPackage("com.google.android.apps.maps"),
                Intent(Intent.ACTION_VIEW, "geo:0,0?q=$encoded".toUri()),
            )
        if (!current()) throw SkydiveRejected("cancelled")
        for (intent in candidates) {
            if (launchIntent(context, intent, displayId)) {
                return "Navigating to $clean"
            }
        }
        throw SkydiveRejected("no navigation app available")
    }

    fun openWhatsApp(
        context: Context,
        recipient: String,
        message: String,
        displayId: Int = Display.DEFAULT_DISPLAY,
        memoryLookup: (String) -> Pair<String, String>? = { null },
        current: () -> Boolean = { true },
    ): String {
        val match = resolveUniqueContact(context, recipient, memoryLookup, fallbackHint = "search in WhatsApp")
        val waPhone = ContactLookup.normalizePhoneForWhatsApp(match.phone)
        if (waPhone.length < 7) throw SkydiveRejected("invalid phone number for ${match.name}")
        val encodedText = if (message.isNotBlank()) "&text=${Uri.encode(message.trim())}" else ""
        val uri = "https://api.whatsapp.com/send?phone=$waPhone$encodedText".toUri()
        if (!current()) throw SkydiveRejected("cancelled")
        // Never fall back to a web browser (would expose phone + draft message in browser URL/history).
        val packages = listOf("com.whatsapp", "com.whatsapp.w4b")
        for (pkg in packages) {
            val intent = Intent(Intent.ACTION_VIEW, uri).setPackage(pkg)
            if (launchIntent(context, intent, displayId)) {
                return "Opened WhatsApp chat with ${match.name}"
            }
        }
        throw SkydiveRejected("WhatsApp is not installed")
    }

    fun callContact(
        context: Context,
        recipient: String,
        memoryLookup: (String) -> Pair<String, String>? = { null },
        current: () -> Boolean = { true },
    ): String {
        val match = resolveUniqueContact(context, recipient, memoryLookup, fallbackHint = "open the Phone app")
        val dialNumber = ContactLookup.normalizePhoneForDial(match.phone)
        if (dialNumber.length < 3) throw SkydiveRejected("invalid phone number for ${match.name}")
        val uri = "tel:${Uri.encode(dialNumber)}".toUri()
        if (!current()) throw SkydiveRejected("cancelled")
        if (ContactLookup.hasCallPermission(context)) {
            if (launchIntent(context, Intent(Intent.ACTION_CALL, uri), Display.DEFAULT_DISPLAY)) {
                return "Calling ${match.name}"
            }
        }
        if (launchIntent(context, Intent(Intent.ACTION_DIAL, uri), Display.DEFAULT_DISPLAY)) {
            return "Opened dialer for ${match.name}"
        }
        throw SkydiveRejected("phone dialer unavailable")
    }

    private fun resolveUniqueContact(
        context: Context,
        recipient: String,
        memoryLookup: (String) -> Pair<String, String>?,
        fallbackHint: String,
    ): ContactMatch =
        when (val resolution = ContactLookup.resolve(context, recipient, memoryLookup, fresh = true)) {
            is ContactResolution.Unique -> {
                resolution.match
            }

            is ContactResolution.Ambiguous -> {
                throw SkydiveRejected(
                    "multiple contacts match '$recipient': ${resolution.names.joinToString(", ")} — ask the user which one",
                )
            }

            ContactResolution.NotFound -> {
                if (!ContactLookup.looksLikePhoneNumber(recipient) && !ContactLookup.hasContactsPermission(context)) {
                    throw SkydiveRejected(
                        "contacts permission is not granted; ask the user to allow Contacts in Freefall settings or $fallbackHint",
                    )
                } else {
                    throw SkydiveRejected("contact not found: $recipient")
                }
            }
        }

    fun setTimer(
        context: Context,
        seconds: Int,
        label: String,
        current: () -> Boolean = { true },
    ): String {
        if (seconds <= 0) throw SkydiveRejected("timer duration must be positive")
        if (!current()) throw SkydiveRejected("cancelled")
        val intent =
            Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label.trim())
            }
        if (!launchIntent(context, intent, Display.DEFAULT_DISPLAY)) {
            throw SkydiveRejected("clock app unavailable for timer")
        }
        return "Timer set for ${seconds}s"
    }

    fun setAlarm(
        context: Context,
        hour: Int,
        minute: Int,
        label: String,
        current: () -> Boolean = { true },
    ): String {
        if (hour !in 0..23 || minute !in 0..59) throw SkydiveRejected("invalid alarm time")
        if (!current()) throw SkydiveRejected("cancelled")
        val intent =
            Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label.trim())
            }
        if (!launchIntent(context, intent, Display.DEFAULT_DISPLAY)) {
            throw SkydiveRejected("clock app unavailable for alarm")
        }
        return "Alarm set for %02d:%02d".format(hour, minute)
    }

    fun setTorch(
        context: Context,
        enabled: Boolean,
        current: () -> Boolean = { true },
    ): String {
        val manager = context.getSystemService(CameraManager::class.java) ?: throw SkydiveRejected("flashlight unavailable")
        val cameraId =
            cachedTorchCameraId ?: findTorchCameraId(manager)?.also { cachedTorchCameraId = it }
                ?: throw SkydiveRejected("no flashlight found")
        if (!current()) throw SkydiveRejected("cancelled")
        val ok =
            runCatching { manager.setTorchMode(cameraId, enabled) }.isSuccess ||
                run {
                    cachedTorchCameraId = null
                    val freshId = findTorchCameraId(manager)?.also { cachedTorchCameraId = it } ?: return@run false
                    freshId != cameraId && runCatching { manager.setTorchMode(freshId, enabled) }.isSuccess
                }
        if (!ok) throw SkydiveRejected("could not change flashlight state")
        return if (enabled) "Flashlight turned on" else "Flashlight turned off"
    }

    private fun findTorchCameraId(manager: CameraManager): String? =
        runCatching {
            var fallback: String? = null
            for (id in manager.cameraIdList) {
                val chars = manager.getCameraCharacteristics(id)
                if (chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) != true) continue
                if (chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) {
                    return@runCatching id
                }
                if (fallback == null) fallback = id
            }
            fallback
        }.getOrNull()

    fun adjustVolume(
        context: Context,
        action: String,
        current: () -> Boolean = { true },
    ): String {
        val audio = context.getSystemService(AudioManager::class.java) ?: throw SkydiveRejected("audio manager unavailable")
        val stream = AudioManager.STREAM_MUSIC
        val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
        val currentVol = audio.getStreamVolume(stream)
        val target =
            when (val clean = action.trim().lowercase().removeSuffix("%")) {
                "up" -> {
                    (currentVol + maxOf(1, max / 5)).coerceAtMost(max)
                }

                "down" -> {
                    (currentVol - maxOf(1, max / 5)).coerceAtLeast(0)
                }

                "mute", "off", "0" -> {
                    0
                }

                "max", "full", "100" -> {
                    max
                }

                else -> {
                    val pct = clean.toIntOrNull()?.takeIf { it in 0..100 } ?: throw SkydiveRejected("invalid @ff volume value")
                    (max * pct / 100.0).roundToInt().coerceIn(0, max)
                }
            }
        if (!current()) throw SkydiveRejected("cancelled")
        audio.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
        val pct = (target * 100.0 / max).roundToInt()
        return "Media volume set to $pct%"
    }

    private fun launchIntent(
        context: Context,
        intent: Intent,
        displayId: Int,
    ): Boolean {
        val prepared = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            if (Build.VERSION.SDK_INT >= 26 && displayId != Display.DEFAULT_DISPLAY) {
                val options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle()
                context.startActivity(prepared, options)
            } else {
                context.startActivity(prepared)
            }
            true
        }.getOrDefault(false)
    }
}
