package io.github.colonelpanic8.freefall.skydive.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import android.provider.Settings
import android.view.View
import androidx.core.graphics.PathParser
import androidx.core.graphics.withTranslation

internal fun overlayPermissionGranted(context: Context): Boolean = Build.VERSION.SDK_INT >= 26 && Settings.canDrawOverlays(context)

/** Fixed night palette for overlays floating over arbitrary apps (from Freefall Android design spec). */
internal object OverlayPalette {
    const val SURFACE = 0xFF192621.toInt()
    const val LIGHT_CARD = 0xFFFFFFFB.toInt()
    const val BORDER = 0xFF34473E.toInt()
    const val LIGHT_BORDER = 0xFF50615A.toInt()
    const val RAISED = 0xFF283832.toInt()

    const val TEXT = 0xFFEAF3ED.toInt()
    const val DARK_TEXT = 0xFF172821.toInt()
    const val MUTED = 0xFFAFC2B8.toInt()
    const val REPLY = 0xFFE0EFE4.toInt()

    const val BLUE = 0xFF73B4FF.toInt()
    const val ACCENT = 0xFF8EDBC2.toInt()
    const val BRAND_DARK = 0xFF126756.toInt()
    const val ORANGE = 0xFFFF873E.toInt()
    const val BRAND_DOT = 0xFFFFB38A.toInt()
    const val AMBER = 0xFFFFC08C.toInt()
    const val STOP = 0xFFB73749.toInt()
    const val ERROR_BORDER = 0xFFFFADB4.toInt()

    const val TOGGLE_ON_FILL = 0xFF204D41.toInt()
    const val TOGGLE_ON_BORDER = 0xFF346453.toInt()
    const val TOGGLE_ON_TEXT = 0xFFBDF4DF.toInt()

    const val FEEDBACK_RING = 0xFF4D9BFF.toInt()
    const val FEEDBACK_HALO = 0xB3FFFFFF.toInt()
    const val FEEDBACK_DOT = 0xFFFF702D.toInt()

    val INK_PALETTE =
        mapOf(
            "primary" to BLUE,
            "cyan" to Color.CYAN,
            "blue" to 0xFF4094FF.toInt(),
            "green" to 0xFF33D973.toInt(),
            "red" to 0xFFFF4040.toInt(),
            "yellow" to 0xFFFFD926.toInt(),
            "orange" to ORANGE,
            "purple" to 0xFFB859FF.toInt(),
            "pink" to 0xFFFF6BB8.toInt(),
            "magenta" to Color.MAGENTA,
            "white" to Color.WHITE,
            "black" to Color.BLACK,
            "gray" to Color.GRAY,
        )
}

/** Lightweight Android View drawing the Tzanhan parachute mark + amber jumper dot. */
internal class FreefallMarkView(
    context: Context,
) : View(context) {
    private val markPath: Path = SHARED_MARK_PATH
    private val markPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = OverlayPalette.ACCENT
        }
    private val dotPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = OverlayPalette.BRAND_DOT
        }

    var markColor: Int = OverlayPalette.ACCENT
        set(value) {
            field = value
            markPaint.color = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom).toFloat()
        if (size <= 0f) return
        val scale = size / 128f
        canvas.withTranslation(
            paddingLeft + (width - paddingLeft - paddingRight - size) / 2f,
            paddingTop + (height - paddingTop - paddingBottom - size) / 2f,
        ) {
            scale(scale, scale)
            drawPath(markPath, markPaint)
            drawCircle(MARK_DOT_X, MARK_DOT_Y, MARK_DOT_RADIUS, dotPaint)
        }
    }

    companion object {
        /** Canopy gores and risers in a 128-unit viewport; subpaths share one winding, so fill with non-zero. */
        const val MARK_PATH_DATA =
            "M64,10 A23,54 0 0 0 41,64 Q25.5,52 10,64 A54,54 0 0 1 64,10 Z " +
                "M64,10 A54,54 0 0 1 118,64 Q102.5,52 87,64 A23,54 0 0 0 64,10 Z " +
                "M64,10 A16.5,54 0 0 1 80.5,64 Q64,52 47.5,64 A16.5,54 0 0 1 64,10 Z " +
                "M11.21,67.07 A4.5,4.5 0 0 1 17.79,60.93 L57.06,102.97 A9.5,9.5 0 0 0 70.94,102.97 " +
                "L110.21,60.93 A4.5,4.5 0 0 1 116.79,67.07 L77.52,109.12 A18.5,18.5 0 0 1 50.48,109.12 Z"
        const val MARK_DOT_X = 64f
        const val MARK_DOT_Y = 85f
        const val MARK_DOT_RADIUS = 12.5f

        private val SHARED_MARK_PATH: Path by lazy { PathParser.createPathFromPathData(MARK_PATH_DATA) }
    }
}
