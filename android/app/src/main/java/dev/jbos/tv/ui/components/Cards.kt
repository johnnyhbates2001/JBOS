package dev.jbos.tv.ui.components

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.NativeKeyEvent
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.focusable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.tv.material3.LocalContentColor
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Brush
import dev.jbos.domain.rules.DisplayTitle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.graphics.drawable.toBitmap
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import coil3.compose.AsyncImagePainter
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.jbos.tv.ui.theme.JbosFocus
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosType

/**
 * The shared card body: a clipped card that lifts, scales, casts a shadow and shows a sheen when
 * focused, with a thin white ring that marks focus even on dark artwork. Select clicks it (a short
 * press dips it), holding Select long-clicks it.
 *
 * Built from plain modifiers rather than tv-material's Surface, which draws every card through an
 * offscreen layer and runs its own scale and z-order animations: in a full grid that was a render
 * target switch per card per frame on the Stick's GPU, and a lot of composition per card.
 */
@Composable
internal fun ArtCard(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    interaction: MutableInteractionSource,
    progress: State<Float>,
    modifier: Modifier,
    /** False when [content] always covers the card (a photo or its fallback): the card colour under it is then not painted. */
    filled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val press = remember { Animatable(1f) }
    val longClicked = remember { booleanArrayOf(false) }
    val click by rememberUpdatedState(onClick)
    val longClick by rememberUpdatedState(onLongClick)
    Box(
        modifier
            .jbosFocus(JbosFocus.Card, progress, JbosShapes.CardRadius)
            .onFocusChanged { if (!it.isFocused && press.value != 1f) scope.launch { press.snapTo(1f) } }
            .onKeyEvent { e ->
                val key = e.nativeKeyEvent
                if (key.keyCode !in SelectKeys) return@onKeyEvent false
                when (key.action) {
                    NativeKeyEvent.ACTION_DOWN -> when (key.repeatCount) {
                        0 -> scope.launch { press.animateTo(PRESSED_SCALE, tween(PRESS_MS)) }
                        1 -> longClick?.let {
                            longClicked[0] = true
                            scope.launch { press.animateTo(1f, tween(PRESS_MS)) }
                            it()
                        }
                    }
                    NativeKeyEvent.ACTION_UP ->
                        if (longClicked[0]) longClicked[0] = false
                        else {
                            scope.launch { press.animateTo(1f, tween(PRESS_MS)) }
                            click()
                        }
                }
                true
            }
            .focusable(interactionSource = interaction)
            .semantics(mergeDescendants = true) {
                onClick { click(); true }
                onLongClick { longClick?.let { it(); true } ?: false }
            }
            .graphicsLayer {
                val s = press.value
                scaleX = s
                scaleY = s
                shape = JbosShapes.Card
                clip = true
            }
            .then(if (filled) Modifier.background(JbosPalette.PanelHigh) else Modifier),
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalContentColor provides JbosPalette.Secondary) {
            Box(Modifier.fillMaxSize().sheen(progress).focusRing(progress)) { content() }
        }
    }
}

/** The focus ring, inside the card's edge, fading in with [progress]. */
private fun Modifier.focusRing(progress: State<Float>): Modifier = drawWithContent {
    drawContent()
    val p = progress.value
    if (p > 0f) {
        val w = FOCUS_RING.toPx()
        val r = JbosShapes.CardRadius.toPx() - w / 2f
        drawRoundRect(
            JbosPalette.Focus,
            topLeft = Offset(w / 2f, w / 2f),
            size = Size(size.width - w, size.height - w),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(w),
            alpha = p.coerceAtMost(1f),
        )
    }
}

private val SelectKeys = intArrayOf(NativeKeyEvent.KEYCODE_DPAD_CENTER, NativeKeyEvent.KEYCODE_ENTER, NativeKeyEvent.KEYCODE_NUMPAD_ENTER)
private const val PRESSED_SCALE = 0.97f
private const val PRESS_MS = 90
private val FOCUS_RING = 2.dp

/**
 * A photo ([url], cropped to fill). Until it is up, a flat panel colour, painted at draw time so
 * nothing is composed for it; [fallback] is composed only when there is no photo to wait for (no
 * [url], a failed load, or one still loading after [FALLBACK_AFTER_MS]). Composing a designed
 * fallback in every card that scrolled in, to throw it away a frame later when the photo came out
 * of memory, was most of a grid row's cost on the Stick.
 */
