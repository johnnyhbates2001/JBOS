package dev.jbos.tv.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.jbos.tv.ui.theme.JbosFocus
import dev.jbos.tv.ui.theme.JbosMotion
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType

data class RailEntry(val label: String, val icon: ImageVector)

val RailCollapsedWidth = 96.dp
val RailExpandedWidth = 216.dp

/**
 * The left navigation rail. Collapsed it shows icons; when it takes focus it widens to show
 * labels and pushes the content right. Focus enters on the current section ([selected]), moving
 * up/down switches section immediately, and Right goes to [contentEntry].
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SideRail(
    entries: List<RailEntry>,
    selected: Int,
    requesters: List<FocusRequester>,
    onFocusEntry: (Int) -> Unit,
    onClickEntry: (Int) -> Unit,
    contentEntry: () -> FocusRequester,
    modifier: Modifier = Modifier,
    footer: @Composable (expanded: Boolean) -> Unit = {},
    /** Shown at the top in place of the "J" (the app shows who is watching there). */
    header: (@Composable (expanded: Boolean) -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val width by animateDpAsState(
        if (expanded) RailExpandedWidth else RailCollapsedWidth,
        tween(JbosMotion.FocusInMs, easing = JbosMotion.Ease),
        label = "rail",
    )
    Column(
        modifier
            .width(width)
            .fillMaxHeight()
            .background(
                Brush.horizontalGradient(
                    0f to JbosPalette.Base.copy(alpha = if (expanded) 0.92f else 0.6f),
                    1f to JbosPalette.Base.copy(alpha = if (expanded) 0.7f else 0f),
                ),
            )
            .onFocusChanged { expanded = it.hasFocus }
            // Entering the rail from any direction lands on the current section.
            .focusProperties { enter = { requesters.getOrElse(selected) { FocusRequester.Default } } }
            .focusGroup()
            .padding(start = 32.dp, end = 12.dp, top = JbosSpacing.SafeVertical, bottom = JbosSpacing.SafeVertical),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (header != null) {
            Box(Modifier.padding(bottom = 12.dp)) { header(expanded) }
        } else {
            Text(
                if (expanded) "JBOS" else "J",
                style = JbosType.Headline,
                color = JbosPalette.Text,
                modifier = Modifier.padding(start = 12.dp, bottom = 18.dp),
            )
        }
        entries.forEachIndexed { i, entry ->
            RailItem(
                entry = entry,
                selected = i == selected,
                expanded = expanded,
                onClick = { onClickEntry(i) },
                modifier = Modifier
                    .focusRequester(requesters[i])
                    .focusProperties { right = contentEntry() }
                    .onFocusChanged { if (it.isFocused) onFocusEntry(i) },
            )
        }
        Spacer(Modifier.weight(1f))
        footer(expanded)
    }
}

@Composable
private fun RailItem(
    entry: RailEntry,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val p = focusProgress(focused)
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.height(40.dp).then(if (expanded) Modifier.fillMaxWidth() else Modifier.width(44.dp))
            .jbosFocus(JbosFocus.Surface, p, JbosShapes.Pill),
        shape = ClickableSurfaceDefaults.shape(JbosShapes.Pill),
        scale = ClickableSurfaceDefaults.scale(scale = 1f, focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected && expanded) Color.White.copy(alpha = 0.16f) else Color.Transparent,
            contentColor = if (selected) JbosPalette.Text else JbosPalette.Tertiary,
            focusedContainerColor = JbosPalette.Focus,
            focusedContentColor = JbosPalette.OnFocus,
        ),
    ) {
        Row(
            Modifier.fillMaxHeight().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(entry.icon, contentDescription = entry.label, modifier = Modifier.size(20.dp))
            if (expanded) {
                Text(entry.label, style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Clip)
            }
        }
        // Collapsed: a small dot marks the current section.
        if (selected && !expanded) {
            Box(
                Modifier.align(Alignment.CenterEnd).padding(end = 2.dp).size(4.dp).clip(JbosShapes.Pill).background(JbosPalette.Text),
            )
        }
    }
}
