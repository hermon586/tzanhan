package io.github.colonelpanic8.freefall.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import io.github.colonelpanic8.freefall.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class AvailableUpdate(
    val versionName: String,
    val downloadUrl: String,
    val releaseUrl: String,
)

internal object UpdateLogic {
    private const val ALLOWED_RELEASES_PREFIX = "https://github.com/hermon586/tzanhan/releases/"
    private const val ALLOWED_DOWNLOAD_PREFIX = "https://github.com/hermon586/tzanhan/releases/download/"
    private val STABLE_TAG = Regex("""[vV]?[0-9]+\.[0-9]+\.[0-9]+""")
    private val json = Json { ignoreUnknownKeys = true }

    fun isNewerVersion(
        candidate: String,
        current: String,
    ): Boolean {
        if (!STABLE_TAG.matches(candidate)) return false
        val candParts = parseVersionParts(candidate)
        val currParts = parseVersionParts(current)
        if (candParts.isEmpty() || currParts.isEmpty()) return false
        val maxLen = maxOf(candParts.size, currParts.size)
        for (i in 0 until maxLen) {
            val c = candParts.getOrElse(i) { 0 }
            val cur = currParts.getOrElse(i) { 0 }
            if (c != cur) return c > cur
        }
        return '-' in current && !current.endsWith("-debug")
    }

    fun parseReleaseJson(
        body: String,
        currentVersion: String,
    ): AvailableUpdate? {
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        if (obj["draft"]?.jsonPrimitive?.booleanOrNull == true) return null
        if (obj["prerelease"]?.jsonPrimitive?.booleanOrNull == true) return null
        val tag =
            obj["tag_name"]
                ?.jsonPrimitive
                ?.contentOrNull
                ?.trim()
                .orEmpty()
        val version = tag.removePrefix("v").removePrefix("V")
        if (version.isEmpty() || !isNewerVersion(version, currentVersion)) return null
        val releaseUrl =
            obj["html_url"]
                ?.jsonPrimitive
                ?.contentOrNull
                ?.trim()
                .orEmpty()
        if (!releaseUrl.startsWith(ALLOWED_RELEASES_PREFIX)) return null
        val apkUrl =
            obj["assets"]
                ?.jsonArray
                ?.mapNotNull { it.jsonObject }
                ?.firstOrNull { asset ->
                    val name = asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    name.startsWith("tzanhan-", ignoreCase = true) && name.endsWith(".apk", ignoreCase = true)
                }?.get("browser_download_url")
                ?.jsonPrimitive
                ?.contentOrNull
                ?.takeIf { it.startsWith(ALLOWED_DOWNLOAD_PREFIX) }
        return AvailableUpdate(
            versionName = version,
            downloadUrl = apkUrl ?: releaseUrl,
            releaseUrl = releaseUrl,
        )
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val core =
            raw
                .trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
        if (core.isEmpty()) return emptyList()
        return core.split('.').map { it.toIntOrNull() ?: return emptyList() }
    }
}

class AppUpdateChecker(
    context: Context,
    private val httpClient: () -> OkHttpClient,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val checking = AtomicBoolean(false)
    private val mutableUpdate = MutableStateFlow<AvailableUpdate?>(null)
    val availableUpdate: StateFlow<AvailableUpdate?> = mutableUpdate.asStateFlow()

    suspend fun checkIfDue(nowMillis: Long = System.currentTimeMillis()) {
        val nextAllowed = prefs.getLong(KEY_NEXT_CHECK_MS, 0L)
        if (nowMillis < nextAllowed) return
        if (!checking.compareAndSet(false, true)) return
        try {
            val outcome = fetchLatest()
            val delayMs = if (outcome.succeeded) CHECK_INTERVAL_MS else FAILURE_BACKOFF_MS
            prefs.edit { putLong(KEY_NEXT_CHECK_MS, nowMillis + delayMs) }
            val update = outcome.update
            if (update != null && prefs.getString(KEY_DISMISSED_VERSION, null) != update.versionName) {
                mutableUpdate.value = update
            }
        } finally {
            checking.set(false)
        }
    }

    fun dismiss() {
        val current = mutableUpdate.value ?: return
        prefs.edit { putString(KEY_DISMISSED_VERSION, current.versionName) }
        mutableUpdate.value = null
    }

    private data class FetchOutcome(
        val succeeded: Boolean,
        val update: AvailableUpdate?,
    )

    private suspend fun fetchLatest(): FetchOutcome =
        withContext(Dispatchers.IO) {
            runCatching {
                val client =
                    httpClient()
                        .newBuilder()
                        .connectTimeout(5, TimeUnit.SECONDS)
                        .readTimeout(5, TimeUnit.SECONDS)
                        .callTimeout(8, TimeUnit.SECONDS)
                        .build()
                val request =
                    Request
                        .Builder()
                        .url(LATEST_RELEASE_API)
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "Tzanhan-Android/${BuildConfig.VERSION_NAME}")
                        .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use FetchOutcome(succeeded = false, update = null)
                    val body = response.body.string()
                    FetchOutcome(succeeded = true, update = UpdateLogic.parseReleaseJson(body, BuildConfig.VERSION_NAME))
                }
            }.onFailure {
                Log.d(TAG, "Update check skipped: ${it.javaClass.simpleName}")
            }.getOrDefault(FetchOutcome(succeeded = false, update = null))
        }

    companion object {
        private const val TAG = "TzanhanUpdate"
        private const val PREFS_NAME = "tzanhan.updates"
        private const val KEY_NEXT_CHECK_MS = "next_check_ms"
        private const val KEY_DISMISSED_VERSION = "dismissed_version"
        private const val CHECK_INTERVAL_MS = 24L * 60L * 60L * 1_000L
        private const val FAILURE_BACKOFF_MS = 60L * 60L * 1_000L
        private const val LATEST_RELEASE_API = "https://api.github.com/repos/hermon586/tzanhan/releases/latest"
    }
}
