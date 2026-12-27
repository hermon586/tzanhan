package io.github.colonelpanic8.freefall.data

import io.github.colonelpanic8.freefall.DisplayDecision
import io.github.colonelpanic8.freefall.DisplaySelectionLogic
import io.github.colonelpanic8.freefall.ShizukuPresence
import io.github.colonelpanic8.freefall.control.AccessibilityTextLogic
import io.github.colonelpanic8.freefall.control.ScreenPoint
import io.github.colonelpanic8.freefall.skydive.CapturedScreen
import io.github.colonelpanic8.freefall.skydive.FrameDiff
import io.github.colonelpanic8.freefall.skydive.ScreenRegion
import io.github.colonelpanic8.freefall.skydive.SkydiveDisplay
import io.github.colonelpanic8.freefall.ui.OnboardingLogic
import io.github.colonelpanic8.freefall.ui.OnboardingStep
import io.github.colonelpanic8.freefall.ui.canUseLockedAssistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.webrtc.JavaI420Buffer
import java.nio.ByteBuffer

class TzanhanRegressionTest {
    @Test
    fun frameDiffDetectsSmallPixelChangesAtAnyColumnIncludingWidth560() {
        val width = 560
        val height = 20
        val byteCount = width * height * 4
        val a = ByteBuffer.allocateDirect(byteCount)
        val b = ByteBuffer.allocateDirect(byteCount)
        assertTrue(FrameDiff.sameRgba(a, b, byteCount))

        // Change 80 pixels on columns that a 28-byte (7-pixel) stride skips on width=560 (divisible by 16 and 7).
        for (row in 0 until height) {
            for (col in listOf(2, 3, 4, 5)) {
                val offset = (row * width + col) * 4
                b.putInt(offset, 0xFF112233.toInt())
            }
        }
        assertFalse(FrameDiff.sameRgba(a, b, byteCount))

        // Also test single trailing byte difference.
        val c = ByteBuffer.allocateDirect(11)
        val d = ByteBuffer.allocateDirect(11)
        assertTrue(FrameDiff.sameRgba(c, d, 11))
        d.put(10, 1)
        assertFalse(FrameDiff.sameRgba(c, d, 11))
    }

    @Test
    fun frameDiffDetectsSolidBlackCaptureWithoutFlaggingDarkModeUi() {
        val display = SkydiveDisplay(width = 100, height = 200, screenWidth = 200, screenHeight = 400)
        val width = display.width
        val height = display.height
        val rgba = ByteBuffer.allocateDirect(width * height * 4)
        // Opaque pure black (R=0, G=0, B=0, A=255)
        for (i in 0 until width * height) {
            rgba.put(i * 4 + 3, 0xFF.toByte())
        }
        assertTrue(FrameDiff.isMostlyBlack(rgba, display))

        // White pixels in top status bar (y=4), inside captured HUD, and at the drawn cursor must still count as black.
        for (x in 0 until width) {
            val offset = (4 * width + x) * 4
            rgba.put(offset, 0xFF.toByte())
            rgba.put(offset + 1, 0xFF.toByte())
            rgba.put(offset + 2, 0xFF.toByte())
        }
        val hud = ScreenRegion(left = 100, top = 40, right = 196, bottom = 120) // image coords (50..98, 20..60)
        for (y in 20 until 60) {
            for (x in 50 until 98) {
                val offset = (y * width + x) * 4
                rgba.put(offset, 0xFF.toByte())
                rgba.put(offset + 1, 0xFF.toByte())
                rgba.put(offset + 2, 0xFF.toByte())
            }
        }
        // Cursor placed directly on sampled grid coordinate (gx=1 -> x=20, gy=3 -> y=88) must be masked.
        val cursor = ScreenPoint(20, 88)
        for (y in 81..95) {
            for (x in 13..27) {
                val offset = (y * width + x) * 4
                rgba.put(offset, 0xFF.toByte())
                rgba.put(offset + 1, 0xFF.toByte())
                rgba.put(offset + 2, 0xFF.toByte())
            }
        }
        assertFalse(FrameDiff.isMostlyBlack(rgba, display, ignoredHud = hud, ignoredPointer = null))
        assertTrue(FrameDiff.isMostlyBlack(rgba, display, ignoredHud = hud, ignoredPointer = cursor))

        // Material dark-mode background (#121212 = 18) in the unmasked interior must NOT be treated as black.
        for (y in 120 until 180) {
            for (x in 10 until 90) {
                val offset = (y * width + x) * 4
                rgba.put(offset, 18)
                rgba.put(offset + 1, 18)
                rgba.put(offset + 2, 18)
            }
        }
        assertFalse(FrameDiff.isMostlyBlack(rgba, display, ignoredHud = hud, ignoredPointer = cursor))
    }

