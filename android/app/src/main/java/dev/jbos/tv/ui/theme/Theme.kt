package dev.jbos.tv.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import androidx.compose.material3.MaterialTheme as M3Theme
import androidx.compose.material3.darkColorScheme as m3DarkColorScheme

/** JBOS palette: near-black background, cool blue accent, white-on-focus like tvOS. */
object JbosColors {
    val Background = Color(0xFF0A0B10)
    val Surface = Color(0xFF16181F)
    val SurfaceHigh = Color(0xFF22252F)
    val Accent = Color(0xFF6E8CFF)
    val OnBackground = Color(0xFFECEDEF)
    val Muted = Color(0xFF9097A6)
    val Error = Color(0xFFFF6B6B)
    val Success = Color(0xFF5BD38A)
    val Focused = Color(0xFFF5F6F8)       // focused surfaces turn (almost) white…
    val OnFocused = Color(0xFF0A0B10)     // …with dark text, as on tvOS
}

private val tvColors = darkColorScheme(
    primary = JbosColors.Accent,
    onPrimary = Color.White,
    background = JbosColors.Background,
    onBackground = JbosColors.OnBackground,
    surface = JbosColors.Surface,
    onSurface = JbosColors.OnBackground,
    surfaceVariant = JbosColors.SurfaceHigh,
    onSurfaceVariant = JbosColors.Muted,
    error = JbosColors.Error,
    inverseSurface = JbosColors.Focused,
    inverseOnSurface = JbosColors.OnFocused,
)

// Clean type sized for TV: a 1080p Fire TV is a 960x540dp canvas viewed from ~3 m,
// so nothing below ~14sp.
private val tvTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
)

/**
 * Two themes are applied: TV Material (androidx.tv) for focusable TV components, and regular
 * Material 3 for the few phone components we borrow (text fields, progress spinners).
 */
@Composable
fun JbosTheme(content: @Composable () -> Unit) {
    M3Theme(
        colorScheme = m3DarkColorScheme(
            primary = JbosColors.Accent,
            background = JbosColors.Background,
            surface = JbosColors.Surface,
            onSurface = JbosColors.OnBackground,
            error = JbosColors.Error,
        ),
    ) {
        MaterialTheme(colorScheme = tvColors, typography = tvTypography) {
            // Default text colour for TV Text outside a Surface (otherwise it falls back to black).
            CompositionLocalProvider(LocalContentColor provides JbosColors.OnBackground) {
                Box(Modifier.fillMaxSize().background(JbosColors.Background)) { content() }
            }
        }
    }
}
