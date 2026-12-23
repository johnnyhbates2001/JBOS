package dev.jbos.tv.ui.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import dev.jbos.tv.ui.common.tryRequestFocus
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jbos.domain.CatalogItem
import dev.jbos.domain.Movie
import dev.jbos.domain.rules.DisplayTitle
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.MetaRow
import dev.jbos.tv.ui.common.TitleArt
import dev.jbos.tv.ui.common.qualityBadges
import dev.jbos.tv.ui.components.ArtFallback
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.components.artRequest
import dev.jbos.tv.ui.components.artScrim
import dev.jbos.tv.ui.components.bottomScrim
import dev.jbos.tv.ui.theme.JbosMotion
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosType
import kotlinx.coroutines.delay

/**
 * Home's banner: a few titles in turn, each with its backdrop (slowly zooming), its logo or
 * name, a line of facts, the start of its plot, and Play / Details. It moves on by itself every
 * few seconds while focus is elsewhere; with focus on it, Right from the last button steps on
 * through the titles (round to the first), and Left from the first goes to the rail. Dots show
 * where you are.
 *
 * [primary] and [secondary] carry the buttons' focus modifiers from Home (restore and entry).
 */
@Composable
fun HomeHero(
    slides: List<HeroSlide>,
    art: Map<String, HeroArt>,
    index: Int,
    onIndex: (Int) -> Unit,
    onLoad: (HeroSlide) -> Unit,
    onPlay: (HeroSlide) -> Unit,
    onDetails: (HeroSlide) -> Unit,
    primary: Modifier,
    secondary: Modifier,
    modifier: Modifier = Modifier,
    height: Dp = 284.dp,
    /** True while the viewer is moving around Home: the slow zoom pauses, so it never competes with that for the GPU. */
    moving: () -> Boolean = { false },
) {
    if (slides.isEmpty()) return
    val at = index.coerceIn(0, slides.lastIndex)
    val slide = slides[at]
    var focused by remember { mutableStateOf(false) }
    val primaryFocus = remember { FocusRequester() }

    // This slide's art, and the next one's, so it's ready when the banner turns.
    LaunchedEffect(slide.key, slides.size) {
        onLoad(slide)
        if (slides.size > 1) onLoad(slides[(at + 1) % slides.size])
    }
    // Whether any of the banner shows: scrolled away, it neither turns nor zooms. Each of those
    // redraws the screen on every frame, and the rows the user is moving through would pay for it.
    var onScreen by remember { mutableStateOf(true) }
    // Turn over by itself, but never under the user's focus.
    LaunchedEffect(at, focused, slides.size, onScreen) {
        if (!JbosMotion.ambient || focused || !onScreen || slides.size < 2) return@LaunchedEffect
        delay(JbosMotion.HeroSlideMs)
        onIndex((at + 1) % slides.size)
    }

    val context = LocalContext.current
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(JbosShapes.Panel)
            .background(JbosPalette.Panel)
            .onFocusChanged { focused = it.hasFocus }
            // Bounds in the window are clipped by the scrolling page: empty once scrolled out of view.
            .onGloballyPositioned { onScreen = it.boundsInWindow().height > 1f },
    ) {
        Crossfade(slide.key, Modifier.fillMaxSize(), animationSpec = tween(JbosMotion.CrossfadeMs * 2), label = "hero") { key ->
            val s = slides.firstOrNull { it.key == key } ?: return@Crossfade
            val a = art[key]
            val zoom = remember(key) { Animatable(1f) }
            LaunchedEffect(key) {
                if (!JbosMotion.ambient) return@LaunchedEffect
                // Paused while moving or out of view (collectLatest cancels the running zoom where it is), then on from there.
                snapshotFlow { moving() || !onScreen }.collectLatest { busy ->
                    if (busy) return@collectLatest
                    val left = (ZOOM_TO - zoom.value) / (ZOOM_TO - 1f)
                    zoom.animateTo(ZOOM_TO, tween((ZOOM_MS * left).toInt().coerceAtLeast(1), easing = LinearEasing))
                }
            }
            val image = a?.backdropUrl ?: s.item.posterUrl
            Box(Modifier.fillMaxSize()) {
                if (image != null) {
                    AsyncImage(
                        model = artRequest(context, image),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value },
                    )
                } else {
                    ArtFallback(DisplayTitle.of(s.item.name), Modifier.fillMaxSize(), large = true, showTitle = false)
                }
                Box(Modifier.fillMaxSize().background(artScrim()))
                Box(Modifier.fillMaxSize().background(bottomScrim()))
            }
        }

        val a = art[slide.key]
        val isMovie = slide.item is Movie
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 32.dp, end = 32.dp, bottom = 22.dp).widthIn(max = 640.dp),
        ) {
            Text(
                slide.kicker.uppercase(),
                style = JbosType.Meta.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp),
                color = JbosPalette.Accent,
            )
            TitleArt(
                DisplayTitle.of(slide.item.name),
                a?.logoUrl,
                Modifier.padding(top = 6.dp),
                maxLogoHeight = 72.dp,
                textStyle = JbosType.Hero.copy(fontSize = 40.sp, lineHeight = 46.sp),
            )
            val facts = listOfNotNull(
                (a?.year ?: (slide.item as? CatalogItem)?.year)?.toString(),
                a?.durationSecs?.takeIf { it > 0 }?.let(Format::duration),
                (slide.item as? CatalogItem)?.rating?.takeIf { it > 0 }?.let { "★ %.1f".format(it) },
                a?.genre?.split(',')?.take(2)?.joinToString(", ") { it.trim() }?.ifBlank { null },
            )
            MetaRow(facts, if (isMovie) qualityBadges(slide.item.name) else emptyList(), Modifier.padding(top = 8.dp))
            a?.plot?.let {
                Text(
                    it,
                    style = JbosType.Body,
                    color = JbosPalette.Secondary,
                    maxLines = if (a.logoUrl == null && slide.item.name.length > 28) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Right from the last button: the next title (round to the first). Left from the first
                // button always goes on to the rail, as everywhere else on Home.
                val next: Modifier = Modifier.onPreviewKeyEvent { e ->
                    if (e.key != Key.DirectionRight || slides.size < 2) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyDown) {
                        val to = (at + 1) % slides.size
                        // From Details to a show, which has no Details: onto its one button first, so focus
                        // is never left on a button that has gone.
                        if (isMovie && slides[to].item !is Movie) primaryFocus.tryRequestFocus()
                        onIndex(to)
                    }
                    true
                }
                // One button for both (Play, or See episodes for a show: its page picks the episode),
                // so turning from a film to a show, or back, keeps focus on it.
                JbosButton(
                    if (isMovie) "Play" else "See episodes",
                    icon = JbosIcons.Play,
                    primary = true,
                    onClick = { if (isMovie) onPlay(slide) else onDetails(slide) },
                    modifier = primary.focusRequester(primaryFocus).then(if (isMovie) Modifier else next),
                )
                if (isMovie) JbosButton("Details", icon = JbosIcons.Info, onClick = { onDetails(slide) }, modifier = secondary.then(next))
            }
        }

        if (slides.size > 1) Dots(slides.size, at, Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 38.dp))
    }
}

/** Where the banner is: one dot per title, the current one long and amber. */
@Composable
private fun Dots(count: Int, current: Int, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val width by animateDpAsState(if (i == current) 22.dp else 8.dp, tween(JbosMotion.CrossfadeMs), label = "dot")
            Box(
                Modifier
                    .width(width)
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(if (i == current) JbosPalette.Accent else JbosPalette.Text.copy(alpha = 0.35f)),
            )
        }
    }
}


private const val ZOOM_TO = 1.06f
private val ZOOM_MS = JbosMotion.HeroSlideMs + 2_000
