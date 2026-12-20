package dev.jbos.tv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.media3.common.C
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.ChannelLogo
import dev.jbos.tv.ui.components.GlassPanel
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIconButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.components.ListItem
import dev.jbos.tv.ui.components.LiveBadge
import dev.jbos.tv.ui.components.ProgressLine
import dev.jbos.tv.ui.components.clockTime
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType
import kotlinx.coroutines.delay

/** Darkens the bottom of the video so the glass bar reads on any picture. */
@Composable
fun PlayerScrim(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))))
}

/** The bottom glass bar, in the safe area. */
@Composable
private fun Bar(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    GlassPanel(
        modifier
            .fillMaxWidth()
            .padding(horizontal = JbosSpacing.SafeHorizontal, vertical = JbosSpacing.SafeVertical),
        strong = true,
    ) {
        Column(Modifier.padding(horizontal = 22.dp, vertical = 16.dp)) { content() }
    }
}

/**
 * Film bar: title, scrubber with elapsed / total time, transport controls and audio.
 * [primaryFocus] goes on Play/Pause.
 */
@Composable
fun FilmBar(
    state: PlayerUiState,
    vm: PlayerViewModel,
    primaryFocus: FocusRequester,
    onTracks: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            position = vm.player.currentPosition
            duration = vm.player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            delay(500)
        }
    }
    Bar(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(state.title, style = JbosType.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (duration > 0) {
                Text("${clock(duration - position)} left", style = JbosType.Meta, color = JbosPalette.Secondary)
            }
        }
        ProgressLine(
            if (duration > 0) position.toFloat() / duration else 0f,
            Modifier.padding(top = 12.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(clock(position), style = JbosType.Meta, color = JbosPalette.Secondary)
            Spacer(Modifier.weight(1f))
            Text(if (duration > 0) clock(duration) else "--:--", style = JbosType.Meta, color = JbosPalette.Secondary)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            JbosIconButton(JbosIcons.Rewind, "Back 10 seconds", onClick = { vm.seekBy(-10_000) })
            JbosIconButton(
                if (state.isPlaying) JbosIcons.Pause else JbosIcons.Play,
                if (state.isPlaying) "Pause" else "Play",
                onClick = vm::togglePlayPause,
                large = true,
                modifier = Modifier.focusRequester(primaryFocus),
            )
            JbosIconButton(JbosIcons.Forward, "Forward 30 seconds", onClick = { vm.seekBy(30_000) })
            Spacer(Modifier.weight(1f))
            JbosButton("Audio (${state.audioTracks.size})", onClick = onTracks, icon = JbosIcons.Audio)
        }
    }
}

/**
 * Live bar: channel, LIVE, now / next and position in the category. It flashes on every channel
 * change ([showActions] false); with the overlay open it adds Guide · Audio · Info.
 */