    @Test
    fun approvalIgnoresClockAndBothHudPositionsButRejectsChangesBetweenThem() {
        val display = SkydiveDisplay(32, 24, 64, 48)
        val ignored = listOf(ScreenRegion(0, 0, 64, 4), ScreenRegion(0, 8, 20, 16), ScreenRegion(56, 8, 64, 16))
        for (scale in 1..2) {
            val stride = 32 / scale + 4
            val a = ByteBuffer.allocateDirect(stride * 24 / scale)
            val b = ByteBuffer.allocateDirect(a.capacity())
            val row = 6 / scale * stride
            b.put(1, 1)
            b.put(row + 2, 2)
            b.put(row + 30 / scale, 3)
            assertTrue(FrameDiff.sameContent(a, b, display, stride, scale, ignored))
            b.put(row + 10 / scale, 4)
            assertFalse(FrameDiff.sameContent(a, b, display, stride, scale, ignored))
        }
    }

    @Test
    fun pillCollapsedBeforeConfirmationStillUsesThePillBoundsFromTheCachedFrame() {
        val display = SkydiveDisplay(32, 24, 64, 48)
        val status = ScreenRegion(0, 0, 64, 4)

        fun capture(hud: ScreenRegion): CapturedScreen {
            val y = ByteBuffer.allocateDirect(32 * 24)
            val u = ByteBuffer.allocateDirect(16 * 12)
            val v = ByteBuffer.allocateDirect(16 * 12)
            return CapturedScreen(JavaI420Buffer.wrap(32, 24, y, 32, u, 16, v, 16, null), hud)
        }
        val pill = capture(ScreenRegion(0, 8, 20, 16))
        val bead = capture(ScreenRegion(0, 8, 4, 16))
        try {
            pill.buffer.dataY.put(6 * 32 + 8, 1)
            assertTrue(pill.matches(bead, display, status))
            bead.buffer.dataY.put(6 * 32 + 10, 1)
            assertFalse(pill.matches(bead, display, status))
        } finally {
            pill.buffer.release()
            bead.buffer.release()
        }
    }

    @Test
    fun displaySelectionNeverSilentlyFallsBackToMainWhenPrivateDisplayWasRequestedOrUnknown() {
        assertTrue(
            DisplaySelectionLogic.forStandardSession(
                wantsVirtualDefault = true,
                virtualDisplaySupported = true,
                shizukuPresence = ShizukuPresence.INSTALLED_STOPPED,
            ) is DisplayDecision.Blocked,
        )
        assertTrue(
            DisplaySelectionLogic.forStandardSession(
                wantsVirtualDefault = true,
                virtualDisplaySupported = false,
                shizukuPresence = ShizukuPresence.NOT_INSTALLED,
            ) is DisplayDecision.Blocked,
        )
        assertTrue(
            DisplaySelectionLogic.forAssistantLaunch(
                wantsVirtualDefault = false,
                handsFree = true,
                virtualDisplaySupported = true,
                shizukuPresence = ShizukuPresence.UNKNOWN,
                mainRouteReady = true,
                locked = false,
            ) is DisplayDecision.Blocked,
        )
        assertTrue(
            DisplaySelectionLogic.forAssistantLaunch(
                wantsVirtualDefault = false,
                handsFree = true,
                virtualDisplaySupported = true,
                shizukuPresence = ShizukuPresence.INSTALLED_STOPPED,
                mainRouteReady = true,
                locked = false,
            ) is DisplayDecision.Blocked,
        )
        assertEquals(
            DisplayDecision.Main,
            DisplaySelectionLogic.forAssistantLaunch(
                wantsVirtualDefault = false,
                handsFree = true,
                virtualDisplaySupported = true,
                shizukuPresence = ShizukuPresence.NOT_INSTALLED,
                mainRouteReady = true,
                locked = false,
            ),
        )
        assertTrue(
            DisplaySelectionLogic.forAssistantLaunch(
                wantsVirtualDefault = false,
                handsFree = true,
                virtualDisplaySupported = true,
                shizukuPresence = ShizukuPresence.NOT_INSTALLED,
                mainRouteReady = true,
                locked = true,
            ) is DisplayDecision.Blocked,
        )
    }

