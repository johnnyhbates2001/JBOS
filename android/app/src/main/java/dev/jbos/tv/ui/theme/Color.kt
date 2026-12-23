package dev.jbos.tv.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Glass palette. Neutral greys on near-black, so the artwork supplies the colour; focus is a
 * white surface with dark text, as on tvOS. One brand accent (amber) marks progress and
 * "for you" touches, used sparingly; red means live and nothing else.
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
    /** Quiet text: hints and decorative labels (7:1 on [Base], readable from the sofa), never body copy. */
    val Tertiary = Color(0xFFA1A6AF)

    /** Focused surfaces turn white… */
    val Focus = Color(0xFFFFFFFF)
    /** …with near-black text. */
    val OnFocus = Color(0xFF0A0B0E)

    /** JBOS amber: progress through films and episodes, the selected tab, "for you" marks. */
    val Accent = Color(0xFFFFB547)
    /** Text and icons on [Accent]. */
    val OnAccent = Color(0xFF1A1205)

    val Live = Color(0xFFE5443A)
    val Error = Color(0xFFFF6B6B)
    val Success = Color(0xFF5BD38A)

    /** Scrim over artwork so text on it stays readable. */
    val Scrim = Color(0xCC0A0B0E)
}
