package io.github.colonelpanic8.freefall.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLauncherTest {
    private val apps =
        listOf(
            LaunchableApp("com.whatsapp", "com.whatsapp.Main", "WhatsApp"),
            LaunchableApp("com.waze", "com.waze.FreeMapAppActivity", "Waze"),
            LaunchableApp("com.google.android.gm", "com.google.android.gm.ConversationListActivityGmail", "Gmail"),
            LaunchableApp("com.android.settings", "com.android.settings.Settings", "הגדרות"),
        )

    @Test
    fun `matches Hebrew aliases and prefixes to installed English apps`() {
        assertEquals("WhatsApp", AppLauncher.findBestMatch("ווצאפ", apps)?.label)
        assertEquals("WhatsApp", AppLauncher.findBestMatch("את וואטסאפ", apps)?.label)
        assertEquals("Waze", AppLauncher.findBestMatch("וויז", apps)?.label)
        assertEquals("Gmail", AppLauncher.findBestMatch("ג'ימייל", apps)?.label)
        assertEquals("הגדרות", AppLauncher.findBestMatch("הגדרות", apps)?.label)
    }

    @Test
    fun `matches English names case-insensitively and returns null for missing apps`() {
        assertEquals("WhatsApp", AppLauncher.findBestMatch("whatsapp", apps)?.label)
        assertEquals("Waze", AppLauncher.findBestMatch("WAZ", apps)?.label)
        assertNull(AppLauncher.findBestMatch("NonExistentApp", apps))
        assertNull(AppLauncher.findBestMatch("   ", apps))
    }
}
