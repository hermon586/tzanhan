package io.github.colonelpanic8.freefall.control

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

internal data class ContactMatch(
    val name: String,
    val phone: String,
    val contactId: String = "",
)

internal sealed interface ContactResolution {
    data class Unique(
        val match: ContactMatch,
    ) : ContactResolution

    data class Ambiguous(
        val names: List<String>,
    ) : ContactResolution

    data object NotFound : ContactResolution
}

internal object ContactLookup {
    private const val CACHE_TTL_MS = 30_000L
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val cacheLock = Any()
    private var cachedContacts: List<ContactMatch>? = null
    private var cachedAtMs = 0L

    fun hasContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun hasCallPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    fun looksLikePhoneNumber(query: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return false
        var digits = 0
        for (ch in trimmed) {
            when {
                ch.isDigit() -> digits++
                ch == '+' || ch == '-' || ch == ' ' || ch == '(' || ch == ')' || ch == '.' -> Unit
                else -> return false
            }
        }
        return digits >= 3
    }

    /** Formats Israeli numbers (05x/0x) into international digits without '+' for WhatsApp deep links. */
    fun normalizePhoneForWhatsApp(raw: String): String {
        val trimmed = raw.trim()
        val hasPlus = trimmed.startsWith("+")
        val digits = trimmed.filter(Char::isDigit)
        return when {
            digits.isEmpty() -> ""
            hasPlus -> digits
            digits.startsWith("00") -> digits.drop(2)
            digits.startsWith("972") && digits.length >= 11 -> digits
            digits.startsWith("0") && digits.length in 9..10 -> "972" + digits.drop(1)
            else -> digits
        }
    }

    fun normalizePhoneForDial(raw: String): String {
        val trimmed = raw.trim()
        val plus = if (trimmed.startsWith("+")) "+" else ""
        return plus + trimmed.filter { it.isDigit() || it == '*' || it == '#' }
    }

    fun resolveFromList(
        rawQuery: String,
        contacts: List<ContactMatch>,
    ): ContactResolution {
        val query = normalizeName(rawQuery)
        if (query.isEmpty() || contacts.isEmpty()) return ContactResolution.NotFound
        val terms = expandNameTerms(query)

        fun tier(contact: ContactMatch): Int {
            val name = normalizeName(contact.name)
            val words = name.split(' ').filter { it.isNotEmpty() }
            return when {
                terms.any { name == it } -> 4
                terms.any { t -> words.any { it == t } } -> 3
                terms.any { name.startsWith(it) } -> 2
                terms.any { t -> words.any { it.startsWith(t) } } -> 1
                else -> 0
            }
        }

        val scored = contacts.mapNotNull { c -> tier(c).takeIf { it > 0 }?.let { c to it } }
        if (scored.isEmpty()) return ContactResolution.NotFound
        val bestTier = scored.maxOf { it.second }
        val top = scored.filter { it.second == bestTier }.map { it.first }
        // Group by CONTACT_ID when available so two distinct people with the same name stay Ambiguous,
        // while one person with mobile + landline resolves cleanly to their mobile number.
        val distinctPeople =
            top.groupBy { contact ->
                if (contact.contactId.isNotEmpty()) {
                    "id:${contact.contactId}"
                } else {
                    "num:${normalizeName(contact.name)}|${normalizePhoneForWhatsApp(contact.phone)}"
                }
            }
        if (distinctPeople.size > 1) {
            val candidateNames = distinctPeople.values.map { it.first().name }.take(4)
            return ContactResolution.Ambiguous(candidateNames)
        }
        val personNumbers = distinctPeople.values.single()
        val bestNumber = personNumbers.firstOrNull { isIsraeliMobile(it.phone) } ?: personNumbers.first()
        return ContactResolution.Unique(bestNumber)
    }

    fun resolve(
        context: Context,
        rawQuery: String,
        memoryLookup: (String) -> Pair<String, String>? = { null },
        fresh: Boolean = false,
    ): ContactResolution {
        val query = rawQuery.trim()
        if (query.isEmpty()) return ContactResolution.NotFound
        if (looksLikePhoneNumber(query)) return ContactResolution.Unique(ContactMatch(query, query))

        // Exact memory alias (e.g. "אשתי = דנה 050...") wins before scanning Contacts.
        memoryLookup(query)?.let { (label, phone) ->
            return ContactResolution.Unique(ContactMatch(label, phone))
        }

        if (!hasContactsPermission(context)) {
            synchronized(cacheLock) { cachedContacts = null }
            return ContactResolution.NotFound
        }
        val (contacts, fromCache) = loadContacts(context, forceRefresh = fresh)
        val resolution = resolveFromList(query, contacts)
        if (resolution is ContactResolution.NotFound && fromCache) {
            return resolveFromList(query, loadContacts(context, forceRefresh = true).first)
        }
        return resolution
    }

    private fun loadContacts(
        context: Context,
        forceRefresh: Boolean,
    ): Pair<List<ContactMatch>, Boolean> {
        val now = SystemClock.elapsedRealtime()
        if (!forceRefresh) {
            synchronized(cacheLock) {
                val existing = cachedContacts
                if (existing != null && now - cachedAtMs < CACHE_TTL_MS) {
                    return existing to true
                }
            }
        }
        val fresh = queryContacts(context)
        synchronized(cacheLock) {
            cachedContacts = fresh
            cachedAtMs = SystemClock.elapsedRealtime()
        }
        return fresh to false
    }

    private fun queryContacts(context: Context): List<ContactMatch> {
        val results = mutableListOf<ContactMatch>()
        val projection =
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
        val queried =
            runCatching {
                context.contentResolver
                    .query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        projection,
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        val idCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                        val nameCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                        val numCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                        while (cursor.moveToNext()) {
                            val id = if (idCol >= 0) cursor.getString(idCol)?.trim().orEmpty() else ""
                            val name = if (nameCol >= 0) cursor.getString(nameCol)?.trim().orEmpty() else ""
                            val num = if (numCol >= 0) cursor.getString(numCol)?.trim().orEmpty() else ""
                            if (name.isNotEmpty() && num.isNotEmpty()) {
                                results += ContactMatch(name, num, id)
                            }
                        }
                    }
            }
        if (queried.isFailure) return emptyList()
        return results
    }

    private fun normalizeName(text: String): String =
        text
            .trim()
            .lowercase()
            .replace("״", "")
            .replace("\"", "")
            .replace("׳", "'")
            .replace(WHITESPACE_REGEX, " ")

    private fun expandNameTerms(query: String): List<String> =
        buildList {
            add(query)
            val withoutWordPrefix =
                query
                    .removePrefix("את ")
                    .removePrefix("אל ")
                    .removePrefix("עם ")
                    .trim()
            if (withoutWordPrefix != query && withoutWordPrefix.isNotEmpty()) add(withoutWordPrefix)
            // Handle Hebrew preposition "ל" attached directly to a name (e.g. "לדני" -> "דני").
            if (query.startsWith("ל") && query.length >= 3) {
                add(query.drop(1))
            }
        }.distinct()

    private fun isIsraeliMobile(phone: String): Boolean {
        val normalized = normalizePhoneForWhatsApp(phone)
        return normalized.startsWith("9725") && normalized.length == 12
    }
}
