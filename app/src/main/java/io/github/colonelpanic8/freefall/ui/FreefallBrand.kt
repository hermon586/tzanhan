package io.github.colonelpanic8.freefall.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.colonelpanic8.freefall.skydive.overlay.FreefallMarkView

/** Tzanhan parachute mark + warm jumper dot, sharing its geometry with [FreefallMarkView]. */
@Composable
fun FreefallMark(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
) {
    val primary = MaterialTheme.colorScheme.primary
    val dot = MaterialTheme.colorScheme.tertiary
    val path = remember { PathParser().parsePathString(FreefallMarkView.MARK_PATH_DATA).toPath() }
    Canvas(modifier.size(size)) {
        val scale = minOf(this.size.width, this.size.height) / 128f
        drawContext.canvas.save()
        drawContext.canvas.scale(scale, scale)
        drawPath(path, color = primary)
        drawCircle(
            color = dot,
            radius = FreefallMarkView.MARK_DOT_RADIUS,
            center = Offset(FreefallMarkView.MARK_DOT_X, FreefallMarkView.MARK_DOT_Y),
        )
        drawContext.canvas.restore()
    }
}

@Composable
fun FreefallWordmark(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FreefallMark(size = 32.dp)
        Text(
            text = "צנחן",
            style =
                MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 23.sp,
                    letterSpacing = (-0.025).em,
                ),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

enum class LeadGlyphKind {
    RING,
    FILLED,
    SPINNER,
    SQUARE,
}

/** Lead status glyphs carried from Freefall's desktop control bar. */
@Composable
fun LeadGlyph(
    kind: LeadGlyphKind,
    color: Color,
    modifier: Modifier = Modifier,
) {
    when (kind) {
        LeadGlyphKind.SPINNER -> {
            CircularProgressIndicator(
                modifier = modifier.size(12.dp),
                strokeWidth = 2.dp,
                color = color,
            )
        }

        LeadGlyphKind.RING -> {
            Canvas(modifier.size(10.dp)) {
                drawCircle(
                    color = color,
                    radius = size.minDimension / 2f - 1.dp.toPx(),
                    style = Stroke(width = 1.6.dp.toPx()),
                )
            }
        }

        LeadGlyphKind.FILLED -> {
            Canvas(modifier.size(7.dp)) {
                drawCircle(color = color, radius = size.minDimension / 2f)
            }
        }

        LeadGlyphKind.SQUARE -> {
            Canvas(modifier.size(10.dp)) {
                val side = size.minDimension * 0.85f
                val inset = (size.minDimension - side) / 2f
                drawRoundRect(
                    color = color,
                    topLeft = Offset(inset, inset),
                    size = Size(side, side),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                )
            }
        }
    }
}

internal val DictateIcon: ImageVector =
    ImageVector
        .Builder("Dictate", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes(
                "M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3z" +
                    "M17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11L5,11c0,3.41 2.72,6.23 6,6.72L11,21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z",
            ),
            fill = SolidColor(Color.Black),
        ).build()

internal val SendIcon: ImageVector =
    ImageVector
        .Builder("Send", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes("M12,3L3,12L4.5,13.5L11,7V21H13V7L19.5,13.5L21,12Z"),
            fill = SolidColor(Color.Black),
        ).build()

internal val PlayArrowIcon: ImageVector =
    ImageVector
        .Builder("PlayArrow", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes("M8,5v14l11,-7z"),
            fill = SolidColor(Color.Black),
        ).build()

internal val SettingsIcon: ImageVector =
    ImageVector
        .Builder("Settings", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes(
                "M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94 0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58" +
                    "c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96" +
                    "c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84" +
                    "c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33" +
                    "c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58" +
                    "C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61" +
                    "l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54" +
                    "c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54" +
                    "c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32" +
                    "c0.12,-0.22 0.07,-0.47 -0.12,-0.61l-2.01,-1.58zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6" +
                    "s1.62,-3.6 3.6,-3.6 3.6,1.62 3.6,3.6 -1.62,3.6 -3.6,3.6z",
            ),
            fill = SolidColor(Color.Black),
        ).build()

internal val KeyboardArrowDownIcon: ImageVector =
    ImageVector
        .Builder("KeyboardArrowDown", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes("M7.41,8.59L12,13.17l4.59,-4.58L18,10l-6,6 -6,-6 1.41,-1.41z"),
            fill = SolidColor(Color.Black),
        ).build()

internal val KeyboardArrowUpIcon: ImageVector =
    ImageVector
        .Builder("KeyboardArrowUp", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes("M7.41,15.41L12,10.83l4.59,4.58L18,14l-6,-6 -6,6z"),
            fill = SolidColor(Color.Black),
        ).build()

internal val SearchIcon: ImageVector =
    ImageVector
        .Builder("Search", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes(
                "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3" +
                    "S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99" +
                    "L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z",
            ),
            fill = SolidColor(Color.Black),
        ).build()

internal val CloseIcon: ImageVector =
    ImageVector
        .Builder("Close", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes("M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z"),
            fill = SolidColor(Color.Black),
        ).build()

internal val InsertPromptIcon: ImageVector =
    ImageVector
        .Builder("InsertPrompt", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes("M19,5L5,19M5,7V19H17"),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round,
            strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round,
        ).build()
