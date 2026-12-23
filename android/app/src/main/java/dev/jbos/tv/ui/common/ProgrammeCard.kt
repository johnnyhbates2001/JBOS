package dev.jbos.tv.ui.common

import dev.jbos.tv.ui.components.shownFocused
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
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
fun ProgrammeCard(
    hit: ProgrammeHit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    /** A reminder is set: a bell by its time. */
    reminded: Boolean = false,
) {
    val p = hit.programme
    val onNow = p.isOnAt(System.currentTimeMillis())
    val interaction = remember { MutableInteractionSource() }
    val focused = interaction.shownFocused()
    ArtCard(
        onClick = onClick,
        onLongClick = onLongClick,
        interaction = interaction,
        progress = focusProgress(focused),
        modifier = modifier.size(width = 260.dp, height = 112.dp).zIndex(if (focused) 1f else 0f),
    ) {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Text(
                programmeTimeLine(hit, onNow, reminded),
                style = JbosType.Meta,
                color = if (onNow) JbosPalette.Live else if (reminded) JbosPalette.Accent else JbosPalette.Secondary,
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

/** Reminders, for programme cards: which are set, and setting or clearing one with a toast. */
class ProgrammeReminders(val keys: Set<String>, private val toggleIt: (ProgrammeHit) -> Unit) {
    fun isSet(hit: ProgrammeHit): Boolean = reminderKey(hit) in keys
    /** Start times of the programmes on channel [channelId] with a reminder set. */
    fun startsOn(channelId: Long): Set<Long> = keys.mapNotNullTo(HashSet()) { key ->
        key.substringBefore(':').toLongOrNull()?.takeIf { it == channelId }?.let { key.substringAfter(':').toLongOrNull() }
    }
    fun toggle(hit: ProgrammeHit) = toggleIt(hit)
}

/** The key a reminder for [hit] is kept under (its channel and start). */
fun reminderKey(hit: ProgrammeHit): String = "${hit.channel.id}:${hit.programme.startMs}"

/**
 * Programme cards' reminders: OK on a programme that hasn't started sets one (it pops up as it
 * starts, wherever you are in the app); OK again clears it. [toast] says which.
 */
@Composable
fun rememberProgrammeReminders(toast: (String) -> Unit): ProgrammeReminders {
    val repo = LocalAppContainer.current.catalogRepository
    val saved by remember(repo) { repo.reminders().map { list -> list.map { it.key }.toSet() } }.collectAsState(initial = emptySet())
    // Presses not saved yet: OK twice in quick succession sets then clears, rather than setting twice.
    val pending = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    androidx.compose.runtime.LaunchedEffect(saved) { pending.keys.toList().forEach { k -> if ((k in saved) == pending[k]) pending.remove(k) } }
    val keys = saved + pending.filterValues { it }.keys - pending.filterValues { !it }.keys
    val scope = rememberCoroutineScope()
    val saving = remember { kotlinx.coroutines.sync.Mutex() } // in press order
    return remember(keys) {
        ProgrammeReminders(keys) { hit ->
            val key = reminderKey(hit)
            val on = !(pending[key] ?: (key in saved))
            pending[key] = on
            scope.launch {
                runCatching { saving.withLock { repo.setReminder(hit, on) } }.onFailure { if (pending[key] == on) pending.remove(key) }
            }
            toast(
                if (on) "🔔 Reminder set: ${hit.programme.title}, ${programmeWhen(hit.programme)} on ${hit.channel.name}"
                else "Reminder removed: ${hit.programme.title}",
            )
        }
    }
}

/**
 * A card's first line: "● Now, until 21:30", "Tomorrow 20:00 – 21:00", or for a match with a known
 * kick-off "● Now · kick-off 16:30" and "Sat kick-off 16:30"; a bell when a reminder is set.
 */
internal fun programmeTimeLine(hit: ProgrammeHit, onNow: Boolean, reminded: Boolean, now: Long = System.currentTimeMillis()): String {
    val p = hit.programme
    val kickoff = hit.kickoffMs
    val bell = if (reminded) "🔔 " else ""
    return when {
        onNow && kickoff != null && kickoff > now -> "● Now · kick-off ${Format.time(kickoff)}"
        onNow -> "● Now, until ${Format.time(p.stopMs)}"
        kickoff != null -> bell + (Format.relativeDay(kickoff)?.let { "$it " } ?: "") + "Kick-off ${Format.time(kickoff)}"
        else -> bell + (Format.relativeDay(p.startMs)?.let { "$it " } ?: "") + Format.timeRange(p.startMs, p.stopMs)
    }
}