@Composable
fun LiveBar(
    state: PlayerUiState,
    showActions: Boolean,
    primaryFocus: FocusRequester,
    infoExpanded: Boolean,
    onGuide: () -> Unit,
    onTracks: () -> Unit,
    onInfo: () -> Unit,
    modifier: Modifier = Modifier,
    favourite: Boolean = false,
    onToggleFavourite: (() -> Unit)? = null,
) {
    val channel = state.channel ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(30_000)
        }
    }
    Bar(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ChannelLogo(channel.name, channel.logoUrl, Modifier.size(width = 72.dp, height = 44.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "),
                        style = JbosType.Headline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    LiveBadge()
                    if (favourite) Icon(JbosIcons.Star, contentDescription = "Favourite", modifier = Modifier.size(16.dp))
                }
                val current = state.now
                if (current != null) {
                    Text(
                        "${clockTime(current.startMs)} – ${clockTime(current.stopMs)}  ${current.title}",
                        style = JbosType.BodyStrong,
                        color = JbosPalette.Secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            state.channelPosition?.let { Text(it, style = JbosType.Meta, color = JbosPalette.Secondary) }
        }
        state.now?.let { current ->
            ProgressLine(current.progressAt(now), Modifier.padding(top = 10.dp), color = JbosPalette.Live)
        }
        state.next?.let { next ->
            Text(
                "Next  ${clockTime(next.startMs)}  ${next.title}",
                style = JbosType.Meta,
                color = JbosPalette.Tertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (infoExpanded) {
            Text(
                state.now?.description ?: "No programme information for this channel.",
                style = JbosType.Body,
                color = JbosPalette.Secondary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (showActions) {
            Row(
                Modifier.padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                JbosButton("Guide", onClick = onGuide, icon = JbosIcons.Guide, modifier = Modifier.focusRequester(primaryFocus))
                JbosButton("Audio (${state.audioTracks.size})", onClick = onTracks, icon = JbosIcons.Audio)
                JbosButton(if (infoExpanded) "Less" else "Info", onClick = onInfo, icon = JbosIcons.Info)
                if (onToggleFavourite != null) {
                    JbosButton(
                        if (favourite) "Unfavourite" else "Favourite",
                        onClick = onToggleFavourite,
                        icon = if (favourite) JbosIcons.Star else JbosIcons.StarOutline,
                    )
                }
                Spacer(Modifier.weight(1f))
                Text("Up / Down: change channel", style = JbosType.Meta, color = JbosPalette.Tertiary)
            }
        }
    }
}

/** Readable error with Retry focused and Back to leave. */
@Composable
fun PlayerErrorPanel(
    state: PlayerUiState,
    error: PlayerError,
    retryFocus: FocusRequester,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.75f)), contentAlignment = Alignment.Center) {
        GlassPanel(Modifier.widthIn(max = 560.dp), strong = true) {
            Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (state.isLive && state.channel != null) {
                    Text(state.channel.name, style = JbosType.RowHeader, color = JbosPalette.Secondary)
                    Spacer(Modifier.height(6.dp))
                }
                Text(error.title, style = JbosType.Headline, color = JbosPalette.Error)
                Spacer(Modifier.height(10.dp))
                Text(error.message, style = JbosType.Body, color = JbosPalette.Text, textAlign = TextAlign.Center)
                if (state.isLive) {
                    Spacer(Modifier.height(6.dp))
                    Text("Press Up / Down to try another channel.", style = JbosType.Meta, color = JbosPalette.Secondary)
                }
                Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    JbosButton("Retry", onClick = onRetry, icon = JbosIcons.Refresh, modifier = Modifier.focusRequester(retryFocus))
                    JbosButton("Back", onClick = onBack)
                }
            }
        }
    }
}

@Composable
fun AudioTrackDialog(
    options: List<AudioTrackOption>,
    onSelect: (AudioTrackOption) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        val selectedFocus = remember { FocusRequester() }
        val closeFocus = remember { FocusRequester() }
        GlassPanel(Modifier.width(440.dp).background(JbosPalette.Panel)) {
            Column(Modifier.padding(22.dp)) {
                Text("Audio", style = JbosType.Headline)
                Spacer(Modifier.height(12.dp))
                if (options.isEmpty()) {
                    Text("No selectable audio tracks for this stream.", style = JbosType.Body, color = JbosPalette.Secondary)
                    Spacer(Modifier.height(16.dp))
                    JbosButton("Close", onClick = onDismiss, modifier = Modifier.focusRequester(closeFocus))
                    InitialFocus(closeFocus)
                } else {
                    // Initial focus: the track that is currently playing.
                    val selectedIndex = options.indexOfFirst { it.selected }.coerceAtLeast(0)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        itemsIndexed(options) { index, option ->
                            ListItem(
                                onClick = { onSelect(option) },
                                selected = option.selected,
                                modifier = if (index == selectedIndex) Modifier.focusRequester(selectedFocus) else Modifier,
                            ) {
                                Text(if (option.selected) "✓" else "", style = JbosType.BodyStrong, modifier = Modifier.width(20.dp))
                                Text(option.label, style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    InitialFocus(selectedFocus)
                }
            }
        }
    }
}

fun clock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
