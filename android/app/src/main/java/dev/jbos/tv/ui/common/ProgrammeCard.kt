package dev.jbos.tv.ui.common

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Text
import dev.jbos.data.repo.ProgrammeHit
import dev.jbos.domain.EpgProgramme
import dev.jbos.tv.ui.components.ArtCard
import dev.jbos.tv.ui.components.ChannelLogo
import dev.jbos.tv.ui.components.focusProgress
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosType

/** "now, until 21:30", "at 20:00" or "Tomorrow at 20:00". */
fun programmeWhen(p: EpgProgramme, now: Long = System.currentTimeMillis()): String {
    if (p.isOnAt(now)) return "now, until ${Format.time(p.stopMs)}"
    return (Format.relativeDay(p.startMs)?.let { "$it " } ?: "") + "at ${Format.time(p.startMs)}"
}

/** What a toast says for a programme that isn't on yet. */
fun programmeLater(hit: ProgrammeHit): String = "${hit.programme.title} is on ${hit.channel.name} ${programmeWhen(hit.programme)}"

/** A guide programme: when (red while on now), its title, and the channel. */
@Composable
fun ProgrammeCard(hit: ProgrammeHit, onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null) {
    val p = hit.programme
    val onNow = p.isOnAt(System.currentTimeMillis())
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    ArtCard(
        onClick = onClick,
        onLongClick = onLongClick,
        interaction = interaction,
        progress = focusProgress(focused),
        modifier = modifier.size(width = 260.dp, height = 112.dp).zIndex(if (focused) 1f else 0f),
    ) {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Text(
                if (onNow) "● Now, until ${Format.time(p.stopMs)}" else (Format.relativeDay(p.startMs)?.let { "$it " } ?: "") + Format.timeRange(p.startMs, p.stopMs),
                style = JbosType.Meta,
                color = if (onNow) JbosPalette.Live else JbosPalette.Secondary,
                maxLines = 1,
            )
            Text(p.title, style = JbosType.BodyStrong, color = JbosPalette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChannelLogo(hit.channel.name, hit.channel.logoUrl, Modifier.size(width = 36.dp, height = 22.dp))
                Text(hit.channel.name, style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
