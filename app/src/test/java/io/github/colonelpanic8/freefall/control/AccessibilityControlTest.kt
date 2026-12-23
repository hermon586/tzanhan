package io.github.colonelpanic8.freefall.control

import io.github.colonelpanic8.freefall.data.FreefallSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.io.encoding.Base64

class AccessibilityControlTest {
    @Test
    fun handoffWaitsForAFreshFrameEvenWhenTouchesOverlapThePause() {
        val touch = MainScreenTouch(bootMillis = 100_000L)
        assertEquals(0L, touch.visibleSince(0L, 1L))
        touch.started(10L)
        assertEquals(null, touch.visibleSince(0L, 150L))
        touch.ended(200L)
        touch.started(600L)
        touch.ended(800L)
        assertEquals(null, touch.visibleSince(0L, 1_200L))
        assertEquals(101_300L, touch.visibleSince(0L, 1_300L))
        assertEquals(101_350L, touch.visibleSince(101_350L, 1_400L))
        touch.started(1_400L)
        assertEquals(111_400L, touch.visibleSince(0L, 11_400L))
    }

    @Test
    fun `accessibilityTextLogic decodes Hebrew Base64, merges text, and handles backspace`() {
        val sample = "שלום עולם! מה קורה?"
        val encoded = Base64.encode(sample.encodeToByteArray())
        assertEquals(sample, AccessibilityTextLogic.decodeBase64Text(encoded))

        assertEquals(
            "הודעה חדשה",
            AccessibilityTextLogic.mergeText(existing = "טקסט ישן", incoming = "הודעה חדשה", clear = true),
        )
        assertEquals(
            "שלום עולם",
            AccessibilityTextLogic.mergeText(
                existing = "שלום ",
                incoming = "עולם",
                clear = false,
                selectionStart = -1,
                selectionEnd = -1,
            ),
        )
        assertEquals(
            "שלום דנה מה שלומך",
            AccessibilityTextLogic.mergeText(
                existing = "שלום יוסי מה שלומך",
                incoming = "דנה",
                clear = false,
                selectionStart = 5,
                selectionEnd = 9,
            ),
        )

        assertEquals("שלו", AccessibilityTextLogic.backspaceText("שלום"))
        assertEquals("שלום ", AccessibilityTextLogic.backspaceText("שלום עולם", 5, 9))
        assertEquals("שום", AccessibilityTextLogic.backspaceText("שלום", 2, 2))
        assertEquals("", AccessibilityTextLogic.backspaceText(""))
    }

    @Test
    fun normalizeBackendsIncludesAccessibilityFallbackForLegacyPrefs() {
        assertEquals(
            listOf("shizuku", "portal", "accessibility"),
            FreefallSettings.normalizeBackends(listOf("shizuku", "portal")),
        )
        assertEquals(
            listOf("accessibility", "shizuku", "portal"),
            FreefallSettings.preferredBackendOrder("accessibility"),
        )
        assertEquals(
            listOf("shizuku", "accessibility", "portal"),
            FreefallSettings.normalizeBackends(emptyList()),
        )
    }
}
