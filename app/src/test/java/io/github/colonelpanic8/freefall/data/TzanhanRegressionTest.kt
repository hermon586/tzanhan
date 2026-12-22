package io.github.colonelpanic8.freefall.data

import io.github.colonelpanic8.freefall.DisplayDecision
import io.github.colonelpanic8.freefall.DisplaySelectionLogic
import io.github.colonelpanic8.freefall.ShizukuPresence
import io.github.colonelpanic8.freefall.control.AccessibilityTextLogic
import io.github.colonelpanic8.freefall.skydive.FrameDiff
import io.github.colonelpanic8.freefall.ui.OnboardingLogic
import io.github.colonelpanic8.freefall.ui.OnboardingStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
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
    fun settingsInitialDefaultsPersistAcrossFreshLaunchesAndDetectLegacyUpgrade() {
        // Fresh install writes explicit false defaults for both flags on first load.
        assertEquals(
            false to false,
            FreefallSettings.resolveInitialDefaults(
                existingKeys = emptySet(),
                missingHandsFree = true,
                missingOnboarding = true,
            ),
        )
        // Second launch after fresh install (even if live_mic or onboarding_done was later written): no migration overwrite.
        assertEquals(
            null to null,
            FreefallSettings.resolveInitialDefaults(
                existingKeys = setOf("live_mic", "assistant_hands_free", "onboarding_done"),
                missingHandsFree = false,
                missingOnboarding = false,
            ),
        )
        // Legacy upgrade from earlier build (prefs non-empty, onboarding_done missing): preserve handsFree=true and skip onboarding.
        assertEquals(
            true to true,
            FreefallSettings.resolveInitialDefaults(
                existingKeys = setOf("live_mic", "effort"),
                missingHandsFree = true,
                missingOnboarding = true,
            ),
        )
        // Legacy upgrade where user explicitly saved assistant_hands_free earlier: don't overwrite handsFree, skip onboarding.
        assertEquals(
            null to true,
            FreefallSettings.resolveInitialDefaults(
                existingKeys = setOf("live_mic", "assistant_hands_free"),
                missingHandsFree = false,
                missingOnboarding = true,
            ),
        )
    }
}
