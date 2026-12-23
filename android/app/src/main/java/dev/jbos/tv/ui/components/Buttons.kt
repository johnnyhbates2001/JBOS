package dev.jbos.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.theme.JbosFocus
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType


/**
 * Glass at rest, white when focused (scale 1.08). [selected] marks the active choice of a group
 * (e.g. the live stream format) while focus is elsewhere.
 */
@Composable
fun JbosButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    /** Primary action: solid white-ish at rest, so it reads as the default. */
    primary: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused = interaction.shownFocused()
    val p = focusProgress(focused)
    LightSurface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier.jbosFocus(JbosFocus.Surface, p),
        shape = JbosShapes.Pill,
        pressedScale = 0.97f,
        containerColor = when {
            primary -> JbosPalette.Text.copy(alpha = 0.9f)
            selected -> Color.White.copy(alpha = 0.24f)
            else -> JbosPalette.GlassFill
        },
        contentColor = if (primary) JbosPalette.OnFocus else JbosPalette.Text,
        focusedContainerColor = JbosPalette.Focus,
        focusedContentColor = JbosPalette.OnFocus,
        disabledContainerColor = JbosPalette.GlassFill,
        disabledContentColor = JbosPalette.Tertiary,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) JbosPalette.Text else JbosPalette.GlassStroke),
    ) {
        Row(
            Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // The set option of a choice carries a tick, so it reads without colour or focus.
            val shown = icon ?: if (selected) JbosIcons.Check else null
            if (shown != null) Icon(shown, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text, style = JbosType.BodyStrong)
        }
    }
}

/** Round icon-only button (player controls). [label] is read by TalkBack and shown in tests. */
@Composable
fun JbosIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    /** On (a toggle that is set): an amber tint. */
    selected: Boolean = false,
    /** Focused, it widens into a pill that says [label]: for a page where a bare icon wouldn't say what it does. */
    labelOnFocus: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused = interaction.shownFocused()
    val p = focusProgress(focused)
    val size = if (large) 56.dp else 44.dp
    LightSurface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = (if (labelOnFocus && focused) modifier.height(size) else modifier.size(size)).jbosFocus(JbosFocus.Surface, p),
        shape = JbosShapes.Pill,
        pressedScale = 0.97f,
        containerColor = if (selected) JbosPalette.Accent.copy(alpha = 0.45f) else JbosPalette.GlassFill,
        contentColor = JbosPalette.Text,
        focusedContainerColor = JbosPalette.Focus,
        focusedContentColor = JbosPalette.OnFocus,
    ) {
        if (labelOnFocus && focused) {
            Row(
                Modifier.align(Alignment.Center).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(if (large) 28.dp else 22.dp))
                Text(label, style = JbosType.BodyStrong, maxLines = 1)
            }
        } else {
            Icon(icon, contentDescription = label, modifier = Modifier.align(Alignment.Center).size(if (large) 28.dp else 22.dp))
        }
    }
}

/** Category / filter chip. Selected: brighter glass; focused: white. */
@Composable
fun Pill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused = interaction.shownFocused()
    val p = focusProgress(focused)
    LightSurface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.jbosFocus(JbosFocus.Surface, p),
        shape = JbosShapes.Pill,
        pressedScale = 0.97f,
        containerColor = if (selected) Color.White.copy(alpha = 0.22f) else JbosPalette.GlassFill,
        contentColor = if (selected) JbosPalette.Text else JbosPalette.Secondary,
        focusedContainerColor = JbosPalette.Focus,
        focusedContentColor = JbosPalette.OnFocus,
    ) {
        Text(
            text,
            style = if (selected) JbosType.BodyStrong else JbosType.Body,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
        )
    }
}

/**
 * A horizontal row of [Pill]s, e.g. categories. Focusing a pill selects it (content follows
 * focus, as with tvOS tabs). Re-entering the row lands on the selected pill.
 * [itemModifier] lets the screen attach entry points (e.g. to the selected pill).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun <T> PillRow(
    items: List<T>,
    key: (T) -> Any,
    label: (T) -> String,
    selectedKey: Any?,
    onFocused: (T) -> Unit,
    onClick: (T) -> Unit,
    modifier: Modifier = Modifier,
    itemModifier: @Composable (item: T, selected: Boolean) -> Modifier = { _, _ -> Modifier },
    contentPadding: PaddingValues = PaddingValues(horizontal = JbosSpacing.XL, vertical = 8.dp),
) {
    val selectedEntry = rememberEntryFocus()
    LazyRow(
        state = rememberLazyListState(),
        // Entering the row lands on the selected pill. (Not focusRestorer: see FocusMemory.)
        modifier = modifier.focusProperties { enter = { selectedEntry.orDefault() } },
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(items, key = { _, it -> key(it) }) { _, item ->
            val isSelected = key(item) == selectedKey
            Pill(
                text = label(item),
                selected = isSelected,
                onClick = { onClick(item) },
                modifier = Modifier
                    .onFocusChanged { if (it.isFocused) onFocused(item) }
                    .entryFocus(selectedEntry, active = isSelected)
                    .then(itemModifier(item, isSelected)),
            )
        }
    }
}

/**
 * A tab (seasons): plain text at rest, the selected one brighter with an accent underline;
 * focused, a white pill like every other focus in JBOS.
 */
@Composable
fun JbosTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused = interaction.shownFocused()
    val p = focusProgress(focused)
    LightSurface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.jbosFocus(JbosFocus.Surface, p),
        shape = JbosShapes.Pill,
        pressedScale = 0.97f,
        containerColor = Color.Transparent,
        contentColor = if (selected) JbosPalette.Text else JbosPalette.Secondary,
        focusedContainerColor = JbosPalette.Focus,
        focusedContentColor = JbosPalette.OnFocus,
    ) {
        androidx.compose.foundation.layout.Column(
            Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text, style = if (selected) JbosType.BodyStrong else JbosType.Body, maxLines = 1)
            androidx.compose.foundation.layout.Box(
                Modifier.padding(top = 3.dp).size(width = 22.dp, height = 3.dp)
                    .background(if (selected && !focused) JbosPalette.Accent else Color.Transparent, JbosShapes.Pill),
            )
        }
    }
}
