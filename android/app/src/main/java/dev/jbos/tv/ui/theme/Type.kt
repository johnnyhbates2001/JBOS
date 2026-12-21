package dev.jbos.tv.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.jbos.tv.R

/**
 * Inter (SIL Open Font License, see third_party/inter/OFL.txt), bundled as four static weights
 * subset to Latin, Greek and Cyrillic. Static files rather than the variable font because font
 * variations need API 26 and Fire TV Sticks still run API 25.
 */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/**
 * Type scale. A 1080p Fire TV is 960x540dp, so 1sp = 2px at 1080p: Meta (13sp = 26px) is the
 * smallest text anywhere. A step above Material's TV scale, for reading from the sofa.
 */
object JbosType {
    /** Featured banner title. */
    val Display = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 56.sp, lineHeight = 60.sp, letterSpacing = (-0.02).em)
    /** Detail screen title. */
    val Hero = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 48.sp, lineHeight = 52.sp, letterSpacing = (-0.02).em)
    /** Section titles, player title, dialog titles. */
    val Headline = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp)
    /** Row headers ("Continue watching"). */
    val RowHeader = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp)
    /** Body copy, rail labels, buttons, list items. */
    val Body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp)
    val BodyStrong = Body.copy(fontWeight = FontWeight.SemiBold)
    /** Meta lines, badges, times: the minimum size. */
    val Meta = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
}
