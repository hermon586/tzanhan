package io.github.colonelpanic8.freefall.auth

import io.github.colonelpanic8.freefall.skydive.signalingFailure
import io.github.colonelpanic8.freefall.ui.hebrewStatusText
import io.github.colonelpanic8.freefall.ui.resetInHebrew
import io.github.colonelpanic8.freefall.ui.usageFailureHebrew
import io.github.colonelpanic8.freefall.ui.usageWarningHebrew
import io.github.colonelpanic8.freefall.ui.usageWindowHebrew
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class SkydiveUsageTest {
    private fun parse(json: String) = parseSkydiveUsage(Json.parseToJsonElement(json).jsonObject)

    private val tokens = ChatGptTokens("id", "access", "refresh", "account", null, null, 0)

    private fun client(
        code: Int,
        body: String,
        seen: MutableList<okhttp3.Request> = mutableListOf(),
        source: ChatGptTokenSource = ChatGptTokenSource { tokens },
    ) = SkydiveUsageClient(
        SubscriptionAccess(source),
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                seen += chain.request()
                Response
                    .Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .message("usage")
                    .code(code)
                    .body(body.toResponseBody())
                    .build()
            }.build(),
    )

    @Test
    fun `skydive allowance takes precedence over shared usage and never borrows it`() {
        val usage =
            parse(
                """{"rate_limit":{"primary_window":{"used_percent":91},"limit_reached":true},
                "skydive_rate_limit":{"primary_window":{"used_percent":0,"is_trial":true},
                "secondary_window":{"used_percent":73.9,"limit_window_seconds":604800}}}""",
            )!!
        assertEquals(
            listOf(
                SkydiveUsageWindow(0, SkydiveUsageWindow.Kind.TRIAL, null),
                SkydiveUsageWindow(73, SkydiveUsageWindow.Kind.WEEKLY, null),
            ),
            usage.windows,
        )
        assertFalse(usage.limitReached)
        assertNull(parse("""{"rate_limit":{"primary_window":{"used_percent":91}},"skydive_rate_limit":{}}"""))
        assertEquals(
            SkydiveUsageWindow.Kind.FIVE_HOURS,
            parse("""{"skydive_rate_limit":null,"rate_limit":{"primary_window":{"used_percent":5,"limit_window_seconds":18000}}}""")!!
                .windows
                .single()
                .kind,
        )
    }

    @Test
    fun `missing readings are not zero and overage is exhausted`() {
        for (invalid in listOf("null", "\"12\"", "-1", "true")) {
            assertNull(parse("""{"rate_limit":{"primary_window":{"used_percent":$invalid}}}"""))
        }
        assertEquals(99, parse("""{"rate_limit":{"primary_window":{"used_percent":99.9}}}""")!!.windows[0].usedPercent)
        val over = parse("""{"rate_limit":{"primary_window":{"used_percent":103,"reset_at":1800000000}}}""")!!
        assertEquals(100, over.windows[0].usedPercent)
        assertEquals(1_800_000_000L, over.windows[0].resetAtSeconds)
        assertTrue(over.exhausted)
        val reached = parse("""{"rate_limit":{"limit_reached":true}}""")!!
        assertTrue(reached.windows.isEmpty() && reached.exhausted)
        assertNull(parse("""{"rate_limit":{"primary_window":{"used_percent":4,"reset_at":"soon"}}}""")!!.windows[0].resetAtSeconds)
    }

    @Test
    fun `http failures distinguish sign-in and throttling`() {
        for ((status, failure) in listOf(
            200 to null,
            401 to SkydiveUsageFailure.SIGN_IN,
            403 to SkydiveUsageFailure.SIGN_IN,
            429 to SkydiveUsageFailure.RATE_LIMITED,
            302 to SkydiveUsageFailure.REQUEST,
            503 to SkydiveUsageFailure.REQUEST,
        )) {
            assertEquals(failure, usageFailureFor(status))
        }
    }

    @Test
    fun `fetch sends subscription credentials and reports only parsed usage`() =
        runTest {
            val seen = mutableListOf<okhttp3.Request>()
            val result = client(200, """{"rate_limit":{"primary_window":{"used_percent":42}}}""", seen).fetch()
            assertEquals(
                SkydiveUsageResult.Reported(SkydiveUsage(listOf(SkydiveUsageWindow(42, SkydiveUsageWindow.Kind.PRIMARY, null)), false)),
                result,
            )
            val request = seen.single()
            assertEquals("https://chatgpt.com/backend-api/wham/usage?source=skydive", request.url.toString())
            assertEquals("GET", request.method)
            assertEquals("Bearer access", request.header("Authorization"))
            assertEquals("account", request.header("chatgpt-account-id"))
            assertEquals("no-store", request.header("Cache-Control"))

            assertEquals(SkydiveUsageResult.Failed(SkydiveUsageFailure.RATE_LIMITED), client(429, "account@example.com").fetch())
            assertEquals(SkydiveUsageResult.Failed(SkydiveUsageFailure.NOT_REPORTED), client(200, """{"rate_limit":{}}""").fetch())
            assertEquals(SkydiveUsageResult.Failed(SkydiveUsageFailure.REQUEST), client(200, "not json").fetch())
        }

    @Test
    fun `credential problems never reach the network`() =
        runTest {
            val seen = mutableListOf<okhttp3.Request>()
            val signedOut = ChatGptTokenSource { error("Sign in with ChatGPT to use Freefall.") }
            val offline = ChatGptTokenSource { throw IOException("offline") }
            assertEquals(SkydiveUsageResult.Failed(SkydiveUsageFailure.SIGN_IN), client(200, "{}", seen, signedOut).fetch())
            assertEquals(SkydiveUsageResult.Failed(SkydiveUsageFailure.NETWORK), client(200, "{}", seen, offline).fetch())
            assertTrue(seen.isEmpty())
        }

    @Test
    fun `leaving settings lets a token refresh save but skips the request`() =
        runTest {
            var saved = false
            val requests = AtomicInteger()
            val refreshing =
                ChatGptTokenSource {
                    delay(2_000)
                    saved = true
                    tokens
                }
            val usage =
                SkydiveUsageClient(
                    SubscriptionAccess(refreshing),
                    OkHttpClient
                        .Builder()
                        .addInterceptor {
                            requests.incrementAndGet()
                            error("no request after cancel")
                        }.build(),
                    ioDispatcher = StandardTestDispatcher(testScheduler),
                )
            val job = launch { usage.fetch() }
            runCurrent()
            job.cancel()
            advanceUntilIdle()
            assertTrue(saved)
            assertTrue(job.isCancelled)
            assertEquals(0, requests.get())
        }

    @Test
    fun `hebrew usage is compact, rounds resets up, and warns only from reported limits`() {
        val now = 1_000_000_000_000L
        assertEquals(
            "שבועי: 73% נוצלו · מתאפס בעוד יומיים",
            usageWindowHebrew(SkydiveUsageWindow(73, SkydiveUsageWindow.Kind.WEEKLY, now / 1000 + 2 * 86_400), now),
        )
        assertEquals("5 שעות: 4% נוצלו", usageWindowHebrew(SkydiveUsageWindow(4, SkydiveUsageWindow.Kind.FIVE_HOURS, null), now))
        assertEquals("מתאפס בעוד דקה", resetInHebrew(1))
        assertEquals("מתאפס בעוד 59 דקות", resetInHebrew(59 * 60_000L))
        assertEquals("מתאפס בעוד שעה", resetInHebrew(60 * 60_000L))
        assertEquals("מתאפס בעוד שעתיים", resetInHebrew(61 * 60_000L))
        assertEquals("מתאפס בעוד 5 ימים", resetInHebrew(5 * 86_400_000L))
        assertEquals("מתאפס בקרוב", resetInHebrew(0))

        fun usage(
            used: Int,
            reached: Boolean = false,
        ) = SkydiveUsage(listOf(SkydiveUsageWindow(used, SkydiveUsageWindow.Kind.PRIMARY, null)), reached)
        assertNull(usageWarningHebrew(usage(79)))
        assertEquals("השימוש ב-Skydive קרוב למגבלה.", usageWarningHebrew(usage(80)))
        assertTrue(usageWarningHebrew(usage(100))!!.startsWith("הגעת למגבלת השימוש"))
        assertTrue(usageWarningHebrew(usage(3, reached = true))!!.startsWith("הגעת למגבלת השימוש"))
        for (failure in SkydiveUsageFailure.entries) {
            assertTrue(usageFailureHebrew(failure).any { it in 'א'..'ת' })
        }
    }

    @Test
    fun `skydive failures are hebrew, keep the status code, and do not overclaim`() {
        for (code in listOf(401, 403, 429, 302, 503)) {
            val message = signalingFailure(code)
            assertTrue(message, message.contains("HTTP $code") && message.any { it in 'א'..'ת' })
        }
        assertTrue(signalingFailure(403).contains("ייתכן"))
        assertTrue(signalingFailure(429).contains("ייתכן"))
        assertEquals("Skydive סגר את הסשן בגלל שגיאה (server_error).", hebrewStatusText("Skydive closed the session (server_error)."))
        assertEquals("Skydive סגר את הסשן.", hebrewStatusText("Skydive closed the session (done) after 3 inputs."))
        assertEquals("Skydive דיווח על שגיאה בסשן.", hebrewStatusText("Skydive reported a session error."))
        assertEquals(
            "התחברות ל-Skydive: הזמן הקצוב הסתיים. בדוק את החיבור ונסה שוב.",
            hebrewStatusText("Connecting to Skydive timed out. Check the connection and try again."),
        )
        for (raw in listOf(
            "Skydive disconnected before reporting a result.",
            "Skydive sent an invalid command batch.",
            "Skydive sent 5 inputs in a row that this phone cannot perform.",
            "The Skydive message exceeded its 64 KiB protocol limit.",
            "Freefall needs an H.264 screen encoder. WebRTC found none on this phone.",
            "The network changed before signaling.",
        )) {
            assertTrue(raw, hebrewStatusText(raw).any { it in 'א'..'ת' })
        }
    }
}