@Composable
fun PhotoOver(url: String?, modifier: Modifier = Modifier.fillMaxSize(), contentDescription: String? = null, fallback: @Composable () -> Unit) {
    if (url == null) { fallback(); return }
    // Loading -> Up (from memory: no fade) or Fading (Coil fades in what it fetched) -> Up; or Failed.
    val phase = remember(url) { mutableStateOf(PhotoPhase.Loading) }
    LaunchedEffect(phase.value) {
        when (phase.value) {
            PhotoPhase.Loading -> { delay(FALLBACK_AFTER_MS); phase.value = PhotoPhase.Slow }
            PhotoPhase.Fading -> { delay(PHOTO_FADE_MS); phase.value = PhotoPhase.Up }
            else -> Unit
        }
    }
    val p = phase.value
    if (p == PhotoPhase.Slow || p == PhotoPhase.Failed) fallback()
    AsyncImage(
        model = photoModel(url),
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier.drawBehind {
            val now = phase.value
            if (now == PhotoPhase.Loading || now == PhotoPhase.Fading) drawRect(JbosPalette.PanelHigh)
        },
        onState = { state ->
            phase.value = when (state) {
                is AsyncImagePainter.State.Success ->
                    if (state.result.dataSource == coil3.decode.DataSource.MEMORY_CACHE) PhotoPhase.Up else PhotoPhase.Fading
                is AsyncImagePainter.State.Error -> PhotoPhase.Failed
                else -> if (phase.value == PhotoPhase.Slow) PhotoPhase.Slow else PhotoPhase.Loading
            }
        },
    )
}

private enum class PhotoPhase { Loading, Slow, Fading, Up, Failed }

/** Coil's fade-in (its default, 200 ms), with a frame or two to spare. */
private const val PHOTO_FADE_MS = 250L

/** How long a photo may keep loading before the card shows its designed fallback instead of a plain panel. */
private const val FALLBACK_AFTER_MS = 1_500L

/**
 * Drawn in the card until (or if never) the artwork loads: a gradient of the title's own colours
 * (the same title always gets the same ones) with the title set large at the bottom, so a film
 * without a poster still looks designed. Also the card's text for tests and TalkBack.
 */
@Composable
fun ArtFallback(title: String, modifier: Modifier = Modifier, year: Int? = null, large: Boolean = false) {
    val colors = remember(title) { fallbackColors(title) }
    Box(modifier.fillMaxSize().background(Brush.linearGradient(colors))) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))))
        Column(Modifier.align(Alignment.BottomStart).padding(if (large) 14.dp else 10.dp)) {
            Text(
                title,
                style = if (large) JbosType.Headline else JbosType.BodyStrong,
                color = JbosPalette.Text,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (year != null) Text(year.toString(), style = JbosType.Meta, color = JbosPalette.Secondary)
        }
    }
}

/** Two deep colours from [title]: hue from its hash, the second hue a little round the wheel. */
private fun fallbackColors(title: String): List<Color> {
    val hue = ((title.hashCode().toLong() and 0x7fffffff) % 360).toFloat()
    return listOf(Color.hsv(hue, 0.55f, 0.42f), Color.hsv((hue + 40f) % 360f, 0.65f, 0.16f))
}

/**
 * 2:3 poster. [title] is the provider's name: the card shows it cleaned (DisplayTitle), under the
 * poster when [showTitle] (grids with a header for the focused title leave it out).
 */
@Composable
fun PosterCard(
    title: String,
    imageUrl: String?,
    onClick: () -> Unit,
    /** Holding Select. */
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    progress: Float? = null,
    showTitle: Boolean = true,
    onFocused: () -> Unit = {},
    /** Drawn over the artwork: a favourite star, a move marker. */
    badges: @Composable BoxScope.() -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    androidx.compose.runtime.LaunchedEffect(focused) { if (focused) onFocused() }
    val p = focusProgress(focused)
    val shown = remember(title) { DisplayTitle.of(title) }
    val year = remember(title) { DisplayTitle.year(title) }
    Column(modifier.zIndex(if (focused) 1f else 0f).then(if (width != null) Modifier.width(width) else Modifier)) {
        ArtCard(onClick, onLongClick, interaction, p, Modifier.fillMaxWidth().aspectRatio(2f / 3f), filled = false) {
            PhotoOver(imageUrl, contentDescription = shown) { ArtFallback(shown, year = year) }
            if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).padding(8.dp))
            badges()
        }
        if (showTitle) {
            Text(
                shown,
                style = JbosType.Meta,
                color = if (focused) JbosPalette.Text else JbosPalette.Secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp).captionDrop(p),
            )
        }
    }
}

/** 16:9 card for Continue watching: artwork, progress line, title (cleaned, unless a logo card) and a meta line. */
@Composable
fun LandscapeCard(
    title: String,
    imageUrl: String?,
    onClick: () -> Unit,
    /** Holding Select. */
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    width: Dp = 208.dp,
    subtitle: String? = null,
    progress: Float? = null,
    /** The image is a channel logo: shown whole in the middle of the card rather than cropped to fill it. */
    isLogo: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val p = focusProgress(focused)
    val shown = remember(title, isLogo) { if (isLogo) title else DisplayTitle.of(title) }
    Column(modifier.width(width).zIndex(if (focused) 1f else 0f)) {
        ArtCard(onClick, onLongClick, interaction, p, Modifier.fillMaxWidth().aspectRatio(16f / 9f), filled = isLogo) {
            if (isLogo) {
                ChannelLogo(title, imageUrl, Modifier.align(Alignment.Center).fillMaxSize().padding(horizontal = 36.dp, vertical = 22.dp))
            } else {
                PhotoOver(imageUrl) { ArtFallback(shown) }
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
            if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).padding(10.dp))
        }
        Text(
            shown,
            style = JbosType.BodyStrong,
            color = if (focused) JbosPalette.Text else JbosPalette.Secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp).captionDrop(p),
        )
        if (subtitle != null) {
            Text(subtitle, style = JbosType.Meta, color = JbosPalette.Tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.captionDrop(p))
        }
    }
}

