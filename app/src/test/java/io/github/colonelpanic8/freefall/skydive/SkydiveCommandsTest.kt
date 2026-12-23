package io.github.colonelpanic8.freefall.skydive

import io.github.colonelpanic8.freefall.control.ScreenPoint
import io.github.colonelpanic8.freefall.control.ScreenPrimitives
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class SkydiveCommandsTest {
    private val display = SkydiveDisplay(640, 1152, 1080, 1920)
    private val commands = SkydiveCommands(display)

    private fun json(body: String) = Json.parseToJsonElement(body).jsonObject

    private fun textJson(text: String) = json("""{"type":"computer.text","text":"$text"}""")

    private fun parse(body: String) = commands.parse(json(body))

    private fun input(body: String) = (parse(body) as ScreenCommand.Input).command

    @Test
    fun `drag, long press, and mouse-down drags scale image pixels to Android swipes`() {
        parse("""{"type":"computer.move","x":{"absolute":160},"y":{"absolute":576}}""")
        assertEquals(
            ScreenPrimitives.swipe(ScreenPoint(270, 960), ScreenPoint(270, 960), ScreenPrimitives.LONG_PRESS_MS),
            input("""{"type":"computer.click","button":"right"}"""),
        )
        assertEquals(
            ScreenPrimitives.swipe(ScreenPoint(270, 960), ScreenPoint(810, 480), 350),
            input("""{"type":"computer.drag","to":{"x":{"relative":320},"y":{"absolute":288}}}"""),
        )
        assertEquals(ScreenPrimitives.tap(ScreenPoint(810, 480)), input("""{"type":"computer.click"}"""))

        parse("""{"type":"computer.move","x":320,"y":990}""")
        assertEquals(ScreenCommand.Move, parse("""{"type":"computer.drag"}"""))
        assertEquals(ScreenCommand.Move, parse("""{"type":"computer.move","y":210}"""))
        assertEquals(
            ScreenPrimitives.swipe(ScreenPoint(540, 1650), ScreenPoint(540, 350), 350),
            input("""{"type":"computer.release","button":"left"}"""),
        )
        parse("""{"type":"computer.move","y":990}""")
        assertEquals(ScreenCommand.Move, parse("""{"type":"computer.hold","button":"left"}"""))
        parse("""{"type":"computer.move","y":210}""")
        assertEquals(
            ScreenPrimitives.swipe(ScreenPoint(540, 1650), ScreenPoint(540, 350), 350),
            input("""{"type":"computer.release","button":"left"}"""),
        )
        parse("""{"type":"computer.drag"}""")
        commands.discardDrag()
        assertEquals(ScreenCommand.Move, parse("""{"type":"computer.release"}"""))
    }

    @Test
    fun `a negative wheel delta moves down the page with an upward swipe`() {
        parse("""{"type":"computer.move","x":320,"y":1100}""")
        assertEquals(
            ScreenPrimitives.swipe(ScreenPoint(540, 1728), ScreenPoint(540, 1248), 300),
            input("""{"type":"computer.scroll","dy":-288,"dx":0}"""),
        )
        assertEquals(
            ScreenPrimitives.swipe(ScreenPoint(540, 1248), ScreenPoint(540, 1728), 300),
            input("""{"type":"computer.scroll","dy":288,"dx":0}"""),
        )
        assertEquals(ScreenPrimitives.global(ScreenPrimitives.GLOBAL_BACK), input("""{"type":"computer.press","key":"escape"}"""))
        assertEquals(ScreenPrimitives.global(ScreenPrimitives.GLOBAL_HOME), input("""{"type":"computer.hotkey","name":"show_desktop"}"""))
        assertEquals(ScreenPrimitives.inputCommand(" + %", false), input("""{"type":"computer.text","text":" + %"}"""))
    }

    @Test
    fun `a held modifier never turns a chord into a bare key`() {
        assertEquals(ScreenCommand.Move, parse("""{"type":"computer.hold","key":"cmd"}"""))
        assertEquals(listOf("cmd"), commands.heldModifiers)
        for (chord in listOf(
            """{"type":"computer.press","key":"a"}""",
            """{"type":"computer.text","text":"a"}""",
            """{"type":"computer.click","x":100,"y":100}""",
        )) {
            assertTrue(chord, runCatching { parse(chord) }.exceptionOrNull() is IllegalArgumentException)
        }
        assertEquals(ScreenCommand.Move, parse("""{"type":"computer.release","key":"cmd"}"""))
        assertEquals(ScreenPrimitives.inputCommand("a", false), input("""{"type":"computer.press","key":"a"}"""))
        assertTrue(runCatching { parse("""{"type":"computer.hotkey","keys":["cmd","a"]}""") }.isFailure)
        assertEquals(ScreenCommand.Move, parse("""{"type":"computer.release"}"""))
    }

    @Test
    fun `ink strokes and anchored replies parse mixed point encodings and reject malformed ink`() {
        fun mark(body: String) = (parse(body) as ScreenCommand.Draw).ink as SkydiveInk.Mark

        val stroke = mark("""{"type":"computer.ink","tool":"pen2","points":["120,240",["+40","+80"],{"x":{"relative":20},"y":320}]}""")
        assertEquals(listOf(InkPoint(120f, 240f), InkPoint(160f, 320f), InkPoint(180f, 320f)), stroke.points)
        assertEquals(SkydiveInk.Clear, (parse("""{"type":"annotations.clear"}""") as ScreenCommand.Draw).ink)
        val refused = runCatching { parse("""{"type":"computer.ink","tool":"pen2","points":["+40,+80"]}""") }.exceptionOrNull()
        assertEquals("a relative point with nothing drawn before it", (refused as SkydiveRejected).reason)

        mark("""{"type":"computer.ink","tool":"pen","points":["100,200","300,200"]}""")
        assertEquals(
            listOf(InkPoint(300f, 240f)),
            mark("""{"type":"computer.ink","tool":"text1","text":"Here","points":["+0,+40"]}""").points,
        )
        assertEquals(
            SkydiveInk.Mark(listOf(InkPoint(40f, 90f)), 26f, "primary", "Tap the gear"),
            mark("""{"type":"computer.ink","tool":"text1","text":"Tap the gear","points":[40,90]}"""),
        )
        assertEquals(listOf(InkPoint(12f, 34f)), mark("""{"type":"computer.ink","tool":"text","text":"Hi","x":12,"y":34}""").points)
        assertEquals("Here", mark("""{"type":"computer.ink","text":"Here","size":"medium","points":["30,90"]}""").label)
        assertEquals("Wi-Fi", mark("""{"type":"computer.ink","tool":"callout","label":"Wi-Fi","at":{"x":5,"y":6}}""").label)
        val highlighter = mark("""{"type":"computer.ink","tool":"highlighter","size":90000,"points":[[-900,5000],[20,30]]}""")
        assertEquals(null, highlighter.label)
        assertEquals(2304f, highlighter.size)
        for ((body, reason) in listOf(
            """{"type":"computer.ink","tool":"text1","points":["1,2"]}""" to "a label without text",
            """{"type":"computer.ink","tool":"pen"}""" to "ink without points",
            """{"type":"computer.ink","tool":"pen","points":["1;2"]}""" to "a point that is not an x,y pair",
        )) {
            assertEquals(reason, (runCatching { parse(body) }.exceptionOrNull() as SkydiveRejected).reason)
        }
    }

    @Test
    fun `unplaced replies stay on screen and annotation text never becomes typing`() {
        for (body in listOf(
            """{"type":"computer.ink","tool":"text1","text":"Here","points":[]}""",
            """{"type":"computer.ink","tool":"text1","text":"Here","points":["+30,+20"]}""",
            """{"type":"computer.label","title":"Here"}""",
            """{"type":"drawing.text","text":"Here","at":"invalid"}""",
            """{"type":"annotations.text","label_text":"Here","anchor":["20","30"]}""",
        )) {
            val decoder = SkydiveCommands(display)
            val reply = (decoder.parse(json(body)) as ScreenCommand.Draw).ink as SkydiveInk.Mark
            assertEquals("Here", reply.label)
            val point = reply.points.single()
            assertTrue(point.x in 0f..640f && point.y in 0f..1152f)
        }
        assertEquals(ScreenPrimitives.inputCommand("Here", false), input("""{"type":"computer.text","text":"Here"}"""))
    }

    @Test
    fun `only hangup ends the session and malformed or off screen input is refused`() {
        assertEquals(ScreenCommand.Finished, parse("""{"type":"computer.stop"}"""))
        assertEquals(ScreenCommand.Hangup, parse("""{"type":"computer.hangup"}"""))
        for (bad in listOf(
            """{"type":"computer.click","x":320,"y":1152}""",
            """{"type":"computer.click","x":641,"y":42}""",
            """{"type":"computer.click","x":2}""",
            """{"type":"computer.click","button":false}""",
            """{"type":"computer.press","key":"a","modifiers":["ctrl"]}""",
            """{"type":"computer.move","x":{"relative":15,"absolute":33}}""",
        )) {
            assertTrue(bad, runCatching { parse(bad) }.isFailure)
        }
    }

    @Test
    fun `local @ff zoom, apps, and notifications gestures map to safe pinch and global actions`() {
        val pinchCommands = SkydiveCommands(display, supportsPinch = true)

        fun parsePinch(text: String) = pinchCommands.parse(textJson(text)) as ScreenCommand.Input

        val zoomIn = parsePinch("@ff zoom in")
        assertEquals("pinch", zoomIn.command.method)
        assertEquals("pinch", zoomIn.kind)
        val inVisual = zoomIn.visual as InputVisual.Pinch
        assertTrue(inVisual.zoomIn)
        val inStartSpan = hypot((inVisual.startB.x - inVisual.startA.x).toDouble(), (inVisual.startB.y - inVisual.startA.y).toDouble())
        val inEndSpan = hypot((inVisual.endB.x - inVisual.endA.x).toDouble(), (inVisual.endB.y - inVisual.endA.y).toDouble())
        assertTrue("zoom in should spread fingers apart", inEndSpan > inStartSpan * 3.0)
        assertEquals(540, (inVisual.startA.x + inVisual.startB.x) / 2)
        assertEquals(960, (inVisual.startA.y + inVisual.startB.y) / 2)

        val zoomOut = parsePinch("@ff zoom out 160,288 large")
        val outVisual = zoomOut.visual as InputVisual.Pinch
        assertFalse(outVisual.zoomIn)
        assertEquals(160, pinchCommands.x)
        assertEquals(288, pinchCommands.y)
        val outStartSpan = hypot((outVisual.startB.x - outVisual.startA.x).toDouble(), (outVisual.startB.y - outVisual.startA.y).toDouble())
        val outEndSpan = hypot((outVisual.endB.x - outVisual.endA.x).toDouble(), (outVisual.endB.y - outVisual.endA.y).toDouble())
        assertTrue("zoom out should bring fingers together", outStartSpan > outEndSpan * 4.0)
        assertEquals(
            400,
            zoomOut.command.params
                .getValue("duration")
                .jsonPrimitive.int,
        )
        for (point in listOf(outVisual.startA, outVisual.endA, outVisual.startB, outVisual.endB)) {
            assertTrue("x=${point.x} stays inside safe margin", point.x in 65..1015)
            assertTrue("y=${point.y} stays inside safe margin", point.y in 115..1805)
        }

        val edgeZoom = parsePinch("@ff zoom in 40 576 small")
        val edgeVisual = edgeZoom.visual as InputVisual.Pinch
        assertEquals(
            300,
            edgeZoom.command.params
                .getValue("duration")
                .jsonPrimitive.int,
        )
        for (point in listOf(edgeVisual.startA, edgeVisual.endA, edgeVisual.startB, edgeVisual.endB)) {
            assertTrue("x=${point.x} stays inside safe margin", point.x in 65..1015)
            assertTrue("y=${point.y} stays inside safe margin", point.y in 115..1805)
        }

        val virtualCommands = SkydiveCommands(SkydiveDisplay(576, 1280, 720, 1600), supportsPinch = true)
        val appsJson = textJson("@ff apps")
        assertTrue(virtualCommands.isLocalGesture(appsJson))
        assertEquals(
            ScreenPrimitives.global(ScreenPrimitives.GLOBAL_HOME),
            (virtualCommands.parse(appsJson) as ScreenCommand.Input).command,
        )

        val notifJson = textJson("@ff notifications")
        assertTrue(pinchCommands.isLocalGesture(notifJson))
        val notif = pinchCommands.parse(notifJson) as ScreenCommand.Input
        assertEquals(ScreenPrimitives.global(ScreenPrimitives.GLOBAL_NOTIFICATIONS), notif.command)
        assertEquals("notifications", notif.kind)
    }

    @Test
    fun `malformed @ff requests fail locally without typing while normal text still types`() {
        val pinchCommands = SkydiveCommands(display, supportsPinch = true)
        for (bad in listOf(
            "@ff",
            "@ff unknown",
            "@ff zoom",
            "@ff zoom in 100",
            "@ff zoom in 999,500",
            "@ff zoom in 100,200 extra",
            "@ff zoom in small large",
        )) {
            val payload = textJson(bad)
            assertTrue(bad, pinchCommands.isLocalGesture(payload))
            assertTrue(bad, runCatching { pinchCommands.parse(payload) }.exceptionOrNull() is SkydiveRejected)
        }
        val handle = textJson("@ffuser")
        assertFalse(pinchCommands.isLocalGesture(handle))
        assertEquals(ScreenPrimitives.inputCommand("@ffuser", false), (pinchCommands.parse(handle) as ScreenCommand.Input).command)

        // When pinch is disabled (e.g. Portal route), @ff is not intercepted.
        val literal = textJson("@ff zoom in")
        assertFalse(commands.isLocalGesture(literal))
        assertEquals(ScreenPrimitives.inputCommand("@ff zoom in", false), (commands.parse(literal) as ScreenCommand.Input).command)
    }

    @Test
    fun `local @ff display switches, app launches, superpowers, and memory commands parse cleanly`() {
        val pinchCommands = SkydiveCommands(display, supportsPinch = true)

        fun parseText(text: String): ScreenCommand {
            val payload = textJson(text)
            assertFalse(text, pinchCommands.isLocalGesture(payload))
            return pinchCommands.parse(payload)
        }

        assertEquals(
            ScreenCommand.SwitchDisplay(background = true, task = "שלח הודעה לדני בווצאפ"),
            parseText("@ff background שלח הודעה לדני בווצאפ"),
        )
        assertEquals(ScreenCommand.SwitchDisplay(background = false, task = ""), parseText("@ff screen"))
        assertEquals(ScreenCommand.SwitchDisplay(background = true, task = "Open WhatsApp"), parseText("@ff virtual Open WhatsApp"))

        assertEquals(ScreenCommand.OpenApp("ווצאפ"), parseText("@ff open ווצאפ"))
        assertEquals(ScreenCommand.OpenApp("Waze"), parseText("@ff launch Waze"))
        assertTrue(runCatching { pinchCommands.parse(textJson("@ff open")) }.exceptionOrNull() is SkydiveRejected)

        assertEquals(ScreenCommand.LocalAction(LocalPhoneAction.Navigate("עזריאלי תל אביב")), parseText("@ff navigate עזריאלי תל אביב"))
        assertEquals(ScreenCommand.LocalAction(LocalPhoneAction.WhatsApp("דני", "יוצא עכשיו")), parseText("@ff whatsapp דני | יוצא עכשיו"))
        assertEquals(ScreenCommand.LocalAction(LocalPhoneAction.Call("אמא")), parseText("@ff call אמא"))
        assertEquals(ScreenCommand.LocalAction(LocalPhoneAction.Timer(600, "פסטה")), parseText("@ff timer 10 פסטה"))
        assertEquals(ScreenCommand.LocalAction(LocalPhoneAction.Timer(45, "")), parseText("@ff timer 45s"))
        assertEquals(ScreenCommand.LocalAction(LocalPhoneAction.Alarm(7, 30, "עבודה")), parseText("@ff alarm 07:30 עבודה"))
        assertEquals(ScreenCommand.LocalAction(LocalPhoneAction.Torch(true)), parseText("@ff torch on"))
        assertEquals(ScreenCommand.LocalAction(LocalPhoneAction.Volume("up")), parseText("@ff volume up"))
        assertEquals(
            ScreenCommand.LocalAction(LocalPhoneAction.Remember("חניה", "קומה -2 B14")),
            parseText("@ff remember חניה = קומה -2 B14"),
        )
        assertEquals(ScreenCommand.LocalAction(LocalPhoneAction.Forget("חניה")), parseText("@ff forget חניה"))

        // Portal route (supportsPinch=false) with background switching intercepts @ff without typing literally.
        val portalCommands = SkydiveCommands(display, supportsPinch = false, supportsBackgroundSwitch = true)
        assertEquals(
            ScreenCommand.SwitchDisplay(background = true, task = "check"),
            portalCommands.parse(textJson("@ff background check")),
        )
        assertTrue(runCatching { portalCommands.parse(textJson("@ff zoom in")) }.exceptionOrNull() is SkydiveRejected)
    }

    @Test
    fun `confirm requests use upstream title, detail, and cancel target fallbacks`() {
        assertEquals(
            ScreenCommand.Confirm(ActionConfirmation("Pay now?", "Card ending 42\nTotal 20")),
            parse("""{"type":"computer.confirm","title":" Pay   now? ","description":"Card  ending 42\n\n Total 20"}"""),
        )
        assertEquals(
            ScreenCommand.Confirm(ActionConfirmation("Submit order?", null)),
            parse("""{"type":"computer.confirm","message":"Submit order?"}"""),
        )
        assertTrue(runCatching { parse("""{"type":"computer.confirm","title":" "}""") }.exceptionOrNull() is SkydiveRejected)
        assertEquals(ScreenCommand.ConfirmCancel(null), parse("""{"type":"computer.confirm.cancel"}"""))
        assertEquals(ScreenCommand.ConfirmCancel("c1"), parse("""{"type":"computer.confirm.cancel","confirm_id":" c1 "}"""))
        assertEquals(
            ScreenCommand.ConfirmCancel(null),
            parse("""{"type":"computer.confirm.cancel","target_command_id":" ","confirm_id":"c1"}"""),
        )
    }
}
