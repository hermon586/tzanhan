package io.github.colonelpanic8.freefall.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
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

val FreefallLight =
    lightColorScheme(
        primary = Color(0xFF126756),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFD1EFE3),
        onPrimaryContainer = Color(0xFF124C40),
        secondary = Color(0xFF536659),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE4EBDF),
        onSecondaryContainer = Color(0xFF243D31),
        tertiary = Color(0xFFA64D24),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFE6D5),
        onTertiaryContainer = Color(0xFF803919),
        error = Color(0xFFB33241),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFE2E2),
        onErrorContainer = Color(0xFF851E2C),
        background = Color(0xFFF6F6EF),
        onBackground = Color(0xFF172821),
        surface = Color(0xFFF6F6EF),
        onSurface = Color(0xFF172821),
        surfaceVariant = Color(0xFFE5EBE3),
        onSurfaceVariant = Color(0xFF50615A),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFFFFFB),
        surfaceContainer = Color(0xFFEDF0E8),
        surfaceContainerHigh = Color(0xFFE5EBE3),
        surfaceContainerHighest = Color(0xFFDCE4DB),
        outline = Color(0xFF74867C),
        outlineVariant = Color(0xFFD4DED5),
        inverseSurface = Color(0xFF1B2C26),
        inverseOnSurface = Color(0xFFECF5EF),
        inversePrimary = Color(0xFF8EDBC2),
        scrim = Color(0xFF101D18),
    )

val FreefallDark =
    darkColorScheme(
        primary = Color(0xFF8EDBC2),
        onPrimary = Color(0xFF072F25),
        primaryContainer = Color(0xFF204D41),
        onPrimaryContainer = Color(0xFFBDF4DF),
        secondary = Color(0xFFB9CDBD),
        onSecondary = Color(0xFF1B3326),
        secondaryContainer = Color(0xFF2A4036),
        onSecondaryContainer = Color(0xFFE0EFE4),
        tertiary = Color(0xFFFFB38A),
        onTertiary = Color(0xFF47200F),
        tertiaryContainer = Color(0xFF513122),
        onTertiaryContainer = Color(0xFFFFDCC9),
        error = Color(0xFFFFADB4),
        onError = Color(0xFF570F20),
        errorContainer = Color(0xFF562630),
        onErrorContainer = Color(0xFFFFDADD),
        background = Color(0xFF101916),
        onBackground = Color(0xFFEAF3ED),
        surface = Color(0xFF101916),
        onSurface = Color(0xFFEAF3ED),
        surfaceVariant = Color(0xFF283832),
        onSurfaceVariant = Color(0xFFAFC2B8),
        surfaceContainerLowest = Color(0xFF0B1310),
        surfaceContainerLow = Color(0xFF192621),
        surfaceContainer = Color(0xFF202F29),
        surfaceContainerHigh = Color(0xFF283832),
        surfaceContainerHighest = Color(0xFF32453C),
        outline = Color(0xFF84988D),
        outlineVariant = Color(0xFF34473E),
        inverseSurface = Color(0xFFEDF4EE),
        inverseOnSurface = Color(0xFF182720),
        inversePrimary = Color(0xFF126756),
        scrim = Color(0xFF000000),
    )

@Immutable
data class FreefallExtraColors(
    val danger: Color,
    val amber: Color,
    val success: Color,
    val isDark: Boolean,
)

val LocalFreefallColors =
    staticCompositionLocalOf {
        FreefallExtraColors(
            danger = Color(0xFFB33241),
            amber = Color(0xFF955318),
            success = Color(0xFF237451),
            isDark = false,
        )
    }

val FreefallTypography =
    Typography(
        headlineSmall =
            TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
                lineHeight = 36.sp,
            ),
        titleLarge =
            TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                lineHeight = 27.sp,
            ),
        titleMedium =
            TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                lineHeight = 23.sp,
            ),
        bodyLarge =
            TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.Normal,
                fontSize = 16.sp,
                lineHeight = 25.sp,
            ),
        bodyMedium =
            TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.Normal,
                fontSize = 15.sp,
                lineHeight = 23.sp,
            ),
        labelLarge =
            TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            ),
        labelMedium =
            TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            ),
        labelSmall =
            TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                lineHeight = 18.sp,
            ),
    )

val DeviceCodeTextStyle =
    TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 34.sp,
        letterSpacing = 0.06.em,
    )

val ActionLogTextStyle =
    TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
    )

val FreefallShapes =
    Shapes(
        extraSmall = RoundedCornerShape(10.dp),
        small = RoundedCornerShape(14.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(32.dp),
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
    val extra =
        if (dark) {
            FreefallExtraColors(
                danger = Color(0xFFB73749),
                amber = Color(0xFFFFC08C),
                success = Color(0xFF88DBAF),
                isDark = true,
            )
        } else {
            FreefallExtraColors(
                danger = Color(0xFFB33241),
                amber = Color(0xFF955318),
                success = Color(0xFF237451),
                isDark = false,
            )
        }
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalFreefallColors provides extra,
    ) {
        MaterialTheme(
            colorScheme = if (dark) FreefallDark else FreefallLight,
            typography = FreefallTypography,
            shapes = FreefallShapes,
            content = content,
        )
    }
}