/** Initials for channels without a logo, e.g. "BBC One" -> "BO". */
fun monogram(name: String): String =
    name.split(' ', '|', '-', ':').filter { it.isNotBlank() && it[0].isLetterOrDigit() }
        .take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "TV" }

/**
 * Channel logo, never cropped or stretched: the whole image fills as much of the box as its own
 * shape allows. A panel with the channel's initials shows until it loads, and stays when there
 * is no logo or it fails; a loaded logo has no panel behind it (TODO 45).
 * Without [placeholder] the box stays empty instead, for places that show the name beside it.
 */
@Composable
fun ChannelLogo(name: String, logoUrl: String?, modifier: Modifier = Modifier, placeholder: Boolean = true) {
    var loaded by remember(logoUrl) { mutableStateOf(false) }
    Box(
        modifier.clip(JbosShapes.Small).then(if (loaded || !placeholder) Modifier else Modifier.background(JbosPalette.PanelHigh)),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded && placeholder) Text(monogram(name), style = JbosType.BodyStrong, color = JbosPalette.Secondary)
        if (logoUrl != null) {
            AsyncImage(
                model = logoUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onState = { loaded = it is AsyncImagePainter.State.Success },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** A favourite / recent channel on Home: logo, name and what's on now. */
@Composable
fun ChannelTile(
    name: String,
    logoUrl: String?,
    onClick: () -> Unit,
    /** Holding Select. */
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    number: Int? = null,
    nowTitle: String? = null,
    nowProgress: Float? = null,
    width: Dp = 168.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val p = focusProgress(focused)
    Column(modifier.width(width).zIndex(if (focused) 1f else 0f)) {
        ArtCard(onClick, onLongClick, interaction, p, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            Column(Modifier.fillMaxSize().padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChannelLogo(name, logoUrl, Modifier.size(width = 48.dp, height = 30.dp))
                    if (number != null) Text(number.toString(), style = JbosType.Meta, color = JbosPalette.Tertiary)
                }
                Box(Modifier.weight(1f))
                Text(name, style = JbosType.BodyStrong, color = JbosPalette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (nowProgress != null) ProgressLine(nowProgress, Modifier.padding(top = 4.dp), color = JbosPalette.Live)
            }
        }
        Text(
            nowTitle ?: " ",
            style = JbosType.Meta,
            color = if (focused) JbosPalette.Text else JbosPalette.Secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp).captionDrop(p),
        )
    }
}

/**
 * The small live preview on Home: [preview] is the video (or a still) for the last channel,
 * with the channel and programme over it.
 */
@Composable
fun LivePreviewTile(
    channelName: String,
    onClick: () -> Unit,
    /** Holding Select. */
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    nowTitle: String? = null,
    nowProgress: Float? = null,
    width: Dp = 300.dp,
    onFocusChanged: (Boolean) -> Unit = {},
    preview: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    androidx.compose.runtime.LaunchedEffect(focused) { onFocusChanged(focused) }
    val p = focusProgress(focused)
    Column(modifier.width(width).zIndex(if (focused) 1f else 0f)) {
        ArtCard(onClick, onLongClick, interaction, p, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            preview()
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f))))
            LiveBadge(Modifier.align(Alignment.TopStart).padding(10.dp))
            Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                Text(channelName, style = JbosType.BodyStrong, color = JbosPalette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (nowTitle != null) Text(nowTitle, style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (nowProgress != null) ProgressLine(nowProgress, Modifier.padding(top = 6.dp), color = JbosPalette.Live)
            }
        }
    }
}

/** Another installed app (apps row): its TV banner, or icon + name. */
@Composable
fun AppTile(
    label: String,
    banner: Drawable?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    width: Dp = 144.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val p = focusProgress(focused)
    val bitmap = remember(banner) { banner?.let { runCatching { it.toBitmap(320, 180).asImageBitmap() }.getOrNull() } }
    Column(modifier.width(width).zIndex(if (focused) 1f else 0f)) {
        ArtCard(onClick, null, interaction, p, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            if (bitmap != null) {
                Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    val tint = if (focused) JbosPalette.Text else JbosPalette.Secondary
                    if (icon != null) Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                    Text(label, style = JbosType.Meta, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Text(
            label,
            style = JbosType.Meta,
            color = if (focused) JbosPalette.Text else JbosPalette.Secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp).captionDrop(p).height(18.dp),
        )
    }
}

/** "New" in a white pill at a poster's top left: the series has episodes the user hasn't seen listed. */
@Composable
fun BoxScope.NewEpisodesBadge() {
    Text(
        "NEW",
        style = JbosType.Meta,
        color = JbosPalette.Base,
        modifier = Modifier
            .align(Alignment.TopStart)
            .padding(6.dp)
            .background(JbosPalette.Text, JbosShapes.Pill)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}
