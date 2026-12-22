package dev.jbos.tv.ui.search

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jbos.data.repo.SearchResults
import dev.jbos.domain.Channel
import dev.jbos.domain.Movie
import dev.jbos.domain.Series
import dev.jbos.domain.rules.DisplayTitle
import dev.jbos.tv.ui.components.photoModel
import dev.jbos.tv.ui.components.ArtFallback
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosType

private val PadKey = 44.dp
private val PadGap = 6.dp
private const val PAD_COLUMNS = 6

/** The docked keypad's width: six keys and their gaps. */
val KeypadWidth: Dp = PadKey * PAD_COLUMNS + PadGap * (PAD_COLUMNS - 1)

/**
 * Search's own keypad, beside the results: A–Z then 0–9 in rows of six, and Space, Delete and
 * Clear. Each key types straight into the search, so results change as you go. Right from the
 * last key of a row goes to the results ([results]).
 */
@Composable
fun SearchKeypad(
    value: String,
    onChange: (String) -> Unit,
    first: FocusRequester,
    results: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val keys = remember { ('a'..'z').map { it.toString() } + ('1'..'9').map { it.toString() } + "0" }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(PadGap)) {
        keys.chunked(PAD_COLUMNS).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(PadGap)) {
                row.forEachIndexed { c, key ->
                    PadKey(
                        key.uppercase(),
                        onClick = { onChange(value + key) },
                        modifier = Modifier
                            .then(if (r == 0 && c == 0) Modifier.focusRequester(first) else Modifier)
                            .then(if (c == PAD_COLUMNS - 1) Modifier.focusProperties { right = results } else Modifier),
                    )
                }
            }
        }
        val third = PadKey * 2 + PadGap
        Row(horizontalArrangement = Arrangement.spacedBy(PadGap)) {
            PadKey("␣", onClick = { if (value.isNotEmpty() && !value.endsWith(" ")) onChange("$value ") }, width = third)
            PadKey("⌫", onClick = { onChange(value.dropLast(1)) }, width = third)
            PadKey("Clear", onClick = { onChange("") }, width = third, modifier = Modifier.focusProperties { right = results })
        }
    }
}

@Composable
private fun PadKey(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = PadKey) {
    Surface(
        onClick = onClick,
        modifier = modifier.width(width).height(PadKey),
        shape = ClickableSurfaceDefaults.shape(JbosShapes.Small),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = JbosPalette.GlassFill,
            contentColor = JbosPalette.Text,
            focusedContainerColor = JbosPalette.Focus,
            focusedContentColor = JbosPalette.OnFocus,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, style = JbosType.BodyStrong, maxLines = 1)
        }
    }
}

/**
 * The best match: a film or show whose name starts with what was typed, else a channel whose
 * name has it, else the first result of any kind. Null when there are none to show.
 */
internal fun topResult(r: SearchResults): Any? {
    val q = r.query.trim().lowercase()
    fun starts(name: String) = DisplayTitle.of(name).lowercase().startsWith(q)
    return r.movies.firstOrNull { starts(it.name) }
        ?: r.series.firstOrNull { starts(it.name) }
        ?: r.channels.firstOrNull { it.name.lowercase().contains(q) }
        ?: r.movies.firstOrNull()
        ?: r.series.firstOrNull()
        ?: r.channels.firstOrNull()
}

/** The top result, large: its art, name and what it is. OK opens (or plays) it. */
@Composable
fun TopResultCard(item: Any, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val (title, facts, art, isLogo) = when (item) {
        is Movie -> TopFacts(DisplayTitle.of(item.name), listOfNotNull("Film", item.year?.toString(), item.rating?.takeIf { it > 0 }?.let { "★ %.1f".format(it) }), item.posterUrl, false)
        is Series -> TopFacts(DisplayTitle.of(item.name), listOfNotNull("TV show", item.year?.toString(), item.rating?.takeIf { it > 0 }?.let { "★ %.1f".format(it) }), item.posterUrl, false)
        is Channel -> TopFacts(item.name, listOfNotNull("Live channel", item.number?.let { "No. $it" }), item.logoUrl, true)
        else -> return
    }
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(JbosShapes.Panel),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = JbosPalette.GlassFill,
            contentColor = JbosPalette.Text,
            focusedContainerColor = JbosPalette.Focus,
            focusedContentColor = JbosPalette.OnFocus,
        ),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val artModifier = Modifier
                .width(if (isLogo) 160.dp else 84.dp)
                .aspectRatio(if (isLogo) 16f / 9f else 2f / 3f)
                .clip(RoundedCornerShape(8.dp))
            Box(artModifier) {
                if (!isLogo) ArtFallback(title, Modifier.fillMaxSize())
                if (art != null) {
                    AsyncImage(
                        model = if (isLogo) art else photoModel(art),
                        contentDescription = null,
                        contentScale = if (isLogo) ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().then(if (isLogo) Modifier.padding(10.dp) else Modifier),
                    )
                }
            }
            Column(Modifier.padding(start = 20.dp).weight(1f)) {
                Text(
                    "TOP RESULT",
                    style = JbosType.Meta.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp),
                    color = if (focused) JbosPalette.OnFocus.copy(alpha = 0.7f) else JbosPalette.Accent,
                )
                Text(title, style = JbosType.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                Text(
                    facts.joinToString("  ·  "),
                    style = JbosType.Meta,
                    color = if (focused) JbosPalette.OnFocus.copy(alpha = 0.7f) else JbosPalette.Secondary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

private data class TopFacts(val title: String, val facts: List<String>, val art: String?, val isLogo: Boolean)
