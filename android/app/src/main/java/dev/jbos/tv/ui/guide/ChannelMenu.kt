package dev.jbos.tv.ui.guide

import dev.jbos.data.log.JbosLog
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import dev.jbos.tv.ui.components.rowSecondary
import dev.jbos.tv.ui.components.KeyboardHost
import dev.jbos.tv.ui.components.JbosInputField
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import dev.jbos.data.repo.EpgRepository
import dev.jbos.data.repo.GuideLink
import dev.jbos.domain.Channel
import dev.jbos.domain.ChannelList
import dev.jbos.domain.rules.GuideMatcher
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.ListItem
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One entry of the channel menu. */
data class ChannelMenuAction(val label: String, val onClick: () -> Unit)

/**
 * Hold OK (or ☰) on a channel in the guide: Favourites, Move (inside Favourites), Guide data…
 * and anything else passed in [actions]. Focus starts on the first action.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChannelMenu(name: String, actions: List<ChannelMenuAction>, onDismiss: () -> Unit, dismissLabel: String = "Cancel") {
    Dialog(onDismissRequest = onDismiss) {
        val first = remember { FocusRequester() }
        InitialFocus(first, key = name)
        Column(
            Modifier
                .widthIn(min = 360.dp, max = 760.dp)
                .background(JbosPalette.Panel, RoundedCornerShape(16.dp))
                .padding(24.dp),
        ) {
            Text(name, style = JbosType.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                actions.forEachIndexed { i, action ->
                    JbosButton(action.label, onClick = action.onClick, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier)
                }
                JbosButton(dismissLabel, onClick = onDismiss)
            }
        }
    }
}

/** Says where a channel's guide data comes from. */
fun GuideLink.describe(): String = when (source) {
    GuideLink.Source.PROVIDER -> "From the provider: " + (displayName ?: guideId)
    GuideLink.Source.AUTOMATIC -> "Matched by name: " + (displayName ?: guideId)
    GuideLink.Source.MANUAL -> if (guideId == null) "No guide data (chosen by hand)" else "Chosen by hand: " + (displayName ?: guideId)
    GuideLink.Source.NONE -> "No guide data"
}

private const val GUIDE_TAG = "GuideData"

/**
 * "Guide data…": shows where [channel]'s programmes come from, and lets the viewer pick another
 * channel of the guide feed, turn the guide off for it, or go back to automatic. [onDone] gets a
 * short message for a toast.
 */
