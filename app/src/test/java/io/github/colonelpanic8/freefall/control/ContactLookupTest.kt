package io.github.colonelpanic8.freefall.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactLookupTest {
    private val contacts =
        listOf(
            ContactMatch("דני כהן", "050-123-4567", contactId = "1"),
            ContactMatch("דני עבודה", "03-654-3210", contactId = "2"),
            ContactMatch("אמא", "+972 52-765-4321", contactId = "3"),
            ContactMatch("אמא", "03-555-1111", contactId = "3"),
            ContactMatch("Dana Levi", "0541112222", contactId = "4"),
            ContactMatch("Dana", "050-111-1111", contactId = "5"),
            ContactMatch("Dana", "052-222-2222", contactId = "6"),
        )

    @Test
    fun `normalizes Israeli and international phone numbers for WhatsApp`() {
        assertEquals("972501234567", ContactLookup.normalizePhoneForWhatsApp("050-123-4567"))
        assertEquals("972527654321", ContactLookup.normalizePhoneForWhatsApp("+972 52-765-4321"))
        assertEquals("972541112222", ContactLookup.normalizePhoneForWhatsApp("00972541112222"))
        assertEquals("97236543210", ContactLookup.normalizePhoneForWhatsApp("03-654-3210"))
        assertEquals("14155551212", ContactLookup.normalizePhoneForWhatsApp("+1 (415) 555-1212"))
    }

    @Test
    fun `matches unique names with Hebrew prefixes and reports ambiguous contacts instead of guessing`() {
        val ambiguous = ContactLookup.resolveFromList("דני", contacts) as ContactResolution.Ambiguous
        assertEquals(listOf("דני כהן", "דני עבודה"), ambiguous.names)

        // Two distinct people with the exact same display name must be Ambiguous (grouped by contactId).
        val duplicateDana = ContactLookup.resolveFromList("Dana", contacts) as ContactResolution.Ambiguous
        assertEquals(listOf("Dana", "Dana"), duplicateDana.names)

        val exactDanny = ContactLookup.resolveFromList("לדני כהן", contacts) as ContactResolution.Unique
        assertEquals("050-123-4567", exactDanny.match.phone)

        // One person (same contactId) with mobile + landline resolves uniquely and prefers mobile.
        val mom = ContactLookup.resolveFromList("את אמא", contacts) as ContactResolution.Unique
        assertEquals("+972 52-765-4321", mom.match.phone)

        val danaLevi = ContactLookup.resolveFromList("Dana Levi", contacts) as ContactResolution.Unique
        assertEquals("Dana Levi", danaLevi.match.name)

        assertEquals(ContactResolution.NotFound, ContactLookup.resolveFromList("משה", contacts))
    }

    @Test
    fun `distinguishes phone numbers from contact names`() {
        assertTrue(ContactLookup.looksLikePhoneNumber("050-123-4567"))
        assertTrue(ContactLookup.looksLikePhoneNumber("+972501234567"))
        assertFalse(ContactLookup.looksLikePhoneNumber("דני"))
        assertFalse(ContactLookup.looksLikePhoneNumber("אמא 2"))
    }
}
