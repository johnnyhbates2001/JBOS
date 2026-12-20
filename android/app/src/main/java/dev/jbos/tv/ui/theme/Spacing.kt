package dev.jbos.tv.ui.theme

import androidx.compose.ui.unit.dp

/** 4dp grid (8px at 1080p). */
object JbosSpacing {
    val XS = 4.dp
    val S = 8.dp
    val M = 12.dp
    val L = 16.dp
    val XL = 24.dp
    val XXL = 32.dp

    /** Overscan-safe margins: 5% of 960x540dp. Nothing important goes outside them. */
    val SafeHorizontal = 48.dp
    val SafeVertical = 27.dp

    /** Gap between rows and between cards in a row. */
    val RowGap = 20.dp
    val CardGap = 20.dp
}
