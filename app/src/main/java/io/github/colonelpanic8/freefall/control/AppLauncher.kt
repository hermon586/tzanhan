package io.github.colonelpanic8.freefall.control

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.Display

internal data class LaunchableApp(
    val packageName: String,
    val className: String,
    val label: String,
)

internal object AppLauncher {
    private const val CACHE_TTL_MS = 60_000L
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val cacheLock = Any()
    private var cachedApps: List<LaunchableApp>? = null
    private var cachedAtMs = 0L

    private val HEBREW_ALIASES: Map<String, List<String>> =
        mapOf(
            "ווצאפ" to listOf("whatsapp", "com.whatsapp"),
            "וואטסאפ" to listOf("whatsapp", "com.whatsapp"),
            "ואטסאפ" to listOf("whatsapp", "com.whatsapp"),
            "וואצאפ" to listOf("whatsapp", "com.whatsapp"),
            "וויז" to listOf("waze", "com.waze"),
            "וייז" to listOf("waze", "com.waze"),
            "מפות" to listOf("maps", "com.google.android.apps.maps"),
            "גוגל מפות" to listOf("maps", "com.google.android.apps.maps"),
            "יוטיוב" to listOf("youtube", "com.google.android.youtube"),
            "יוטיוב מיוזיק" to listOf("youtube music", "com.google.android.apps.youtube.music"),
            "טלגרם" to listOf("telegram", "org.telegram"),
            "גימייל" to listOf("gmail", "com.google.android.gm"),
            "ג'ימייל" to listOf("gmail", "com.google.android.gm"),
            "מייל" to listOf("gmail", "mail"),
            "ספוטיפיי" to listOf("spotify", "com.spotify"),
            "כרום" to listOf("chrome", "com.android.chrome"),
            "דפדפן" to listOf("chrome", "browser", "samsung.android.app.sbrowser"),
            "הגדרות" to listOf("settings", "com.android.settings"),
            "שעון" to listOf("clock", "deskclock", "clockpackage"),
            "טלפון" to listOf("phone", "dialer"),
            "חייגן" to listOf("phone", "dialer"),
            "הודעות" to listOf("messages", "messaging"),
            "מצלמה" to listOf("camera"),
            "יומן" to listOf("calendar"),
            "לוח שנה" to listOf("calendar"),
            "מחשבון" to listOf("calculator"),
            "גלריה" to listOf("gallery", "photos"),
            "תמונות" to listOf("photos", "gallery"),
            "אינסטגרם" to listOf("instagram", "com.instagram.android"),
            "פייסבוק" to listOf("facebook", "com.facebook.katana"),
            "ביט" to listOf("bit", "poalim"),
            "פנגו" to listOf("pango"),
            "מוביט" to listOf("moovit"),
            "פתקים" to listOf("notes", "keep"),
            "אנשי קשר" to listOf("contacts"),
        )

    fun queryLaunchableApps(context: Context): List<LaunchableApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved =
            if (Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        return resolved
            .filter { it.activityInfo.exported && it.activityInfo.packageName != context.packageName }
            .map {
                val label =
                    runCatching { it.loadLabel(pm).toString().trim() }
                        .getOrNull()
                        .orEmpty()
                        .ifBlank { it.activityInfo.packageName }
                LaunchableApp(
                    packageName = it.activityInfo.packageName,
                    className = it.activityInfo.name,
                    label = label,
                )
            }.distinctBy { it.packageName to it.className }
    }

    fun findBestMatch(
        rawQuery: String,
        candidates: List<LaunchableApp>,
    ): LaunchableApp? {
        val query = normalize(rawQuery)
        if (query.isEmpty() || candidates.isEmpty()) return null
        val terms = expandTerms(query)
        val normalizedLabels = Array(candidates.size) { normalize(candidates[it].label) }
        val normalizedPackages = Array(candidates.size) { candidates[it].packageName.lowercase() }

        // 1. Exact label or package match
        for (i in candidates.indices) {
            if (normalizedLabels[i] in terms || normalizedPackages[i] in terms) return candidates[i]
        }

        // 2. Prefix label match
        for (i in candidates.indices) {
            val label = normalizedLabels[i]
            if (terms.any { term -> label.startsWith(term) }) return candidates[i]
        }

        // 3. Contains label match
        for (i in candidates.indices) {
            val label = normalizedLabels[i]
            if (terms.any { term -> label.contains(term) }) return candidates[i]
        }

        // 4. Package name contains term
        for (i in candidates.indices) {
            val pkg = normalizedPackages[i]
            if (terms.any { term -> term.length >= 3 && pkg.contains(term) }) return candidates[i]
        }
        return null
    }

    fun launch(
        context: Context,
        rawQuery: String,
        displayId: Int = Display.DEFAULT_DISPLAY,
        current: () -> Boolean = { true },
    ): String? {
        val (apps, fromCache) = loadApps(context, forceRefresh = false)
        var match = findBestMatch(rawQuery, apps)
        if (match == null && fromCache) {
            match = findBestMatch(rawQuery, loadApps(context, forceRefresh = true).first)
        }
        if (match == null || !current()) return null
        val intent =
            Intent
                .makeMainActivity(ComponentName(match.packageName, match.className))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val started =
            runCatching {
                if (Build.VERSION.SDK_INT >= 26 && displayId != Display.DEFAULT_DISPLAY) {
                    val options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle()
                    context.startActivity(intent, options)
                } else {
                    context.startActivity(intent)
                }
                true
            }.getOrDefault(false)
        if (!started) {
            synchronized(cacheLock) { cachedApps = null }
        }
        return if (started) match.label else null
    }

    private fun loadApps(
        context: Context,
        forceRefresh: Boolean,
    ): Pair<List<LaunchableApp>, Boolean> {
        val now = SystemClock.elapsedRealtime()
        if (!forceRefresh) {
            synchronized(cacheLock) {
                val existing = cachedApps
                if (existing != null && now - cachedAtMs < CACHE_TTL_MS) {
                    return existing to true
                }
            }
        }
        val fresh = queryLaunchableApps(context)
        synchronized(cacheLock) {
            cachedApps = fresh
            cachedAtMs = SystemClock.elapsedRealtime()
        }
        return fresh to false
    }

    private fun normalize(text: String): String =
        text
            .trim()
            .lowercase()
            .replace("״", "")
            .replace("\"", "")
            .replace("׳", "'")
            .replace(WHITESPACE_REGEX, " ")

    private fun expandTerms(query: String): List<String> =
        buildList {
            add(query)
            HEBREW_ALIASES[query]?.let(::addAll)
            // Strip common Hebrew prefix "את " or "ל" if present.
            val stripped = query.removePrefix("את ").trim()
            if (stripped != query && stripped.isNotEmpty()) {
                add(stripped)
                HEBREW_ALIASES[stripped]?.let(::addAll)
            }
        }.distinct()
}
