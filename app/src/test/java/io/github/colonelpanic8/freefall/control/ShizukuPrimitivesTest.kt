package io.github.colonelpanic8.freefall.control

import android.content.ClipData
import android.view.KeyEvent
import android.view.MotionEvent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ShizukuPrimitivesTest {
    private class FakeInjector(
        var insertResult: Boolean = true,
        var replaceResult: Boolean = true,
    ) : ShizukuPrimitives.InputInjector {
        val inserted = mutableListOf<String>()
        val replaced = mutableListOf<String>()
        val keys = mutableListOf<KeyEvent>()

        override fun injectMotion(event: MotionEvent): Boolean = true

        override fun injectKey(event: KeyEvent): Boolean {
            keys += event
            return true
        }

        override fun performGlobal(action: Int): Boolean = true

        override fun replaceFocusedText(text: String): Boolean {
            replaced += text
            return replaceResult
        }

        override fun insertText(text: String): Boolean {
            inserted += text
            return insertResult
        }
    }

    @Test
    fun `spliceText handles empty, append, middle insert, selection replacement, and invalid bounds`() {
        assertEquals(ShizukuPrimitives.SplicedText("שלום", 4), ShizukuPrimitives.spliceText("", -1, -1, "שלום"))
        assertEquals(
            ShizukuPrimitives.SplicedText("שלום עולם", 9),
            ShizukuPrimitives.spliceText("שלום", -1, -1, " עולם"),
        )
        assertEquals(
            ShizukuPrimitives.SplicedText("שלום רב עולם", 7),
            ShizukuPrimitives.spliceText("שלום עולם", 4, 4, " רב"),
        )
        assertEquals(
            ShizukuPrimitives.SplicedText("היי עולם", 3),
            ShizukuPrimitives.spliceText("שלום עולם", 0, 4, "היי"),
        )
        assertEquals(
            ShizukuPrimitives.SplicedText("היי עולם", 3),
            ShizukuPrimitives.spliceText("שלום עולם", 4, 0, "היי"),
        )
        assertEquals(
            ShizukuPrimitives.SplicedText("שלום 😊", 7),
            ShizukuPrimitives.spliceText("שלום", 99, 99, " 😊"),
        )
    }

    @Test
    fun `keyboard input falls back to insertText for Hebrew and Unicode text`() {
        val injector = FakeInjector()
        val text = "שלום מה נשמע? 😊"
        val params =
            buildJsonObject {
                put("base64_text", Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8)))
                put("clear", false)
            }

        ShizukuPrimitives.run(injector, "keyboard/input", params, keyEvents = { null })

        assertEquals(listOf(text), injector.inserted)
        assertTrue(injector.replaced.isEmpty())
    }

    @Test
    fun `keyboard input with clear uses replaceFocusedText`() {
        val injector = FakeInjector()
        val text = "הודעה חדשה"
        val params =
            buildJsonObject {
                put("base64_text", Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8)))
                put("clear", true)
            }

        ShizukuPrimitives.run(injector, "keyboard/input", params, keyEvents = { null })

        assertEquals(listOf(text), injector.replaced)
        assertTrue(injector.inserted.isEmpty())
    }

    @Test
    fun `keyboard input reports non-recoverable failure when insertText refuses Unicode text`() {
        val injector = FakeInjector(insertResult = false)
        val params =
            buildJsonObject {
                put("base64_text", Base64.getEncoder().encodeToString("עברית".toByteArray(Charsets.UTF_8)))
                put("clear", false)
            }

        val failure =
            runCatching {
                ShizukuPrimitives.run(injector, "keyboard/input", params, keyEvents = { null })
            }.exceptionOrNull() as ShizukuPrimitives.Failure

        assertEquals("these characters cannot be typed", failure.message)
        assertFalse(failure.dispatched)
        assertFalse(failure.recoverable)
    }

    @Test
    fun `ShellClipboard buildArgs matches Android 11 through 17 setPrimaryClip signatures`() {
        val clip = "fake-clip"
        assertArrayEquals(
            arrayOf<Any?>(clip, "com.android.shell"),
            ShellClipboard.buildArgs(arrayOf(ClipData::class.java, String::class.java), clip, 0),
        )
        assertArrayEquals(
            arrayOf<Any?>(clip, "com.android.shell", 10),
            ShellClipboard.buildArgs(arrayOf(ClipData::class.java, String::class.java, Int::class.javaPrimitiveType!!), clip, 10),
        )
        assertArrayEquals(
            arrayOf<Any?>(clip, "com.android.shell", null, 0),
            ShellClipboard.buildArgs(
                arrayOf(ClipData::class.java, String::class.java, String::class.java, Int::class.javaPrimitiveType!!),
                clip,
                0,
            ),
        )
        assertArrayEquals(
            arrayOf<Any?>(clip, "com.android.shell", null, 0, 0),
            ShellClipboard.buildArgs(
                arrayOf(
                    ClipData::class.java,
                    String::class.java,
                    String::class.java,
                    Int::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!,
                ),
                clip,
                0,
            ),
        )
        assertNull(ShellClipboard.buildArgs(arrayOf(String::class.java, String::class.java), clip, 0))
    }
}
