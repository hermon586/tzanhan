package io.github.colonelpanic8.freefall.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryStoreTest {
    @Test
    fun `upsert overwrites matching keys case-insensitively and enforces entry cap`() {
        var list = emptyList<MemoryEntry>()
        list = MemoryLogic.upsert(list, "חניה", "קומה -2 B14").first
        list = MemoryLogic.upsert(list, "בית", "הרצל 12 תל אביב").first
        list = MemoryLogic.upsert(list, "חניה", "קומה -1 C3").first

        assertEquals(2, list.size)
        assertEquals("קומה -1 C3", list.first { it.key == "חניה" }.value)

        for (i in 1..40) {
            list = MemoryLogic.upsert(list, "key$i", "val$i").first
        }
        assertEquals(MemoryLogic.MAX_ENTRIES, list.size)
    }

    @Test
    fun `remove, JSON round-trip, prompt formatting, and exact phone hints work cleanly`() {
        var list = emptyList<MemoryEntry>()
        list = MemoryLogic.upsert(list, "Dana work", "03-999-0000").first
        list = MemoryLogic.upsert(list, "Dana", "050-123-4567").first
        list = MemoryLogic.upsert(list, "אשתי", "דנה 050-123-4567").first
        list = MemoryLogic.upsert(list, "בית", "הרצל 12").first

        val decoded = MemoryLogic.decode(MemoryLogic.encode(list))
        assertEquals(list, decoded)

        // Exact key match must win over earlier prefix entry ("Dana work").
        assertEquals("Dana" to "050-123-4567", MemoryLogic.findPhoneHint(list, "Dana"))
        assertEquals("אשתי" to "050-123-4567", MemoryLogic.findPhoneHint(list, "לאשתי"))
        assertNull(MemoryLogic.findPhoneHint(list, "דנה"))
        assertNull(MemoryLogic.findPhoneHint(list, "בית"))

        val prompt = MemoryLogic.formatForPrompt(list).orEmpty()
        assertTrue(prompt.contains("- אשתי = דנה 050-123-4567"))
        assertTrue(prompt.contains("- בית = הרצל 12"))

        val (afterRemove, removed) = MemoryLogic.remove(list, "בית")
        assertTrue(removed)
        assertEquals(3, afterRemove.size)
        assertFalse(MemoryLogic.remove(afterRemove, "לא קיים").second)
    }
}
