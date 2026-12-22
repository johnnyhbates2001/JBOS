package dev.jbos.tv.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import dev.jbos.data.repo.CastMember
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.tv.ui.components.photoModel
import dev.jbos.tv.ui.components.BlurredBackdrop
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.artRequest
import dev.jbos.tv.ui.components.focusProgress
import dev.jbos.tv.ui.components.jbosFocus
import dev.jbos.tv.ui.components.monogram
import dev.jbos.tv.ui.theme.JbosFocus
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType

/*
 * The parts film and show pages share: full-bleed artwork, the title (as TMDB's logo when there
 * is one), a meta line with quality badges, a plot that opens in full, the cast with photos, and
 * section headers for the rows below.
 */

/**
 * Full-bleed artwork behind a detail page: the backdrop, sharp, else the poster blurred with the
 * poster itself on the right. Scrims fade it into the background behind the text (left and
 * bottom); [dim] darkens it further as the page scrolls down to the rows.
 */
@Composable
fun DetailArt(backdropUrl: String?, posterUrl: String?, dim: Float = 0f) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize()) {
        if (backdropUrl != null) {
            AsyncImage(model = artRequest(context, backdropUrl), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            BlurredBackdrop(posterUrl, dim = 0.35f)
            if (posterUrl != null) {
                AsyncImage(
                    model = photoModel(posterUrl),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 96.dp).size(width = 220.dp, height = 330.dp).clip(JbosShapes.Panel),
                )
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to JbosPalette.Base.copy(alpha = 0.95f),
                    0.42f to JbosPalette.Base.copy(alpha = 0.7f),
                    0.75f to JbosPalette.Base.copy(alpha = 0.15f),
                    1f to Color.Transparent,
                ),
            ),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.5f to Color.Transparent, 1f to JbosPalette.Base)))
        if (dim > 0f) Box(Modifier.fillMaxSize().background(JbosPalette.Base.copy(alpha = dim.coerceIn(0f, 0.9f))))
    }
}

/**
 * The title as TMDB's logo artwork when there is one (what makes a streaming page look
 * finished), else set large. The text stays in the tree either way, for TalkBack and tests.
 */
@Composable
fun TitleArt(title: String, logoUrl: String?, modifier: Modifier = Modifier, maxLogoHeight: Dp = 120.dp, textStyle: androidx.compose.ui.text.TextStyle = JbosType.Hero) {
    var logoShown by remember(logoUrl) { mutableStateOf(false) }
    Box(modifier) {
        if (logoUrl != null) {
            AsyncImage(
                model = logoUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomStart,
                onState = { logoShown = it is AsyncImagePainter.State.Success },
                modifier = Modifier.widthIn(max = 460.dp).heightIn(max = maxLogoHeight),
            )
        }
        Text(
            title,
            style = textStyle,
            color = if (logoShown) Color.Transparent else JbosPalette.Text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = if (logoShown) Modifier.height(1.dp) else Modifier,
        )
    }
}

