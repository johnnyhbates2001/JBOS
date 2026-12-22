package dev.jbos.tv.ui.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.tv.material3.Text
import dev.jbos.data.repo.Reminder
import dev.jbos.data.repo.ReminderAlert
import androidx.compose.foundation.layout.FlowRow
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.data.log.JbosLog
import dev.jbos.tv.ui.components.ChannelLogo
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosType
import dev.jbos.tv.ui.common.Format
import kotlinx.coroutines.delay

/**
 * Pops up programmes as they start, and matches a few minutes before kick-off: reminders set by
 * hand, and (Settings → Home page) ones matching what you follow. One pop-up an event, however
 * many channels show it. Watch tunes the channel; Back or Not now closes it. Each shows once.
 * [watching]: the live channel playing now, which never pops up for itself.
 */
@Composable
fun ReminderHost(container: AppContainer, watching: Long?, onWatch: (Reminder) -> Unit) {
    var showing by remember { mutableStateOf<ReminderAlert?>(null) }
    val shown = remember { HashSet<String>() }
    val currentlyWatching by androidx.compose.runtime.rememberUpdatedState(watching)
    LaunchedEffect(Unit) {
        delay(FIRST_CHECK_MS) // let the app settle first
        while (true) {
            if (showing == null) {
                val due = runCatching { container.catalogRepository.dueReminders() }.getOrElse { emptyList() }
                val next = due.firstOrNull { alert ->
                    alert.keys.none { it in shown } && (listOf(alert.main) + alert.others).none { it.streamId == currentlyWatching }
                }
                if (next != null) {
                    shown += next.keys
                    JbosLog.i(TAG, "Reminder: an event is starting on ${1 + next.others.size} channel(s)" + if (next.main.kickoffMs != null) ", kick-off known" else "")
                    runCatching { container.catalogRepository.clearReminders(next.keys) }
                    showing = next
                }
            }
            delay(CHECK_EVERY_MS)
        }
    }
    showing?.let { alert ->
        LaunchedEffect(alert) {
            delay(SHOW_FOR_MS)
            if (showing == alert) showing = null
        }
        ReminderPopup(
            alert,
            onWatch = { channel -> showing = null; onWatch(channel) },
            onDismiss = { showing = null },
        )
    }
}

/**
 * "Kick-off at 16:30" (or "Starting at 20:00"): the event, its channel and time, with Watch
 * (focused), the other channels showing it, and Not now.
 */
@Composable
fun ReminderPopup(alert: ReminderAlert, onWatch: (Reminder) -> Unit, onDismiss: () -> Unit) {
    val reminder = alert.main
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // No dimming: it sits in a corner over whatever is on.
        (LocalView.current.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
        val watch = remember { FocusRequester() }
        Box(Modifier.fillMaxSize().padding(top = 40.dp, end = 48.dp), contentAlignment = Alignment.TopEnd) {
            Column(
                Modifier
                    .width(500.dp)
                    .background(JbosPalette.Panel.copy(alpha = 0.96f), JbosShapes.Panel)
                    .border(1.dp, JbosPalette.GlassStroke, JbosShapes.Panel)
                    .padding(22.dp),
            ) {
                val now = System.currentTimeMillis()
                val kickoff = reminder.kickoffMs
                Text(
                    when {
                        kickoff != null && kickoff > now -> "KICK-OFF AT ${Format.time(kickoff)}"
                        kickoff != null -> "KICKED OFF AT ${Format.time(kickoff)}"
                        reminder.startMs > now -> "STARTING AT ${Format.time(reminder.startMs)}"
                        else -> "STARTED AT ${Format.time(reminder.startMs)}"
                    },
                    style = JbosType.Meta.copy(letterSpacing = 0.12.em),
                    color = JbosPalette.Accent,
                )
                Spacer(Modifier.height(6.dp))
                Text(reminder.title, style = JbosType.Headline, color = JbosPalette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ChannelLogo(reminder.channelName, alert.logoUrl, Modifier.size(width = 40.dp, height = 24.dp))
                    Text(
                        "${reminder.channelName}  ·  ${Format.timeRange(reminder.startMs, reminder.stopMs)}",
                        style = JbosType.Body, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(18.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    JbosButton("Watch", onClick = { onWatch(reminder) }, icon = JbosIcons.Play, primary = true, modifier = Modifier.focusRequester(watch))
                    JbosButton("Not now", onClick = onDismiss)
                }
                if (alert.others.isNotEmpty()) {
                    Text("Also on", style = JbosType.Meta, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        alert.others.take(MAX_OTHERS).forEach { other ->
                            JbosButton(other.channelName, onClick = { onWatch(other) })
                        }
                    }
                }
            }
        }
        InitialFocus(watch)
    }
}

private const val TAG = "Reminders"
private const val FIRST_CHECK_MS = 5_000L
private const val CHECK_EVERY_MS = 20_000L
/** Left alone, it goes after this long. */
private const val SHOW_FOR_MS = 60_000L
/** Other channels offered, at most. */
private const val MAX_OTHERS = 4
