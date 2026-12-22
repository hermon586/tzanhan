package io.github.colonelpanic8.freefall.skydive

import io.github.colonelpanic8.freefall.auth.ChatGptTokenSource
import io.github.colonelpanic8.freefall.auth.ChatGptTokens
import io.github.colonelpanic8.freefall.auth.SubscriptionAccess
import io.github.colonelpanic8.freefall.auth.obj
import io.github.colonelpanic8.freefall.auth.str
import io.github.colonelpanic8.freefall.notifications.FreefallNotificationListener
import io.github.colonelpanic8.freefall.notifications.NotificationItem
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkydiveSignalingTest {
    private val stubAccess = SubscriptionAccess { error("No network") }
    private val phoneDisplay = SkydiveDisplay(640, 1152, 1080, 1920)
    private val virtualDisplaySize = SkydiveDisplay(720, 1600, 720, 1600)

    private fun sessionPayload(
        replies: SkydiveSignaling.Replies = SkydiveSignaling.Replies.OVERLAY,
        virtualDisplay: Boolean = false,
        ttsReplies: Boolean = false,
        supportsPinch: Boolean = false,
        supportsBackgroundSwitch: Boolean = false,
        customInstructions: String? = null,
        notificationsSummary: () -> String? = { null },
        memorySummary: () -> String? = { null },
        continuationNote: String? = null,
        display: SkydiveDisplay = if (virtualDisplay) virtualDisplaySize else phoneDisplay,
    ): JsonObject =
        SkydiveSignaling(
            access = stubAccess,
            effort = "low",
            replies = replies,
            virtualDisplay = virtualDisplay,
            ttsReplies = ttsReplies,
            supportsBackgroundSwitch = supportsBackgroundSwitch,
            customInstructions = customInstructions,
            notificationsSummary = notificationsSummary,
            memorySummary = memorySummary,
            continuationNote = continuationNote,
        ).payload("offer", "", display, supportsPinch = supportsPinch).getValue("session").jsonObject

    @Test
    fun `overlay, in-app, and pinch routes advertise matching drawing and command contracts`() {
        val overlay = sessionPayload(replies = SkydiveSignaling.Replies.OVERLAY)
        assertFalse("input" in overlay)
        assertEquals(
            """["ink","annotations.clear"]""",
            overlay
                .obj("computer")
                ?.obj("drawing")
                ?.get("supported")
                .toString(),
        )
        assertTrue(overlay.str("context").orEmpty().contains("text1"))

        val inApp = sessionPayload(replies = SkydiveSignaling.Replies.IN_APP)
        assertTrue(
            inApp
                .obj("computer")
                ?.obj("drawing")
                ?.get("supported")
                .toString()
                .contains("\"ink\""),
        )
        val inAppContext = inApp.str("context").orEmpty()
        assertTrue(inAppContext.contains(SkydivePrompts.LIVE_IN_APP))
        assertFalse(inAppContext.contains("@ff zoom in"))
        assertFalse(inAppContext.contains(SkydivePrompts.LIVE_VIRTUAL_DISPLAY))

        val pinchContext = sessionPayload(replies = SkydiveSignaling.Replies.OVERLAY, supportsPinch = true).str("context").orEmpty()
        assertTrue(pinchContext.contains("@ff zoom in"))
        assertTrue(pinchContext.contains("@ff zoom out"))
        assertTrue(pinchContext.contains("Use computer.text only for typing into an app or sending a @ff command."))
        assertFalse(pinchContext.contains("Use computer.text only for typing into an app."))
    }

    @Test
    fun `virtual display, tts, and display-switching prompts match route capabilities`() {
        val virtualOnly =
            sessionPayload(
                replies = SkydiveSignaling.Replies.IN_APP,
                virtualDisplay = true,
                supportsPinch = true,
            ).str("context").orEmpty()
        assertTrue(virtualOnly.contains(SkydivePrompts.LIVE_VIRTUAL_DISPLAY))
        assertTrue(virtualOnly.contains("@ff apps"))
        assertFalse(virtualOnly.contains("Swipe up on the launcher"))
        assertTrue(virtualOnly.contains(SkydivePrompts.LIVE_IN_APP.substringBefore("Use computer.text")))
        assertFalse(virtualOnly.contains(SkydivePrompts.LIVE_TTS_REPLIES))

        val ttsContext =
            sessionPayload(
                replies = SkydiveSignaling.Replies.IN_APP,
                virtualDisplay = true,
                ttsReplies = true,
                supportsPinch = true,
                supportsBackgroundSwitch = true,
            ).str("context").orEmpty()
        assertTrue(ttsContext.contains(SkydivePrompts.LIVE_VIRTUAL_DISPLAY))
        assertTrue(ttsContext.contains(SkydivePrompts.LIVE_TTS_REPLIES))
        assertFalse(ttsContext.contains("cannot hear you"))
        assertTrue(ttsContext.contains(SkydivePrompts.LIVE_SWITCH_TO_SCREEN))
        assertFalse(ttsContext.contains(SkydivePrompts.LIVE_SWITCH_TO_BACKGROUND))

        val mainSwitchContext =
            sessionPayload(
                replies = SkydiveSignaling.Replies.OVERLAY,
                virtualDisplay = false,
                supportsPinch = true,
                supportsBackgroundSwitch = true,
            ).str("context").orEmpty()
        assertTrue(mainSwitchContext.contains(SkydivePrompts.LIVE_SWITCH_TO_BACKGROUND))
        assertFalse(mainSwitchContext.contains(SkydivePrompts.LIVE_SWITCH_TO_SCREEN))
    }

    @Test
    fun `context embeds notification summary, memory, custom instructions, and continuation notes`() {
        val now = 10_000_000L
        val summary =
            FreefallNotificationListener.formatPromptSummary(
                items =
                    listOf(
                        NotificationItem("k1", "com.msg", "Messages", "Mom", "Dinner at 7?", now - 120_000L, true, false, emptyList()),
                        NotificationItem("k2", "com.music", "Music", "Now Playing", "Track", now - 60_000L, false, true, emptyList()),
                    ),
                nowMillis = now,
            )
        assertTrue(summary.orEmpty().contains("Messages (2m ago): Mom - Dinner at 7?"))
        assertFalse(summary.orEmpty().contains("Now Playing"))

        val virtualWithNotifications =
            sessionPayload(
                replies = SkydiveSignaling.Replies.IN_APP,
                virtualDisplay = true,
                ttsReplies = true,
                supportsPinch = true,
                notificationsSummary = { summary },
            ).str("context").orEmpty()
        assertTrue(virtualWithNotifications.contains("Dinner at 7?"))
        assertTrue(virtualWithNotifications.contains("@ff notifications"))

        val customSession =
            sessionPayload(
                supportsPinch = true,
                customInstructions = "תמיד תשאל אישור לפני שליחת הודעה בווצאפ.",
                memorySummary = { "Saved personal memory:\n- חניה = B14" },
                continuationNote = "continue WhatsApp reply",
            )
        assertFalse("input" in customSession)
        val customContext = customSession.str("context").orEmpty()
        assertTrue(customContext.contains(SkydivePrompts.LIVE_OPEN_APP))
        assertTrue(customContext.contains(SkydivePrompts.LIVE_SUPERPOWERS))
        assertTrue(customContext.contains(SkydivePrompts.LIVE_LANGUAGE_AND_MESSAGING))
        assertTrue(customContext.contains("- חניה = B14"))
        assertTrue(customContext.contains("תמיד תשאל אישור לפני שליחת הודעה בווצאפ."))
        assertTrue(customContext.contains("continue WhatsApp reply"))
    }

    @Test
    fun `only the current goal and screen contract are signaled with fresh subscription credentials`() =
        runTest {
            var generation = 0
            val tokens = ChatGptTokenSource { ChatGptTokens("id", "access-${++generation}", "refresh", "account", null, null, 0) }
            val bodies = mutableListOf<String>()
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        val request = chain.request()
                        assertEquals("https://chatgpt.com/realtime/sd", request.url.toString())
                        assertEquals("Bearer access-${bodies.size + 1}", request.header("Authorization"))
                        assertEquals("account", request.header("chatgpt-account-id"))
                        assertTrue(request.header("User-Agent").orEmpty().contains("SkydiveEvents/1"))
                        bodies += Buffer().also { request.body!!.writeTo(it) }.readUtf8()
                        val response =
                            Response
                                .Builder()
                                .request(request)
                                .protocol(Protocol.HTTP_1_1)
                                .message("answer")
                        if (bodies.size == 1) {
                            response.code(200).body("""{"transport":{"sdp":"answer"}}""".toResponseBody()).build()
                        } else {
                            response.code(403).body("secret in upstream error".toResponseBody()).build()
                        }
                    }.build()
            val signaling = SkydiveSignaling(SubscriptionAccess(tokens), "low", client)
            assertEquals("answer", signaling.answer("offer", "Open Clock", phoneDisplay, supportsPinch = false))
            val problem = runCatching { signaling.answer("another", "Stop", phoneDisplay, supportsPinch = false) }.exceptionOrNull()
            assertTrue(problem is SkydiveFailure && problem.message.orEmpty().contains("403"))
            assertFalse(problem.toString().contains("secret"))
            assertEquals(2, bodies.size)
            val request = Json.parseToJsonElement(bodies.first()).jsonObject
            val session = request.getValue("session").jsonObject
            assertEquals(setOf("type", "computer", "context", "input"), session.keys)
            assertEquals("skydive", session.str("type"))
            assertTrue(session.str("context").orEmpty().contains("640 by 1152"))
            val message =
                session
                    .getValue("input")
                    .jsonArray
                    .single()
                    .jsonObject
            assertEquals("user", message.str("role"))
            assertEquals(
                "Open Clock",
                message
                    .getValue("content")
                    .jsonArray
                    .single()
                    .jsonObject
                    .str("text"),
            )
            assertEquals("low", session.obj("computer")?.str("reasoning_effort"))
            assertEquals("[\"hangup\"]", session.obj("computer")?.get("command_extensions").toString())
            assertEquals(
                "true",
                session
                    .obj("computer")
                    ?.obj("timing")
                    ?.get("client_action_freshness")
                    ?.jsonPrimitive
                    ?.content,
            )
            assertEquals("offer", request.obj("transport")?.str("sdp"))
            assertEquals("0", request.obj("transport")?.get("dcid").toString())
            assertFalse(bodies.last().contains("Open Clock"))
        }
}