    @Test
    fun accessibilityTextLogicPreservesEmojiAndMidTextCursor() {
        val (merged, cursor) =
            AccessibilityTextLogic.mergeTextWithCursor(
                existing = "שלום עולם",
                incoming = "יקרים ",
                clear = false,
                selectionStart = 5,
                selectionEnd = 5,
            )
        assertEquals("שלום יקרים עולם", merged)
        assertEquals(11, cursor)

        // Emoji (surrogate pair) must be deleted as a full code point and preserve mid-text cursor position.
        assertEquals("היי ", AccessibilityTextLogic.backspaceText("היי 🪂"))
        assertEquals("היי !" to 4, AccessibilityTextLogic.backspaceTextWithCursor("היי 🪂!", 6, 6))
    }

    @Test
    fun stableReleaseReplacesBetaButNeverOffersAPreviewOrADebugReinstall() {
        assertTrue(UpdateLogic.isNewerVersion("1.0.0", "1.0.0-beta.1"))
        assertFalse(UpdateLogic.isNewerVersion("1.0.0", "1.0.0-debug"))
        assertFalse(UpdateLogic.isNewerVersion("1.1.0-beta.1", "1.0.0"))
        assertFalse(UpdateLogic.isNewerVersion("1.2.3.4", "1.0.0"))
    }

