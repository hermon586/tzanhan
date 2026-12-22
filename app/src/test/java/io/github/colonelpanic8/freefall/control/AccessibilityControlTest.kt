package io.github.colonelpanic8.freefall.control

import io.github.colonelpanic8.freefall.data.FreefallSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.io.encoding.Base64

class AccessibilityControlTest {
    @Test
    fun decodesHebrewUtf8Base64() {
        val sample = "שלום עולם! מה קורה?"
        val encoded = Base64.encode(sample.encodeToByteArray())
        assertEquals(sample, AccessibilityTextLogic.decodeBase64Text(encoded))
    }

    @Test
    fun mergeTextReplacesWhenClearIsTrue() {
        assertEquals(
            "הודעה חדשה",
            AccessibilityTextLogic.mergeText(
                existing = "טקסט ישן",
                incoming = "הודעה חדשה",
                clear = true,
            ),
        )
    }

    @Test
    fun mergeTextAppendsWhenSelectionUnavailable() {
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
    }

    @Test
    fun mergeTextInsertsAtCursorAndReplacesSelection() {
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
    }

    @Test
    fun backspaceRemovesLastCharOrSelection() {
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