/** "2024 · 1h 54m · ★ 7.8 · Drama" with quality badges after it. */
@Composable
fun MetaRow(parts: List<String>, badges: List<String> = emptyList(), modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (parts.isNotEmpty()) {
            Text(parts.joinToString("  ·  "), style = JbosType.BodyStrong, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
        badges.forEach { QualityBadge(it) }
    }
}

/** A small outlined badge: "4K", "HD", "CAM". */
@Composable
fun QualityBadge(text: String) {
    Text(
        text,
        style = JbosType.Meta,
        color = if (text == "CAM") JbosPalette.Error else JbosPalette.Text,
        modifier = Modifier
            .border(1.dp, JbosPalette.Text.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

private val uhd = Regex("""(?i)(?<![A-Za-z0-9])(4K|UHD|2160P)(?![A-Za-z0-9])""")
private val fullHd = Regex("""(?i)(?<![A-Za-z0-9])(FHD|1080P|FULL ?HD)(?![A-Za-z0-9])""")
private val hd = Regex("""(?i)(?<![A-Za-z0-9])(HD|720P)(?![A-Za-z0-9])""")
private val cam = Regex("""(?i)(?<![A-Za-z0-9])(CAM|TS|HDCAM)(?![A-Za-z0-9])""")
private val hdr = Regex("""(?i)(?<![A-Za-z0-9])(HDR10\+?|HDR|DV|DOLBY ?VISION)(?![A-Za-z0-9])""")

/** What a copy's name says of its picture: 4K / HD, HDR, or that it is a cinema recording. */
fun qualityBadges(name: String): List<String> {
    val tags = TitleDedupe.versionLabel(name).orEmpty() + " " + name
    return buildList {
        when {
            uhd.containsMatchIn(tags) -> add("4K")
            fullHd.containsMatchIn(tags) || hd.containsMatchIn(tags) -> add("HD")
        }
        if (hdr.containsMatchIn(tags)) add("HDR")
        if (cam.containsMatchIn(TitleDedupe.versionLabel(name).orEmpty())) add("CAM")
    }
}

/** Who directed or created it: TMDB's names, else the provider's unless it lists studios. */
fun directorLine(provider: String?, fromTmdb: List<String>): String? =
    fromTmdb.takeIf { it.isNotEmpty() }?.joinToString(", ")
        ?: provider?.takeIf { it.isNotBlank() && !studio.containsMatchIn(it) }

private val studio = Regex("""(?i)\b(pictures|films?|studios?|entertainment|productions?|media|television|distribution|releasing)\b""")

/**
 * The plot, cut to [maxLines], focusable: OK opens it in full with the credits. Focus shows as a
 * soft glass panel rather than a white one, since it is text to read rather than an action.
 */
@Composable
fun ExpandablePlot(text: String, title: String, modifier: Modifier = Modifier, maxLines: Int = 3, credits: List<Pair<String, String>> = emptyList()) {
    var open by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = { open = true },
        interactionSource = interaction,
        modifier = modifier.offset(x = (-10).dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = JbosPalette.Text,
            focusedContainerColor = JbosPalette.GlassFill,
            focusedContentColor = JbosPalette.Text,
        ),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(text, style = JbosType.Body.copy(fontSize = JbosType.Body.fontSize * 1.07f), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
            if (focused) Text("OK for more", style = JbosType.Meta, color = JbosPalette.Accent, modifier = Modifier.padding(top = 4.dp))
        }
    }
    if (open) TextDialog(title, text, credits) { open = false }
}

/** A title's plot in full, with its credits, over the page. Back or Close closes it. */
@Composable
fun TextDialog(title: String, body: String, credits: List<Pair<String, String>> = emptyList(), onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val close = remember { FocusRequester() }
        InitialFocus(close, key = title)
        Column(
            Modifier.widthIn(max = 720.dp).background(JbosPalette.Panel, RoundedCornerShape(16.dp)).padding(28.dp),
        ) {
            Text(title, style = JbosType.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Column(Modifier.padding(top = 12.dp).heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                Text(body, style = JbosType.Body.copy(fontSize = JbosType.Body.fontSize * 1.07f), color = JbosPalette.Text)
                credits.forEach { (label, value) ->
                    Row(Modifier.padding(top = 12.dp)) {
                        Text("$label  ", style = JbosType.BodyStrong, color = JbosPalette.Secondary)
                        Text(value, style = JbosType.Body, color = JbosPalette.Secondary)
                    }
                }
            }
            JbosButton("Close", onClick = onDismiss, modifier = Modifier.padding(top = 20.dp).focusRequester(close))
        }
    }
}

/** A row's title on a detail page or Home. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(text, style = JbosType.RowHeader, color = JbosPalette.Text, modifier = modifier.padding(start = JbosSpacing.SafeHorizontal, bottom = 10.dp))
}

/**
 * The cast: round photos (initials until one loads, or without one) with the name and part.
 * Each is focusable, so the page scrolls down to the row and along it.
 */
@Composable
fun CastRow(cast: List<CastMember>, modifier: Modifier = Modifier) {
    if (cast.isEmpty()) return
    Column(modifier) {
        SectionHeader("Cast")
        LazyRow(
            contentPadding = PaddingValues(horizontal = JbosSpacing.SafeHorizontal, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            items(cast, key = { it.name + "|" + it.role }) { person -> CastCard(person) }
        }
    }
}

@Composable
private fun CastCard(person: CastMember) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val p = focusProgress(focused)
    Column(Modifier.width(96.dp).zIndex(if (focused) 1f else 0f), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = {},
            interactionSource = interaction,
            modifier = Modifier.size(84.dp).jbosFocus(JbosFocus.Surface, p, CircleShape),
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = ClickableSurfaceDefaults.colors(containerColor = JbosPalette.PanelHigh, focusedContainerColor = JbosPalette.PanelHigh),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, JbosPalette.Focus), shape = CircleShape),
            ),
        ) {
            PersonPhoto(person)
        }
        Text(person.name, style = JbosType.Meta, color = if (focused) JbosPalette.Text else JbosPalette.Secondary, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        person.role?.let {
            Text(it, style = JbosType.Meta, color = JbosPalette.Tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@Composable
private fun BoxScope.PersonPhoto(person: CastMember) {
    Text(monogram(person.name), style = JbosType.Headline, color = JbosPalette.Secondary, modifier = Modifier.align(Alignment.Center))
    if (person.photoUrl != null) {
        AsyncImage(model = photoModel(person.photoUrl), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape))
    }
}

/** Space under a detail page's last row, so it can scroll clear of the screen's bottom edge. */
@Composable
fun PageEnd() = Spacer(Modifier.height(48.dp))

/** Left goes nowhere from here: for the first chip of a row, so Left doesn't jump up a row. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.stopLeft(): Modifier = focusProperties { left = FocusRequester.Cancel }
