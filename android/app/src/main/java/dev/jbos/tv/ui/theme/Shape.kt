package dev.jbos.tv.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

object JbosShapes {
    val CardRadius = 8.dp
    val Card = RoundedCornerShape(CardRadius)
    val Row = RoundedCornerShape(9.dp)
    val Panel = RoundedCornerShape(16.dp)
    val Small = RoundedCornerShape(4.dp)
    /** Buttons, pills, rail items. */
    val Pill = RoundedCornerShape(percent = 50)
}
