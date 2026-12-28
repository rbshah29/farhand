package dev.mediaremote.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object Space {
    val half = 4.dp
    val one = 8.dp
    val two = 16.dp
    val three = 24.dp
    val four = 32.dp
    val six = 48.dp
}

internal val Ink = Color(0xFF0B0C0F)
internal val Recording = Color(0xFFFF5A52)
internal val Accent = Color(0xFF9DB9FF)
private val Raised = Color(0xFF181A20)
private val RaisedMore = Color(0xFF20232B)

internal data class Lights(val key: Color, val fill: Color, val rim: Color) {
    companion object {
        val Default = Lights(key = Color(0xFF7C8294), fill = Color(0xFF3A5CBE), rim = Color(0xFF5A6078))
    }
}

internal data class Sky(val light: Color, val hint: Color)

internal val Night = Sky(light = Color(0xFF6A6C75), hint = Color(0xFF4A4B52))
internal val Dawn = Sky(light = Color(0xFFE8792F), hint = Color(0xFF8A4A86))
internal val Day = Sky(light = Color(0xFF3E9BDC), hint = Color(0xFFE8873A))
internal val Dusk = Sky(light = Color(0xFFC05F7C), hint = Color(0xFF5A4AB0))

private val Colors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF0B1F4D),
    primaryContainer = Color(0xFF26407F),
    onPrimaryContainer = Color(0xFFDCE5FF),
    secondary = Color(0xFFBFC6DA),
    onSecondary = Color(0xFF283044),
    secondaryContainer = Color(0xFF35466F),
    onSecondaryContainer = Color(0xFFDCE4FA),
    tertiary = Color(0xFFF2C083),
    onTertiary = Color(0xFF452B00),
    background = Ink,
    onBackground = Color(0xFFF3F4F8),
    surface = Ink,
    onSurface = Color(0xFFF3F4F8),
    surfaceVariant = RaisedMore,
    onSurfaceVariant = Color(0xFFBDC1CD),
    surfaceContainerLowest = Ink,
    surfaceContainerLow = Raised,
    surfaceContainer = Raised,
    surfaceContainerHigh = RaisedMore,
    surfaceContainerHighest = Color(0xFF2A2E38),
    outline = Color(0xFF8A8F9D),
    outlineVariant = Color(0xFF3E424E),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF7A1F1B),
    onErrorContainer = Color(0xFFFFDAD6),
)

private fun step(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0) =
    TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.sp)

private val Type = Typography(
    displayLarge = step(40, 48, FontWeight.Bold, -0.8),
    displayMedium = step(40, 48, FontWeight.Bold, -0.8),
    displaySmall = step(40, 48, FontWeight.Bold, -0.8),
    headlineLarge = step(32, 40, FontWeight.Bold, -0.5),
    headlineMedium = step(32, 40, FontWeight.Bold, -0.5),
    headlineSmall = step(24, 32, FontWeight.SemiBold, -0.2),
    titleLarge = step(20, 24, FontWeight.SemiBold),
    titleMedium = step(16, 24, FontWeight.SemiBold),
    titleSmall = step(14, 20, FontWeight.SemiBold),
    bodyLarge = step(16, 24, FontWeight.Normal),
    bodyMedium = step(14, 20, FontWeight.Normal),
    bodySmall = step(12, 16, FontWeight.Normal),
    labelLarge = step(14, 20, FontWeight.SemiBold),
    labelMedium = step(12, 16, FontWeight.Medium),
    labelSmall = step(12, 16, FontWeight.Medium),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
internal fun FarhandTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = Colors, typography = Type, shapes = Corners, content = content)
