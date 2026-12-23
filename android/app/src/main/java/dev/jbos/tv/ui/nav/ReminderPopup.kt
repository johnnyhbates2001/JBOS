package dev.jbos.tv.ui.nav

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Text
import dev.jbos.data.log.JbosLog
import dev.jbos.data.repo.Reminder
import dev.jbos.data.repo.ReminderAlert
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.ChannelLogo
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosType
import kotlinx.coroutines.delay

/**
 * Pops up programmes as they start, and matches a few minutes before kick-off: reminders set by
 * hand, and (Settings → Home page) ones matching what you follow. One pop-up an event, however
 * many channels show it. Watch tunes the channel; Back or Not now closes it. Each shows once.
 * [watching]: the live channel on screen now, which never pops up for itself; read at each check,
 * so zapping recomposes nothing. [playing]: something is on full screen, so it is a small banner
 * that soon goes, not a card.
 */
@Composable
fun ReminderHost(
    container: AppContainer,
    watching: () -> Long?,
    playing: Boolean,
    /** Signing in or syncing: nothing pops up (reminders wait). */
    held: Boolean = false,
    onWatch: (Reminder) -> Unit,
) {
    var showing by remember { mutableStateOf<ReminderAlert?>(null) }
    val shown = remember { HashSet<String>() }
    val currentlyWatching by rememberUpdatedState(watching)
    val isHeld by rememberUpdatedState(held)
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    // Only while the app is on screen: behind another app or the TV's screensaver a reminder would
    // be used up unseen, and then show late, on coming back.
    LaunchedEffect(lifecycle) {
        delay(FIRST_CHECK_MS) // let the app settle first
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                if (showing == null && !isHeld) {
                    val onScreen = currentlyWatching()
                    val due = runCatching { container.catalogRepository.dueReminders() }.getOrElse { emptyList() }
                    val next = due.firstOrNull { alert ->
                        alert.keys.none { it in shown } && (listOf(alert.main) + alert.others).none { it.streamId == onScreen }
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
    }
    showing?.let { alert ->
        LaunchedEffect(alert, playing) {
            // Counted only while on screen: one that went out of sight gets its full time on coming back.
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                delay(if (playing) BANNER_FOR_MS else SHOW_FOR_MS)
                if (showing == alert) showing = null
            }
        }
        ReminderPopup(
            alert,
            compact = playing,
            onWatch = { channel -> showing = null; onWatch(channel) },
            onDismiss = { showing = null },
        )
    }
}

/**
 * The event, its channel and when, with Watch focused. [compact]: a slim banner over whatever is
 * playing (Watch, or Back to carry on), gone in [BANNER_FOR_MS]; otherwise a card with Not now
 * and the other channels showing it.
 */
@Composable
fun ReminderPopup(alert: ReminderAlert, onWatch: (Reminder) -> Unit, onDismiss: () -> Unit, compact: Boolean = false) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // No dimming: it sits in a corner over whatever is on.
        (LocalView.current.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
        val watch = remember { FocusRequester() }
        // "In 4 min" stays right while it's up.
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { delay(CLOCK_TICK_MS); now = System.currentTimeMillis() } }
        Box(Modifier.fillMaxSize().padding(top = 36.dp, end = 48.dp), contentAlignment = Alignment.TopEnd) {
            if (compact) ReminderBanner(alert, now, watch, onWatch) else ReminderCard(alert, now, watch, onWatch, onDismiss)
        }
        InitialFocus(watch)
    }
}

