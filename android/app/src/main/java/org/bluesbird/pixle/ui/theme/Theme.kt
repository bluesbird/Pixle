package org.bluesbird.pixle.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

// The website's colours, from frontend/src/style.css. `surface` is the page; the `surfaceContainer` colours are cards,
// the tab bar and dialogs. The primary and tertiary containers mark what is selected in the time picker. colors.xml
// repeats the page colours for the window before the first frame.
private val LightColors = lightColorScheme(
    primary = Color(0xFF334E3C),
    onPrimary = Color(0xFFFFFEF9),
    primaryContainer = Color(0xFF334E3C),
    onPrimaryContainer = Color(0xFFFFFEF9),
    secondary = Color(0xFF334E3C),
    secondaryContainer = Color(0xFFE3E8DC),
    onSecondaryContainer = Color(0xFF233D2C),
    tertiaryContainer = Color(0xFF334E3C),
    onTertiaryContainer = Color(0xFFFFFEF9),
    background = Color(0xFFF5F2E9),
    onBackground = Color(0xFF242B26),
    surface = Color(0xFFF5F2E9),
    onSurface = Color(0xFF242B26),
    onSurfaceVariant = Color(0xFF6A7165),
    surfaceContainer = Color(0xFFFFFDF7),
    surfaceContainerHigh = Color(0xFFFFFDF7),
    surfaceContainerHighest = Color(0xFFE4E6D9),
    outline = Color(0xFFC6CCB9),
    outlineVariant = Color(0xFFD9D9CC),
    error = Color(0xFF9A4D34),
    onError = Color(0xFFFFFEF9),
    errorContainer = Color(0xFFF6E5DC),
    onErrorContainer = Color(0xFF242B26),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF46566B),
    onPrimary = Color(0xFFF4F6FA),
    primaryContainer = Color(0xFF46566B),
    onPrimaryContainer = Color(0xFFF4F6FA),
    secondary = Color(0xFFE7E9ED),
    secondaryContainer = Color(0xFF363D48),
    onSecondaryContainer = Color(0xFFF0F2F6),
    tertiaryContainer = Color(0xFF46566B),
    onTertiaryContainer = Color(0xFFF4F6FA),
    background = Color(0xFF191B20),
    onBackground = Color(0xFFE7ECE6),
    surface = Color(0xFF191B20),
    onSurface = Color(0xFFE7E9ED),
    onSurfaceVariant = Color(0xFFAEB4BF),
    surfaceContainer = Color(0xFF22252B),
    surfaceContainerHigh = Color(0xFF22252B),
    surfaceContainerHighest = Color(0xFF30343B),
    outline = Color(0xFF4A4E57),
    outlineVariant = Color(0xFF3B3E45),
    error = Color(0xFFE08E78),
    onError = Color(0xFF191B20),
    errorContainer = Color(0xFF3B2923),
    onErrorContainer = Color(0xFFF2D8CA),
)

/** The website's colours that Material has no role for. */
class PixleColors(val correct: Color, val usedGuess: Color, val winStreak: Color)

private val LightPixleColors = PixleColors(
    correct = Color(0xFF3D6947),
    usedGuess = Color(0xFFA97960),
    winStreak = Color(0xFFD9682B),
)

private val DarkPixleColors = PixleColors(
    correct = Color(0xFF6DAF7B),
    usedGuess = Color(0xFFA97960),
    winStreak = Color(0xFFF08A4B),
)

val LocalPixleColors = staticCompositionLocalOf { LightPixleColors }

private val PixleTypography = Typography().run {
    copy(headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold))
}

@Composable
fun PixleTheme(isDark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPixleColors provides if (isDark) DarkPixleColors else LightPixleColors) {
        MaterialTheme(
            colorScheme = if (isDark) DarkColors else LightColors,
            typography = PixleTypography,
            content = content,
        )
    }
}
