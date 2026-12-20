package dev.jbos.tv.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Glass palette. Neutral greys on near-black, so the artwork supplies the colour; focus is a
 * white surface with dark text, as on tvOS. Live red is the only accent.
 */
object JbosPalette {
    /** App background behind everything. */
    val Base = Color(0xFF0A0B0E)
    /** Opaque panel (dialogs, rail when there is no artwork behind it). */
    val Panel = Color(0xFF16181E)
    /** A step above [Panel]: placeholders, image wells, idle progress tracks. */
    val PanelHigh = Color(0xFF22252D)

    /** Glass fill: white at 10%, drawn over the blurred backdrop. */
    val GlassFill = Color(0x1AFFFFFF)
    /** 1px highlight around glass shapes: white at 16%. */
    val GlassStroke = Color(0x29FFFFFF)

    val Text = Color(0xFFF5F5F7)
    /** Secondary text: meta lines, idle labels. Still 10:1 on [Base]. */
    val Secondary = Color(0xFFC4C7CE)
    /** Disabled and decorative text only, never body copy. */
    val Tertiary = Color(0xFF8D929C)

    /** Focused surfaces turn white… */
    val Focus = Color(0xFFFFFFFF)
    /** …with near-black text. */
    val OnFocus = Color(0xFF0A0B0E)

    val Live = Color(0xFFE5443A)
    val Error = Color(0xFFFF6B6B)
    val Success = Color(0xFF5BD38A)

    /** Scrim over artwork so text on it stays readable. */
    val Scrim = Color(0xCC0A0B0E)
}

/** Old palette names, mapped onto [JbosPalette]. Removed once every screen uses the tokens. */
@Deprecated("Use JbosPalette")
object JbosColors {
    val Background = JbosPalette.Base
    val Surface = JbosPalette.Panel
    val SurfaceHigh = JbosPalette.PanelHigh
    val Accent = JbosPalette.Text
    val OnBackground = JbosPalette.Text
    val Muted = JbosPalette.Secondary
    val Error = JbosPalette.Error
    val Success = JbosPalette.Success
    val Focused = JbosPalette.Focus
    val OnFocused = JbosPalette.OnFocus
}