    @Test
    fun updateLogicParsesOfficialReleaseAndRejectsForeignUrls() {
        assertTrue(UpdateLogic.isNewerVersion("1.0.1", "1.0.0"))
        assertTrue(UpdateLogic.isNewerVersion("1.2.0", "1.1.9"))
        assertFalse(UpdateLogic.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(UpdateLogic.isNewerVersion("0.9.9", "1.0.0"))

        val validPayload =
            """
            {
              "tag_name": "v1.1.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/hermon586/tzanhan/releases/tag/v1.1.0",
              "assets": [
                {
                  "name": "other.apk",
                  "browser_download_url": "https://evil.example/other.apk"
                },
                {
                  "name": "tzanhan-1.1.0.apk",
                  "browser_download_url": "https://github.com/hermon586/tzanhan/releases/download/v1.1.0/tzanhan-1.1.0.apk"
                }
              ]
            }
            """.trimIndent()
        val parsed = UpdateLogic.parseReleaseJson(validPayload, currentVersion = "1.0.0")
        assertNotNull(parsed)
        assertEquals("1.1.0", parsed?.versionName)
        assertEquals(
            "https://github.com/hermon586/tzanhan/releases/download/v1.1.0/tzanhan-1.1.0.apk",
            parsed?.downloadUrl,
        )
        assertNull(UpdateLogic.parseReleaseJson(validPayload, currentVersion = "1.1.0"))

        val foreignPayload =
            """
            {
              "tag_name": "v2.0.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://evil.example/releases/v2.0.0",
              "assets": []
            }
            """.trimIndent()
        assertNull(UpdateLogic.parseReleaseJson(foreignPayload, currentVersion = "1.0.0"))
    }

    @Test
    fun onboardingLogicAdvancesThroughStepsHandlesSkipAndUpgradeAndHandsFreeFalse() {
        assertTrue(OnboardingLogic.shouldShow(onboardingDone = false, sessionActive = false, alreadyReady = false))
        assertFalse(OnboardingLogic.shouldShow(onboardingDone = true, sessionActive = false, alreadyReady = false))
        assertFalse(OnboardingLogic.shouldShow(onboardingDone = false, sessionActive = true, alreadyReady = false))
        assertFalse(OnboardingLogic.shouldShow(onboardingDone = false, sessionActive = false, alreadyReady = true))

        assertEquals(
            OnboardingStep.SIGN_IN,
            OnboardingLogic.currentStep(
                signedIn = false,
                microphoneGranted = false,
                skippedMicrophone = false,
                screenControlReady = false,
            ),
        )
        assertEquals(
            OnboardingStep.PERMISSIONS,
            OnboardingLogic.currentStep(
                signedIn = true,
                microphoneGranted = false,
                skippedMicrophone = false,
                screenControlReady = false,
            ),
        )
        assertEquals(
            OnboardingStep.SCREEN_CONTROL,
            OnboardingLogic.currentStep(
                signedIn = true,
                microphoneGranted = false,
                skippedMicrophone = true,
                screenControlReady = false,
            ),
        )
        assertEquals(
            OnboardingStep.EXTRAS,
            OnboardingLogic.currentStep(
                signedIn = true,
                microphoneGranted = false,
                skippedMicrophone = true,
                screenControlReady = false,
                skippedScreenControl = true,
            ),
        )
        assertEquals(
            OnboardingStep.EXTRAS,
            OnboardingLogic.currentStep(
                signedIn = true,
                microphoneGranted = true,
                skippedMicrophone = false,
                screenControlReady = true,
            ),
        )
        assertEquals(
            DisplayDecision.Main,
            DisplaySelectionLogic.forAssistantLaunch(
                wantsVirtualDefault = false,
                handsFree = false,
                virtualDisplaySupported = true,
                shizukuPresence = ShizukuPresence.READY,
                mainRouteReady = true,
                locked = false,
            ),
        )
    }

    @Test
    fun lockedAssistantRequiresReadyBackgroundModeAndAnEffectiveLiveMic() {
        val settings = SettingsSnapshot(allowLockedAssistant = true, virtualDisplay = true)

        fun SettingsSnapshot.ready(
            defaultAssistant: Boolean = true,
            signedIn: Boolean = true,
            microphoneGranted: Boolean = true,
            virtualDisplayAvailable: Boolean = true,
        ) = canUseLockedAssistant(defaultAssistant, signedIn, microphoneGranted, virtualDisplayAvailable)

        assertTrue(settings.ready())
        assertFalse(settings.ready(defaultAssistant = false))
        assertFalse(settings.ready(signedIn = false))
        assertFalse(settings.ready(microphoneGranted = false))
        assertFalse(settings.ready(virtualDisplayAvailable = false))
        assertFalse(settings.copy(allowLockedAssistant = false).ready())
        assertFalse(settings.copy(virtualDisplay = false).ready())
        assertFalse(settings.copy(liveMic = false).ready())
        // The hands-free launch profile forces the microphone on.
        assertTrue(settings.copy(virtualDisplay = false, liveMic = false, assistantHandsFree = true).ready())
    }

    @Test
    fun settingsInitialDefaultsPersistAcrossFreshLaunchesAndDetectLegacyUpgrade() {
        val access = InMemoryPreferences()

        fun load(prefs: InMemoryPreferences) = FreefallSettings.load(prefs, access, hasPortalToken = false)

        val fresh = InMemoryPreferences()
        val first = load(fresh)
        assertFalse(first.assistantHandsFree)
        assertFalse(first.onboardingDone)
        assertEquals(false, fresh.all["assistant_hands_free"])
        assertEquals(false, fresh.all["onboarding_done"])
        fresh.edit().putBoolean("live_mic", false).apply()
        assertEquals(first.copy(liveMic = false), load(fresh))

        val legacy = InMemoryPreferences()
        legacy.edit().putBoolean("live_mic", false).apply()
        val upgraded = load(legacy)
        assertTrue(upgraded.assistantHandsFree)
        assertTrue(upgraded.onboardingDone)
        assertEquals(true, legacy.all["assistant_hands_free"])
        assertEquals(true, legacy.all["onboarding_done"])
        assertEquals(upgraded, load(legacy))

        val explicit = InMemoryPreferences()
        explicit.edit().putBoolean("assistant_hands_free", false).apply()
        assertFalse(load(explicit).assistantHandsFree)
        assertEquals(false, explicit.all["assistant_hands_free"])
        assertEquals(true, explicit.all["onboarding_done"])
        assertTrue(load(explicit).onboardingDone)
    }
}
