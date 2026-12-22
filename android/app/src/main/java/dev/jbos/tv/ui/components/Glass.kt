package dev.jbos.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosType

/** Frosted panel: a translucent fill and a 1px highlight over whatever is behind (usually the blurred backdrop). */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = JbosShapes.Panel,
    /** Extra opacity for panels over busy video (player bar). */
    strong: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .clip(shape)
            .background(if (strong) JbosPalette.Panel.copy(alpha = 0.78f) else JbosPalette.GlassFill)
            .border(1.dp, JbosPalette.GlassStroke, shape),
        content = content,
    )
}

@Composable
fun LiveBadge(modifier: Modifier = Modifier, text: String = "LIVE") {
    Box(
        modifier
            .clip(JbosShapes.Small)
            .background(JbosPalette.Live)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(text, style = JbosType.Meta, color = Color.White)
    }
}

/** Thin progress bar: resume position on cards, programme progress in the guide. */
@Composable
fun ProgressLine(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = JbosPalette.Accent,
    track: Color = Color.White.copy(alpha = 0.25f),
) {
    Box(modifier.fillMaxWidth().height(3.dp).clip(JbosShapes.Pill).background(track)) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(color))
    }
}
