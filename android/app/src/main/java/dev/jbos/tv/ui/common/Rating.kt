package dev.jbos.tv.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jbos.data.repo.RatePrompt
import dev.jbos.data.repo.Thumb
import dev.jbos.data.repo.TraktRepository
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.guide.ChannelMenu
import dev.jbos.tv.ui.guide.ChannelMenuAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What a film or show is called on Trakt's side: its provider name, year and TMDB id. */
data class RatedTitle(val name: String, val year: Int?, val tmdbId: Long?)

/**
 * 👍 / 👎 for one film ([kind] "movie") or show ("show") on its page (TODO 26): the profile's
 * rating on Trakt, changing it, and the question asked after the player when it's nearly done.
 * Does nothing unless the profile is signed in to Trakt.
 */
class TraktRating(
    private val trakt: TraktRepository?,
    private val scope: CoroutineScope,
    private val kind: String,
    private val contentId: Long,
    /** The title, once the page knows it. */
    private val title: suspend () -> RatedTitle?,
) {
    /** Whether the profile in use is signed in to Trakt. */
    val signedIn: StateFlow<Boolean> = (trakt?.connectedAs?.map { it != null } ?: flowOf(false))
        .stateIn(scope, SharingStarted.Eagerly, false)

    private val _thumb = MutableStateFlow<Thumb?>(null)
    val thumb: StateFlow<Thumb?> = _thumb.asStateFlow()

    /** The question for this page, when the player just closed on it nearly done. */
    val prompt: StateFlow<RatePrompt?> = (trakt?.ratePrompt?.map { p -> p?.takeIf { it.kind == kind && it.contentId == contentId } } ?: flowOf(null))
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** Reads the profile's rating from Trakt. */
    fun refresh() {
        val trakt = trakt ?: return
        scope.launch {
            val t = title() ?: return@launch
            _thumb.value = runCatching { trakt.thumbOf(kind, t.name, t.year, t.tmdbId) }.getOrNull()
        }
    }

    /** Rates it, or takes the rating off ([thumb] null). */
    fun rate(thumb: Thumb?) {
        val trakt = trakt ?: return
        _thumb.value = thumb
        scope.launch {
            val t = title() ?: return@launch
            trakt.rate(kind, t.name, t.year, t.tmdbId, thumb)
        }
    }

    /** The question's answer: 👍, 👎, or not now ([thumb] null, never a 👎). */
    fun answer(thumb: Thumb?) {
        val p = prompt.value
        trakt?.clearRatePrompt()
        if (thumb == null || p == null) return
        _thumb.value = thumb
        trakt?.rate(p.kind, p.name, p.year, p.tmdbId, thumb)
    }
}

/** 👍 and 👎 buttons: pressing the chosen one again takes the rating off. Nothing unless signed in to Trakt. */
@Composable
fun RatingButtons(rating: TraktRating, onRated: (String) -> Unit) {
    val signedIn by rating.signedIn.collectAsStateWithLifecycle()
    val thumb by rating.thumb.collectAsStateWithLifecycle()
    if (!signedIn) return
    JbosButton("👍", selected = thumb == Thumb.UP, onClick = {
        val next = if (thumb == Thumb.UP) null else Thumb.UP
        rating.rate(next)
        onRated(if (next == null) "Rating taken off Trakt" else "👍 Rated on Trakt")
    })
    JbosButton("👎", selected = thumb == Thumb.DOWN, onClick = {
        val next = if (thumb == Thumb.DOWN) null else Thumb.DOWN
        rating.rate(next)
        onRated(if (next == null) "Rating taken off Trakt" else "👎 Rated on Trakt")
    })
}

/** "Did you like it?" after the player, when there is a question for this page. Skipping is "not now". */
@Composable
fun RatePromptDialog(rating: TraktRating, onRated: (String) -> Unit) {
    val prompt by rating.prompt.collectAsStateWithLifecycle()
    val p = prompt ?: return
    val what = if (p.kind == "show") "this show" else "it"
    ChannelMenu(
        name = "Did you like $what? Your rating goes to Trakt.",
        actions = listOf(
            ChannelMenuAction("👍  Liked it") { rating.answer(Thumb.UP); onRated("👍 Rated on Trakt") },
            ChannelMenuAction("👎  Not for me") { rating.answer(Thumb.DOWN); onRated("👎 Rated on Trakt") },
            ChannelMenuAction("Not now") { rating.answer(null) },
        ),
        onDismiss = { rating.answer(null) },
    )
}