@Composable
fun GuideDataDialog(
    channel: Channel,
    epg: EpgRepository,
    /** Outlives the dialog, which closes as soon as a choice is made. */
    scope: CoroutineScope,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var link by remember { mutableStateOf<GuideLink?>(null) }
    var linkFailed by remember { mutableStateOf(false) }
    var feedSize by remember { mutableStateOf<Int?>(null) }
    var query by remember { mutableStateOf(GuideMatcher.cleanName(channel.name)) }
    var results by remember { mutableStateOf<List<GuideMatcher.FeedChannel>>(emptyList()) }
    LaunchedEffect(channel.id) {
        runCatching { epg.guideLink(channel.id) }.onSuccess { link = it }.onFailure { linkFailed = true; JbosLog.w(GUIDE_TAG, "Couldn't read a channel's guide link", it) }
        // -1: couldn't tell (not the same as not downloaded).
        feedSize = runCatching { epg.feedChannelCount() }.getOrDefault(-1)
    }
    LaunchedEffect(query) {
        delay(250) // type a few letters before searching
        results = runCatching { epg.searchFeedChannels(query) }.getOrDefault(emptyList())
    }
    fun choose(guideId: String?, message: String) {
        onDone(message)
        scope.launch {
            runCatching { epg.setGuideByHand(channel.id, guideId) }.onFailure {
                JbosLog.w(GUIDE_TAG, "Couldn't save a channel's guide", it)
                onDone("Couldn't change the guide for ${channel.name}. Try again")
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
      KeyboardHost {
       Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val searchFocus = remember { FocusRequester() }
        InitialFocus(searchFocus)
        Column(
            Modifier
                .width(820.dp)
                .background(JbosPalette.Panel, RoundedCornerShape(16.dp))
                .padding(24.dp),
        ) {
            Text("Guide data · ${channel.name}", style = JbosType.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Text(link?.describe() ?: if (linkFailed) "Couldn't tell where this channel's guide comes from." else "…", style = JbosType.Body, color = JbosPalette.Secondary)
            Spacer(Modifier.height(14.dp))
            JbosInputField(
                value = query,
                onValueChange = { query = it },
                label = "Search the guide's channels",
                placeholder = "Press OK to type",
                doneLabel = "Search",
                onDone = { focusManager.moveFocus(FocusDirection.Down) },
                modifier = Modifier.fillMaxWidth().focusRequester(searchFocus),
            )
            Spacer(Modifier.height(10.dp))
            when {
                feedSize == 0 -> Text(
                    "The guide's channel list isn't downloaded yet. Update the guide from Settings, then try again.",
                    style = JbosType.Body,
                    color = JbosPalette.Secondary,
                )
                feedSize == -1 -> Text("Couldn't read the guide's channel list. Try again in a moment.", style = JbosType.Body, color = JbosPalette.Secondary)
                results.isEmpty() -> Text("No guide channels match. Try fewer words.", style = JbosType.Body, color = JbosPalette.Secondary)
                else -> LazyColumn(Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(results, key = { it.id }) { feed ->
                        val current = link?.guideId == feed.id
                        ListItem(onClick = { choose(feed.id, "${channel.name} now uses ${feed.displayName ?: feed.id}. Updating the guide…") }, selected = current) {
                            Text(if (current) "✓" else "", modifier = Modifier.width(24.dp))
                            Text(feed.displayName ?: feed.id, style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(feed.id, style = JbosType.Meta, color = rowSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
                        }
                    }
                }
            }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                JbosButton("No guide data", onClick = { choose(null, "No guide data for ${channel.name}") })
                if (link?.source == GuideLink.Source.MANUAL || linkFailed) {
                    JbosButton("Back to automatic", onClick = {
                        onDone("${channel.name}: guide data back to automatic. Updating the guide…")
                        scope.launch {
                            runCatching { epg.clearGuideByHand(channel.id) }.onFailure {
                                JbosLog.w(GUIDE_TAG, "Couldn't clear a channel's guide", it)
                                onDone("Couldn't change the guide for ${channel.name}. Try again")
                            }
                        }
                    })
                }
                JbosButton("Cancel", onClick = onDismiss)
            }
        }
       }
      }
    }
}

/**
 * "Add to list…": the user's lists, ✓ for those holding the channel (OK adds or removes it), and
 * a box to make a new list with it.
 */
@Composable
fun ListPickerDialog(
    channelName: String,
    lists: List<ChannelList>,
    inLists: Set<Long>,
    onToggle: (ChannelList, add: Boolean) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var newName by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val first = remember { FocusRequester() }
        InitialFocus(first)
        Column(
            Modifier
                .width(640.dp)
                .background(JbosPalette.Panel, RoundedCornerShape(16.dp))
                .padding(24.dp),
        ) {
            Text("Add $channelName to a list", style = JbosType.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            if (lists.isEmpty()) {
                Text("You have no lists yet. Name one below, such as Football or Kids.", style = JbosType.Body, color = JbosPalette.Secondary)
            } else {
                LazyColumn(Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(lists, key = { it.id }) { list ->
                        val member = list.id in inLists
                        ListItem(
                            onClick = { onToggle(list, !member) },
                            selected = member,
                            modifier = if (list == lists.first()) Modifier.focusRequester(first) else Modifier,
                        ) {
                            Text(if (member) "✓" else "", modifier = Modifier.width(24.dp))
                            Text(list.name, style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("${list.channelCount}", style = JbosType.Meta, color = rowSecondary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { M3Text("New list") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.moveFocus(FocusDirection.Down) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = JbosPalette.Text,
                    unfocusedTextColor = JbosPalette.Text,
                    focusedBorderColor = JbosPalette.Focus,
                    unfocusedBorderColor = JbosPalette.PanelHigh,
                    focusedLabelColor = JbosPalette.Focus,
                    unfocusedLabelColor = JbosPalette.Secondary,
                    cursorColor = JbosPalette.Text,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (lists.isEmpty()) Modifier.focusRequester(first) else Modifier)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionDown -> { focusManager.moveFocus(FocusDirection.Down); true }
                            Key.DirectionUp -> { focusManager.moveFocus(FocusDirection.Up); true }
                            else -> false
                        }
                    },
            )
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                JbosButton("Make list", onClick = { if (newName.isNotBlank()) onCreate(newName.trim()) }, enabled = newName.isNotBlank())
                JbosButton("Cancel", onClick = onDismiss)
            }
        }
    }
}
