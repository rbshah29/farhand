package dev.mediaremote.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.data.Settings
import dev.mediaremote.data.ThemeMode

internal object Space {
    val half = 4.dp
    val one = 8.dp
    val two = 16.dp
    val three = 24.dp
    val four = 32.dp
    val six = 48.dp
}

internal val Ink = Color(0xFF0F1013)
internal val Recording = Color(0xFFFF5A52)

private val Dark = darkColorScheme(
    primary = Color(0xFF9DB9FF),
    onPrimary = Color(0xFF0B1F4D),
    primaryContainer = Color(0xFF26407F),
    onPrimaryContainer = Color(0xFFDCE5FF),
    secondary = Color(0xFFBFC6DA),
    onSecondary = Color(0xFF283044),
    secondaryContainer = Color(0xFF2E3A5A),
    onSecondaryContainer = Color(0xFFDCE4FA),
    tertiary = Color(0xFFF2C083),
    onTertiary = Color(0xFF452B00),
    background = Ink,
    onBackground = Color(0xFFF1F2F5),
    surface = Ink,
    onSurface = Color(0xFFF1F2F5),
    surfaceVariant = Color(0xFF24262C),
    onSurfaceVariant = Color(0xFFB4B8C2),
    surfaceContainerLowest = Ink,
    surfaceContainerLow = Color(0xFF17181C),
    surfaceContainer = Color(0xFF17181C),
    surfaceContainerHigh = Color(0xFF202227),
    surfaceContainerHighest = Color(0xFF2B2E35),
    outline = Color(0xFF868B97),
    outlineVariant = Color(0xFF2B2E35),
    error = Color(0xFFFFB4AB),
    onError = Ink,
    errorContainer = Color(0xFF7A1F1B),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val Light = lightColorScheme(
    primary = Color(0xFF2F5BD7),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE5FF),
    onPrimaryContainer = Color(0xFF0B1F4D),
    secondary = Color(0xFF4F5870),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDFE6FA),
    onSecondaryContainer = Color(0xFF1B2540),
    tertiary = Color(0xFF8F5600),
    onTertiary = Color.White,
    background = Color(0xFFF6F6F8),
    onBackground = Color(0xFF15171C),
    surface = Color(0xFFF6F6F8),
    onSurface = Color(0xFF15171C),
    surfaceVariant = Color(0xFFE9EAEE),
    onSurfaceVariant = Color(0xFF555A66),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF0F1F4),
    surfaceContainerHighest = Color(0xFFE3E5EA),
    outline = Color(0xFF747A87),
    outlineVariant = Color(0xFFE0E2E7),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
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
internal fun FarhandTheme(settings: Settings, content: @Composable () -> Unit) {
    val dark = wantsDark(settings) ?: return
    FarhandTheme(dark, content)
}

@Composable
internal fun FarhandTheme(dark: Boolean, content: @Composable () -> Unit) {
    val window = LocalActivity.current?.window
    SideEffect {
        if (window == null) return@SideEffect
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, shapes = Corners, content = content)
}

@Composable
internal fun wantsDark(settings: Settings): Boolean? {
    val mode by settings.theme.collectAsStateWithLifecycle(initialValue = null)
    val system = isSystemInDarkTheme()
    return when (mode) {
        null -> null
        ThemeMode.SYSTEM -> system
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
}
