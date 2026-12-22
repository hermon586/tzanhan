package io.github.colonelpanic8.freefall.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class MemoryEntry(
    val key: String,
    val value: String,
)

internal object MemoryLogic {
    const val MAX_ENTRIES = 30
    const val MAX_KEY_CHARS = 40
    const val MAX_VALUE_CHARS = 140
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val PHONE_PATTERN = Regex("""[+]?\d[\d\s\-()]{6,18}\d""")

    fun normalizeKey(raw: String): String =
        raw
            .trim()
            .replace(WHITESPACE_REGEX, " ")
            .take(MAX_KEY_CHARS)

    fun normalizeValue(raw: String): String =
        raw
            .trim()
            .replace(WHITESPACE_REGEX, " ")
            .take(MAX_VALUE_CHARS)

    fun upsert(
        entries: List<MemoryEntry>,
        rawKey: String,
        rawValue: String,
    ): Pair<List<MemoryEntry>, MemoryEntry?> {
        val key = normalizeKey(rawKey)
        val value = normalizeValue(rawValue)
        if (key.isEmpty() || value.isEmpty()) return entries to null
        val entry = MemoryEntry(key, value)
        val existingIndex = entries.indexOfFirst { it.key.equals(key, ignoreCase = true) }
        val updated =
            if (existingIndex >= 0) {
                entries.toMutableList().apply { this[existingIndex] = entry }
            } else {
                (entries + entry).takeLast(MAX_ENTRIES)
            }
        return updated to entry
    }

    fun remove(
        entries: List<MemoryEntry>,
        rawKey: String,
    ): Pair<List<MemoryEntry>, Boolean> {
        val key = normalizeKey(rawKey)
        if (key.isEmpty()) return entries to false
        val filtered = entries.filterNot { it.key.equals(key, ignoreCase = true) }
        return filtered to (filtered.size != entries.size)
    }

    fun formatForPrompt(entries: List<MemoryEntry>): String? {
        if (entries.isEmpty()) return null
        val lines = entries.joinToString("\n") { "- ${it.key} = ${it.value}" }
        return "Saved personal memory on this device (use automatically when relevant):\n$lines"
    }

    fun findPhoneHint(
        entries: List<MemoryEntry>,
        rawQuery: String,
    ): Pair<String, String>? {
        val query = normalizeKey(rawQuery).lowercase()
        if (query.isEmpty()) return null
        val stripped =
            query
                .removePrefix("את ")
                .removePrefix("אל ")
                .removePrefix("עם ")
                .let { if (it.startsWith("ל") && it.length >= 3) it.drop(1) else it }
                .trim()
        // Only exact key matches are eligible for phone aliases (never partial substring matches).
        val match =
            entries.firstOrNull { it.key.lowercase() == query }
                ?: entries.firstOrNull { stripped.length >= 2 && it.key.lowercase() == stripped }
                ?: return null
        val phone = PHONE_PATTERN.find(match.value)?.value?.trim() ?: return null
        return match.key to phone
    }

    fun encode(entries: List<MemoryEntry>): String =
        buildJsonArray {
            entries.forEach { entry ->
                add(
                    buildJsonObject {
                        put("k", entry.key)
                        put("v", entry.value)
                    },
                )
            }
        }.toString()

    fun decode(raw: String?): List<MemoryEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = Json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
            array
                .mapNotNull { item ->
                    val obj = item as? JsonObject ?: return@mapNotNull null
                    val k =
                        obj["k"]
                            ?.jsonPrimitive
                            ?.content
                            ?.let(::normalizeKey)
                            .orEmpty()
                    val v =
                        obj["v"]
                            ?.jsonPrimitive
                            ?.content
                            ?.let(::normalizeValue)
                            .orEmpty()
                    if (k.isNotEmpty() && v.isNotEmpty()) MemoryEntry(k, v) else null
                }.takeLast(MAX_ENTRIES)
        }.getOrDefault(emptyList())
    }
}

class FreefallMemoryStore(
    context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(MemoryLogic.decode(prefs.getString(KEY_ENTRIES, null)))
    val entries: StateFlow<List<MemoryEntry>> = mutable.asStateFlow()
    val current: List<MemoryEntry> get() = mutable.value

    @Volatile private var cachedPromptReady = false

    @Volatile private var cachedPromptValue: String? = null

    @Synchronized
    fun remember(
        key: String,
        value: String,
    ): MemoryEntry? {
        val (next, saved) = MemoryLogic.upsert(mutable.value, key, value)
        if (saved != null) persist(next)
        return saved
    }

    @Synchronized
    fun forget(key: String): Boolean {
        val (next, removed) = MemoryLogic.remove(mutable.value, key)
        if (removed) persist(next)
        return removed
    }

    @Synchronized
    fun clear() {
        if (mutable.value.isEmpty()) return
        persist(emptyList())
    }

    fun promptSummary(): String? {
        if (cachedPromptReady) return cachedPromptValue
        synchronized(this) {
            if (!cachedPromptReady) {
                cachedPromptValue = MemoryLogic.formatForPrompt(mutable.value)
                cachedPromptReady = true
            }
            return cachedPromptValue
        }
    }

    fun findPhoneHint(query: String): Pair<String, String>? = MemoryLogic.findPhoneHint(mutable.value, query)

    private fun persist(next: List<MemoryEntry>) {
        prefs.edit { putString(KEY_ENTRIES, MemoryLogic.encode(next)) }
        mutable.value = next
        cachedPromptReady = false
        cachedPromptValue = null
    }

    private companion object {
        const val FILE = "freefall.memory"
        const val KEY_ENTRIES = "entries_json"
    }
}
