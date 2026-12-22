package io.github.colonelpanic8.freefall.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.colonelpanic8.freefall.data.ThemeMode

// Surface roles: canvas, inset controls, cards, raised controls.
val FreefallLight =
    lightColorScheme(
        primary = Color(0xFF106552),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFD6F3E8),
        onPrimaryContainer = Color(0xFF084737),
        secondary = Color(0xFF495D55),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE8ECE8),
        onSecondaryContainer = Color(0xFF24332E),
        tertiary = Color(0xFF99471F),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFE6D6),
        onTertiaryContainer = Color(0xFF753318),
        error = Color(0xFFA5343B),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFBE7E5),
        onErrorContainer = Color(0xFF742329),
        background = Color(0xFFF6F5F0),
        onBackground = Color(0xFF17201D),
        surface = Color(0xFFF6F5F0),
        onSurface = Color(0xFF17201D),
        surfaceVariant = Color(0xFFE7EAE5),
        onSurfaceVariant = Color(0xFF515D59),
        surfaceContainerLowest = Color(0xFFF6F5F0),
        surfaceContainerLow = Color(0xFFEDEDE7),
        surfaceContainer = Color(0xFFFFFFFF),
        surfaceContainerHigh = Color(0xFFFAFBF8),
        surfaceContainerHighest = Color(0xFFE0E5DF),
        outline = Color(0xFF78827C),
        outlineVariant = Color(0xFFD2D8D3),
        inverseSurface = Color(0xFF1A2420),
        inverseOnSurface = Color(0xFFF2F6F3),
        inversePrimary = Color(0xFF8EDBC2),
        scrim = Color(0xFF0C110F),
        surfaceTint = Color(0xFF106552),
        surfaceBright = Color(0xFFFFFFFF),
        surfaceDim = Color(0xFFEDEDE7),
    )

val FreefallDark =
    darkColorScheme(
        primary = Color(0xFF8EDBC2),
        onPrimary = Color(0xFF082F25),
        primaryContainer = Color(0xFF1B4539),
        onPrimaryContainer = Color(0xFFBDF4DF),
        secondary = Color(0xFFBACAC3),
        onSecondary = Color(0xFF192B25),
        secondaryContainer = Color(0xFF25312D),
        onSecondaryContainer = Color(0xFFE5EEE9),
        tertiary = Color(0xFFFFB38A),
        onTertiary = Color(0xFF44210F),
        tertiaryContainer = Color(0xFF452E22),
        onTertiaryContainer = Color(0xFFFFDBCA),
        error = Color(0xFFFFABA7),
        onError = Color(0xFF50191B),
        errorContainer = Color(0xFF402526),
        onErrorContainer = Color(0xFFFFDAD7),
        background = Color(0xFF0C110F),
        onBackground = Color(0xFFF0F5F2),
        surface = Color(0xFF0C110F),
        onSurface = Color(0xFFF0F5F2),
        surfaceVariant = Color(0xFF28342F),
        onSurfaceVariant = Color(0xFFAEBDB6),
        surfaceContainerLowest = Color(0xFF0C110F),
        surfaceContainerLow = Color(0xFF131A17),
        surfaceContainer = Color(0xFF1A2420),
        surfaceContainerHigh = Color(0xFF222E29),
        surfaceContainerHighest = Color(0xFF303D37),
        outline = Color(0xFF84958C),
        outlineVariant = Color(0xFF38463F),
        inverseSurface = Color(0xFFEDF4F0),
        inverseOnSurface = Color(0xFF17201D),
        inversePrimary = Color(0xFF106552),
        scrim = Color(0xFF000000),
        surfaceTint = Color(0xFF8EDBC2),
        surfaceBright = Color(0xFF303D37),
        surfaceDim = Color(0xFF0C110F),
    )

@Immutable
data class FreefallExtraColors(
    val danger: Color,
    val amber: Color,
    val success: Color,
    val isDark: Boolean,
    val hairline: Color,
) {
    val border = BorderStroke(0.5.dp, hairline)
}

private val LightExtras =
    FreefallExtraColors(
        danger = FreefallLight.error,
        amber = FreefallLight.tertiary,
        success = FreefallLight.primary,
        isDark = false,
        hairline = FreefallLight.onSurface.copy(alpha = 0.16f),
    )

private val DarkExtras =
    FreefallExtraColors(
        danger = FreefallDark.error,
        amber = FreefallDark.tertiary,
        success = FreefallDark.primary,
        isDark = true,
        hairline = FreefallDark.onSurface.copy(alpha = 0.14f),
    )

val LocalFreefallColors = staticCompositionLocalOf { LightExtras }

@Composable
internal fun Hairline(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, thickness = 0.5.dp, color = LocalFreefallColors.current.hairline)
}

private fun typeStyle(
    size: Int,
    leading: Int,
    weight: FontWeight,
    tracking: Float = 0f,
) = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = leading.sp,
    letterSpacing = tracking.em,
    fontFeatureSettings = "tnum",
)

val FreefallTypography =
    Typography(
        displayLarge = typeStyle(52, 62, FontWeight.Bold, -0.035f),
        displayMedium = typeStyle(44, 54, FontWeight.Bold, -0.03f),
        displaySmall = typeStyle(36, 46, FontWeight.Bold, -0.025f),
        headlineLarge = typeStyle(34, 44, FontWeight.Bold, -0.025f),
        headlineMedium = typeStyle(30, 40, FontWeight.Bold, -0.02f),
        headlineSmall = typeStyle(26, 36, FontWeight.Bold, -0.015f),
        titleLarge = typeStyle(21, 30, FontWeight.Bold, -0.012f),
        titleMedium = typeStyle(16, 24, FontWeight.SemiBold),
        titleSmall = typeStyle(15, 22, FontWeight.SemiBold),
        bodyLarge = typeStyle(16, 26, FontWeight.Normal),
        bodyMedium = typeStyle(15, 24, FontWeight.Normal),
        bodySmall = typeStyle(13, 20, FontWeight.Normal),
        labelLarge = typeStyle(15, 22, FontWeight.SemiBold),
        labelMedium = typeStyle(13, 20, FontWeight.Medium),
        labelSmall = typeStyle(12, 18, FontWeight.SemiBold, 0.01f),
    )

val DeviceCodeTextStyle =
    TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 34.sp,
        letterSpacing = 0.06.em,
    )

val ActionLogTextStyle =
    TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
    )

val FreefallShapes =
    Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(14.dp),
        medium = RoundedCornerShape(18.dp),
        large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(24.dp),
    )

@Composable
fun FreefallTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark =
        when (mode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalFreefallColors provides if (dark) DarkExtras else LightExtras,
    ) {
        MaterialTheme(
            colorScheme = if (dark) FreefallDark else FreefallLight,
            typography = FreefallTypography,
            shapes = FreefallShapes,
            content = content,
        )
    }
}