@Composable
private fun ReminderCard(alert: ReminderAlert, now: Long, watch: FocusRequester, onWatch: (Reminder) -> Unit, onDismiss: () -> Unit) {
    val reminder = alert.main
    Column(
        Modifier
            .width(440.dp)
            .clip(JbosShapes.Panel)
            .background(Brush.verticalGradient(listOf(JbosPalette.PanelHigh, JbosPalette.Panel)), JbosShapes.Panel)
            .border(1.dp, JbosPalette.GlassStroke, JbosShapes.Panel),
    ) {
        // A strip of the accent colour across the top: it's a reminder, not an error or a menu.
        Box(Modifier.fillMaxWidth().height(4.dp).background(JbosPalette.Accent))
        Column(Modifier.padding(start = 26.dp, end = 26.dp, top = 20.dp, bottom = 24.dp)) {
            Eyebrow(reminderWhen(reminder, now))
            Spacer(Modifier.height(12.dp))
            Text(reminder.title, style = JbosType.Headline, color = JbosPalette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LogoTile(reminder.channelName, alert.logoUrl, width = 76, height = 46)
                Column {
                    Text(reminder.channelName, style = JbosType.BodyStrong, color = JbosPalette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Format.timeRange(reminder.startMs, reminder.stopMs), style = JbosType.Meta, color = JbosPalette.Secondary)
                }
            }
            Spacer(Modifier.height(22.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                JbosButton("Watch", onClick = { onWatch(reminder) }, icon = JbosIcons.Play, primary = true, modifier = Modifier.focusRequester(watch))
                JbosButton("Not now", onClick = onDismiss)
            }
            if (alert.others.isNotEmpty()) {
                Box(Modifier.padding(top = 20.dp, bottom = 12.dp).fillMaxWidth().height(1.dp).background(JbosPalette.GlassStroke))
                Text("ALSO ON", style = JbosType.Meta.copy(letterSpacing = 0.12.em), color = JbosPalette.Tertiary, modifier = Modifier.padding(bottom = 10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    alert.others.take(MAX_OTHERS).forEach { other ->
                        JbosButton(other.channelName, onClick = { onWatch(other) })
                    }
                }
            }
        }
    }
}

/** One line over the picture: logo, when and what, Watch. A bar along the bottom runs down to when it goes. */
@Composable
internal fun ReminderBanner(alert: ReminderAlert, now: Long, watch: FocusRequester, onWatch: (Reminder) -> Unit) {
    val reminder = alert.main
    val left = remember { Animatable(1f) }
    LaunchedEffect(Unit) { left.animateTo(0f, tween(BANNER_FOR_MS.toInt(), easing = LinearEasing)) }
    Column(
        Modifier
            .width(640.dp)
            .clip(JbosShapes.Panel)
            .background(JbosPalette.Panel.copy(alpha = 0.94f), JbosShapes.Panel)
            .border(1.dp, JbosPalette.GlassStroke, JbosShapes.Panel),
    ) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LogoTile(reminder.channelName, alert.logoUrl, width = 64, height = 40)
            Column(Modifier.weight(1f)) {
                Text(reminderWhen(reminder, now), style = JbosType.Meta.copy(letterSpacing = 0.1.em), color = JbosPalette.Accent, maxLines = 1)
                Text(reminder.title, style = JbosType.BodyStrong, color = JbosPalette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val more = if (alert.others.isEmpty()) "" else "  ·  also on ${alert.others.size} more"
                Text("${reminder.channelName}$more  ·  Back to carry on", style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            JbosButton("Watch", onClick = { onWatch(reminder) }, icon = JbosIcons.Play, primary = true, modifier = Modifier.focusRequester(watch))
        }
        // Drawn, not sized: the bar shrinks every frame for [BANNER_FOR_MS] over the playing video, and
        // reading [left] only while drawing spares a recomposition and relayout of the banner each frame.
        Spacer(Modifier.fillMaxWidth().height(3.dp).drawBehind { drawRect(JbosPalette.Accent, size = size.copy(width = size.width * left.value)) })
    }
}

@Composable
private fun Eyebrow(text: String) {
    Text(
        text,
        style = JbosType.Meta.copy(letterSpacing = 0.12.em),
        color = JbosPalette.Accent,
        modifier = Modifier.clip(JbosShapes.Pill).background(JbosPalette.Accent.copy(alpha = 0.14f)).padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

/** The channel's logo as the guide shows it (most are drawn for a dark background), else its initials. */
@Composable
private fun LogoTile(name: String, logoUrl: String?, width: Int, height: Int) {
    ChannelLogo(name, logoUrl, Modifier.size(width.dp, height.dp))
}

/** "KICK-OFF IN 4 MIN · 16:30", "STARTING NOW · 20:00", "KICKED OFF AT 16:30". */
internal fun reminderWhen(r: Reminder, now: Long): String {
    val kickoff = r.kickoffMs
    val at = kickoff ?: r.startMs
    val clock = Format.time(at)
    val mins = ((at - now + 59_999) / 60_000).toInt()
    return when {
        mins >= 1 -> (if (kickoff != null) "KICK-OFF IN " else "STARTS IN ") + "$mins MIN  ·  $clock"
        at > now - 60_000 -> (if (kickoff != null) "KICKING OFF NOW" else "STARTING NOW") + "  ·  $clock"
        else -> (if (kickoff != null) "KICKED OFF AT " else "STARTED AT ") + clock
    }
}

private const val TAG = "Reminders"
private const val FIRST_CHECK_MS = 5_000L
private const val CHECK_EVERY_MS = 20_000L
/** Left alone, the card goes after this long… */
private const val SHOW_FOR_MS = 60_000L
/** …and the banner over something playing after this. */
private const val BANNER_FOR_MS = 15_000L
private const val CLOCK_TICK_MS = 15_000L
/** Other channels offered, at most. */
private const val MAX_OTHERS = 4
