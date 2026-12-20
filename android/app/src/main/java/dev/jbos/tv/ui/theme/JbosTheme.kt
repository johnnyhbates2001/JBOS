package dev.jbos.tv.ui.theme

import dev.jbos.tv.ui.components.KeyboardHost
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import androidx.compose.material3.MaterialTheme as M3Theme
import androidx.compose.material3.Typography as M3Typography
import androidx.compose.material3.darkColorScheme as m3DarkColorScheme

private val tvColors = darkColorScheme(
    primary = JbosPalette.Text,
    onPrimary = JbosPalette.OnFocus,
    background = JbosPalette.Base,
    onBackground = JbosPalette.Text,
    surface = JbosPalette.Panel,
    onSurface = JbosPalette.Text,
    surfaceVariant = JbosPalette.PanelHigh,
    onSurfaceVariant = JbosPalette.Secondary,
    error = JbosPalette.Error,
    inverseSurface = JbosPalette.Focus,
    inverseOnSurface = JbosPalette.OnFocus,
    border = JbosPalette.GlassStroke,
)

/**
 * The tv-material type roles, mapped onto [JbosType] so stock components (and any screen that
 * still reads MaterialTheme.typography) get Inter at the token sizes.
 */
private val tvTypography = Typography(
    displayLarge = JbosType.Display,
    displayMedium = JbosType.Hero,
    displaySmall = JbosType.Hero.copy(fontSize = 34.sp, lineHeight = 40.sp),
    headlineLarge = JbosType.Headline.copy(fontSize = 28.sp, lineHeight = 34.sp),
    headlineMedium = JbosType.Headline.copy(fontSize = 24.sp, lineHeight = 30.sp),
    headlineSmall = JbosType.Headline,
    titleLarge = JbosType.Headline,
    titleMedium = JbosType.RowHeader.copy(fontWeight = FontWeight.Medium),
    titleSmall = JbosType.BodyStrong,
    bodyLarge = JbosType.Body.copy(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = JbosType.Body,
    bodySmall = JbosType.Meta.copy(fontWeight = FontWeight.Normal),
    labelLarge = JbosType.BodyStrong,
    labelMedium = JbosType.Meta,
    labelSmall = JbosType.Meta,
)

private val m3Typography = M3Typography().let { t ->
    t.copy(
        bodyLarge = t.bodyLarge.copy(fontFamily = Inter),
        bodyMedium = t.bodyMedium.copy(fontFamily = Inter),
        bodySmall = t.bodySmall.copy(fontFamily = Inter),
        labelLarge = t.labelLarge.copy(fontFamily = Inter),
        labelMedium = t.labelMedium.copy(fontFamily = Inter),
    )
}

/**
 * Two themes are applied: TV Material (androidx.tv) for focusable TV components, and regular
 * Material 3 for the few phone components we borrow (text fields, progress indicators).
 * The tokens themselves (JbosPalette, JbosType, JbosShapes, JbosSpacing, JbosMotion, JbosFocus)
 * are plain objects: they never change at runtime, so CompositionLocals would add nothing.
 */
@Composable
fun JbosTheme(content: @Composable () -> Unit) {
    M3Theme(
        colorScheme = m3DarkColorScheme(
            primary = JbosPalette.Text,
            onPrimary = JbosPalette.OnFocus,
            background = JbosPalette.Base,
            surface = JbosPalette.Panel,
            onSurface = JbosPalette.Text,
            error = JbosPalette.Error,
        ),
        typography = m3Typography,
    ) {
        MaterialTheme(colorScheme = tvColors, typography = tvTypography) {
            // Default text colour and style for TV Text outside a Surface (else black, system font).
            CompositionLocalProvider(
                LocalContentColor provides JbosPalette.Text,
                LocalTextStyle provides JbosType.Body,
            ) {
                Box(Modifier.fillMaxSize().background(JbosPalette.Base)) { KeyboardHost(content) }
            }
        }
    }
}
