package io.github.colonelpanic8.freefall.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.floor

/** One allowance window. A trial can have its own allowance, separate from ordinary usage. */
data class SkydiveUsageWindow(
    val usedPercent: Int,
    val kind: Kind,
    /** Unix time in seconds, when the server reports it. */
    val resetAtSeconds: Long?,
) {
    enum class Kind { TRIAL, FIVE_HOURS, WEEKLY, PRIMARY, SECONDARY }
}

data class SkydiveUsage(
    val windows: List<SkydiveUsageWindow>,
    val limitReached: Boolean,
) {
    val exhausted: Boolean get() = limitReached || windows.any { it.usedPercent >= 100 }
    val nearLimit: Boolean get() = !exhausted && windows.any { it.usedPercent >= NEAR_LIMIT_PERCENT }

    companion object {
        const val NEAR_LIMIT_PERCENT = 80
    }
}

/** Carries no response body or auth error text, which could identify the account. */
enum class SkydiveUsageFailure { SIGN_IN, RATE_LIMITED, NETWORK, REQUEST, NOT_REPORTED }

sealed interface SkydiveUsageResult {
    data class Reported(
        val usage: SkydiveUsage,
    ) : SkydiveUsageResult

    data class Failed(
        val failure: SkydiveUsageFailure,
    ) : SkydiveUsageResult
}

/** Reads the Skydive allowance for the signed-in account. Nothing is cached, stored, or logged. */
class SkydiveUsageClient(
    private val access: SubscriptionAccess,
    client: OkHttpClient = OkHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val http =
        client
            .newBuilder()
            .cache(null)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()

    suspend fun fetch(): SkydiveUsageResult =
        withContext(ioDispatcher) {
            val authorized =
                try {
                    // Resolving credentials may rotate the refresh token; let it save even if the caller leaves.
                    withContext(NonCancellable) { access.authorize(Request.Builder().url(USAGE_URL)) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: IOException) {
                    return@withContext SkydiveUsageResult.Failed(SkydiveUsageFailure.NETWORK)
                } catch (_: Exception) {
                    return@withContext SkydiveUsageResult.Failed(SkydiveUsageFailure.SIGN_IN)
                }
            currentCoroutineContext().ensureActive()
            val request =
                authorized
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-store")
                    .get()
                    .build()
            try {
                http.newCall(request).awaitResponse<SkydiveUsageResult> { response ->
                    usageFailureFor(response.code)?.let { return@awaitResponse SkydiveUsageResult.Failed(it) }
                    val text = response.body.string()
                    val data =
                        runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
                            ?: return@awaitResponse SkydiveUsageResult.Failed(SkydiveUsageFailure.REQUEST)
                    parseSkydiveUsage(data)?.let { SkydiveUsageResult.Reported(it) }
                        ?: SkydiveUsageResult.Failed(SkydiveUsageFailure.NOT_REPORTED)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: IOException) {
                SkydiveUsageResult.Failed(SkydiveUsageFailure.NETWORK)
            } catch (_: Exception) {
                SkydiveUsageResult.Failed(SkydiveUsageFailure.REQUEST)
            }
        }

    private companion object {
        const val USAGE_URL = "https://chatgpt.com/backend-api/wham/usage?source=skydive"
    }
}

internal fun usageFailureFor(status: Int): SkydiveUsageFailure? =
    when (status) {
        in 200..299 -> null
        401, 403 -> SkydiveUsageFailure.SIGN_IN
        429 -> SkydiveUsageFailure.RATE_LIMITED
        else -> SkydiveUsageFailure.REQUEST
    }

/** A Skydive allowance takes precedence over shared usage and never borrows its numbers. */
internal fun parseSkydiveUsage(data: JsonObject): SkydiveUsage? {
    val skydive = data["skydive_rate_limit"]
    val limits = (if (skydive != null && skydive != JsonNull) skydive else data["rate_limit"]) as? JsonObject ?: return null
    val windows =
        listOf(
            "primary_window" to SkydiveUsageWindow.Kind.PRIMARY,
            "secondary_window" to SkydiveUsageWindow.Kind.SECONDARY,
        ).mapNotNull { (key, slot) -> (limits[key] as? JsonObject)?.let { usageWindow(it, slot) } }
    val reached = limits.flag("limit_reached") == true
    return if (reached || windows.isNotEmpty()) SkydiveUsage(windows, reached) else null
}

private fun usageWindow(
    data: JsonObject,
    slot: SkydiveUsageWindow.Kind,
): SkydiveUsageWindow? {
    val used = data.literal("used_percent")?.doubleOrNull?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
    val kind =
        when {
            data.flag("is_trial") == true -> SkydiveUsageWindow.Kind.TRIAL
            data.literal("limit_window_seconds")?.longOrNull == 18_000L -> SkydiveUsageWindow.Kind.FIVE_HOURS
            data.literal("limit_window_seconds")?.longOrNull == 604_800L -> SkydiveUsageWindow.Kind.WEEKLY
            else -> slot
        }
    return SkydiveUsageWindow(
        usedPercent = floor(used.coerceAtMost(100.0)).toInt(),
        kind = kind,
        resetAtSeconds = data.literal("reset_at")?.longOrNull?.takeIf { it >= 0 },
    )
}

private fun JsonObject.literal(key: String): JsonPrimitive? = (this[key] as? JsonPrimitive)?.takeUnless { it.isString || it == JsonNull }

private fun JsonObject.flag(key: String): Boolean? = literal(key)?.booleanOrNull
