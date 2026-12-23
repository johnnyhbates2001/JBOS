package dev.jbos.tv.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.window.DialogProperties
import dev.jbos.tv.ui.components.rowSecondary
import dev.jbos.tv.ui.components.EdgeMarginScroll
import dev.jbos.tv.ui.components.KeyboardHost
import dev.jbos.tv.ui.components.KeyboardKind
import dev.jbos.tv.ui.components.JbosInputField
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import dev.jbos.tv.ui.components.ListItem
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.window.Dialog
import dev.jbos.domain.ChannelList
import dev.jbos.tv.ui.common.InitialFocus
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import dev.jbos.data.repo.GuideState
import dev.jbos.domain.AccountStatus
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.SubtitleLanguage
import dev.jbos.domain.rules.CategoryFormat
import dev.jbos.tv.BuildConfig
import dev.jbos.tv.sync.NightlySync
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.Format
import androidx.compose.ui.text.style.TextOverflow
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.components.GlassPanel
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType
import dev.jbos.xtream.LiveFormat
import dev.jbos.domain.rules.Profile
import dev.jbos.domain.rules.Profiles
import dev.jbos.tv.ui.profiles.ProfileAvatar
import dev.jbos.tv.ui.profiles.ProfilesViewModel

/**
 * Settings, in two panes: its pages on the left (Account, Profiles, Trakt, Home page, Live TV,
 * Catalog, Playback, About), the chosen page's settings on the right. Moving onto a page shows
 * it; Right (or OK) goes into it and Left comes back. It takes no initial focus of its own:
 * focus stays on the rail until Right, which lands on the page last shown.
 */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(
    entry: EntryFocus,
    onChangeAccount: () -> Unit,
    onResync: () -> Unit,
    onManageCategories: (ContentType) -> Unit,
    onSignedOut: () -> Unit,
    /** Focus went back to the button that opened another screen. */
    onFocusRestored: () -> Unit = {},
) {
    val vm = jbosViewModel {
        SettingsViewModel(
            accountRepository, settingsStore, catalogRepository, epgRepository,
            applyNightlySync = { enabled -> NightlySync.apply(app, enabled) },
            library = libraryRepository,
        )
    }
    val channelLists by vm.channelLists.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf<ChannelList?>(null) }
    val follows by vm.follows.collectAsStateWithLifecycle()
    val remindFollows by vm.remindFollows.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val homeRows by vm.homeRows.collectAsStateWithLifecycle()
    val navigationSounds by vm.navigationSounds.collectAsStateWithLifecycle()
    val autoplayNext by vm.autoplayNext.collectAsStateWithLifecycle()
    val autoSkipIntros by vm.autoSkipIntros.collectAsStateWithLifecycle()
    var addingFollow by remember { mutableStateOf(false) }
    val nightlySync by vm.nightlySync.collectAsStateWithLifecycle()
    val lastBackgroundSync by vm.lastBackgroundSync.collectAsStateWithLifecycle()
    val creds by vm.credentials.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val liveFormat by vm.liveFormat.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle()
    val livePreviews by vm.livePreviews.collectAsStateWithLifecycle()
    val matchFrameRate by vm.matchFrameRate.collectAsStateWithLifecycle()
    val stripPrefixes by vm.stripPrefixes.collectAsStateWithLifecycle()
    val hiddenFormats by vm.hiddenFormats.collectAsStateWithLifecycle()
    val hideSeparators by vm.hideSeparators.collectAsStateWithLifecycle()
    val hideDeadChannels by vm.hideDeadChannels.collectAsStateWithLifecycle()
    val providerCategories by vm.providerCategories.collectAsStateWithLifecycle()
    val guideState by vm.guideState.collectAsStateWithLifecycle()
    val guideUpdatedAt by vm.guideUpdatedAt.collectAsStateWithLifecycle()
    val servers by vm.servers.collectAsStateWithLifecycle()
    val serverTimes by vm.serverTimes.collectAsStateWithLifecycle()
    val serverMessage by vm.serverMessage.collectAsStateWithLifecycle()
    var addingServer by remember { mutableStateOf(false) }
    val profilesVm = jbosViewModel { ProfilesViewModel(profileRepository) }
    val profiles by profilesVm.profiles.collectAsStateWithLifecycle()
    val activeProfile by profilesVm.active.collectAsStateWithLifecycle()
    var addingProfile by remember { mutableStateOf(false) }
    var renamingProfile by remember { mutableStateOf<Profile?>(null) }
    val traktVm = jbosViewModel { TraktViewModel(traktRepository) }
    val traktUser by traktVm.connectedAs.collectAsStateWithLifecycle()
    val traktSignIn by traktVm.signIn.collectAsStateWithLifecycle()
    val subtitlesVm = jbosViewModel { OpenSubtitlesViewModel(subtitles, openSubtitlesStore, settingsStore) }
    val subtitlesUser by subtitlesVm.signedInAs.collectAsStateWithLifecycle()
    val subtitlesMessage by subtitlesVm.message.collectAsStateWithLifecycle()
    val subtitlesLanguage by subtitlesVm.language.collectAsStateWithLifecycle()
    /** Signing in to OpenSubtitles: the username typed so far (asked first), then the password. */
    var subtitlesSignIn by remember { mutableStateOf<String?>(null) }
    var askingSubtitlesUser by remember { mutableStateOf(false) }
    // Focus asked for by name from outside the page (once the focused button has gone): the pane's
    // own way in, its first control, must not redirect it.
    val direct = remember { booleanArrayOf(false) }
    fun focusDirectly(target: FocusRequester) {
        direct[0] = true
        try { runCatching { target.requestFocus() } } finally { direct[0] = false }
    }
    // Deleting a profile removes the focused button: focus then goes to "Add profile…", not nowhere.
    val addProfileFocus = remember { FocusRequester() }
    var refocusAfterDelete by remember { mutableStateOf(false) }
    // Delete pressed once: which profile is waiting for the second OK, for a few seconds.
    var confirmDeleteId by remember { mutableStateOf<Long?>(null) }
    androidx.compose.runtime.LaunchedEffect(confirmDeleteId) {
        if (confirmDeleteId != null) { kotlinx.coroutines.delay(5_000); confirmDeleteId = null }
    }
    androidx.compose.runtime.LaunchedEffect(profiles.size) {
        if (refocusAfterDelete) {
            refocusAfterDelete = false
            focusDirectly(addProfileFocus)
        }
    }

    // Signing out of OpenSubtitles swaps its button for "Sign in…": focus goes there, not nowhere.
    val subtitlesSignInButton = remember { FocusRequester() }
    var refocusSubtitles by remember { mutableStateOf(false) }

    // Two panes: the pages on the left, the chosen page's settings on the right.
    var page by rememberSaveable { mutableStateOf(SettingsPage.ACCOUNT) }
    val pages = SettingsPage.entries.filter { it != SettingsPage.TRAKT || traktVm.available }
    val pageFocus = remember { SettingsPage.entries.associateWith { FocusRequester() } }
    // Going into a page lands on its first control, wherever the page's entry sits on the left.
    val pageStart = rememberEntryFocus()
    val focusManager = LocalFocusManager.current
    val remindersTop = remember { FocusRequester() }
    var lostReminderFocus by remember { mutableStateOf(false) }
    // A row about to go: move up off it first, or focus falls back to the side menu.
    val leaveUp = { focusManager.moveFocus(FocusDirection.Up) || focusManager.moveFocus(FocusDirection.Down) }
    // Back from the screen a button opened (categories, the account): focus that button again.
    var openedBy by rememberSaveable { mutableStateOf<String?>(null) }
    val backTo = rememberEntryFocus()
    val returning = remember { openedBy }
    // While it does, the pane's own way in (its first control) must not redirect that request.
    val restoring = remember { booleanArrayOf(returning != null) }
    if (returning != null) {
        LaunchedEffect(Unit) {
            var back = false
            repeat(15) { if (!back) { withFrameNanos { }; back = backTo.tryFocus() } }
            restoring[0] = false
            openedBy = null
            if (back) onFocusRestored()
        }
    }
    /** A button that opens another screen: Back returns focus to it. */
    @Composable fun LeavingButton(label: String, onOpen: () -> Unit) {
        JbosButton(label, onClick = { openedBy = label; onOpen() }, modifier = Modifier.entryFocus(backTo, active = returning == label))
    }

    Row(
        Modifier
            .fillMaxSize()
            .padding(start = JbosSpacing.XL, end = JbosSpacing.SafeHorizontal, top = JbosSpacing.SafeVertical),
    ) {
        Column(Modifier.width(250.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Settings", style = JbosType.Headline.copy(fontSize = JbosType.Headline.fontSize * 1.4f), modifier = Modifier.padding(start = 16.dp, bottom = 14.dp))
            pages.forEach { p ->
                ListItem(
                    selected = p == page,
                    // OK goes into the page.
                    onClick = { page = p; focusManager.moveFocus(FocusDirection.Right) },
                    modifier = Modifier
                        .focusRequester(pageFocus.getValue(p))
                        .onFocusChanged { if (it.isFocused) page = p }
                        .entryFocus(entry, active = p == page),
                ) {
                    Column {
                        Text(p.title, style = JbosType.BodyStrong, maxLines = 1)
                        Text(p.blurb, style = JbosType.Meta, color = rowSecondary, maxLines = 1)
                    }
                }
            }
        }
        Spacer(Modifier.width(32.dp))
        // Left from anywhere on the page goes back to its own entry on the left, not the one level with it.
        val scroll = rememberScrollState()
        LaunchedEffect(page) { scroll.scrollTo(0) }
        // Moving through the page keeps a margin above and below the focused button (it grows when focused).
        EdgeMarginScroll(48.dp) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusProperties {
                        enter = { if (restoring[0] || direct[0]) FocusRequester.Default else pageStart.orDefault() }
                        // Up or Down past the page's first or last button stays put: the nearest thing on screen
                        // there is another entry in the list on the left, which would switch pages.
                        exit = { direction ->
                            when (direction) {
                                FocusDirection.Left -> pageFocus.getValue(page)
                                FocusDirection.Up, FocusDirection.Down -> FocusRequester.Cancel
                                else -> FocusRequester.Default
                            }
                        }
                    }
                    .focusGroup()
                    .verticalScroll(scroll)
                    .padding(bottom = JbosSpacing.SafeVertical),
                verticalArrangement = Arrangement.spacedBy(JbosSpacing.L),
            ) {
                when (page) {
                    SettingsPage.ACCOUNT -> {
                        SettingsPanel("Account") {
                            Text(
                                listOfNotNull(creds?.username, creds?.serverUrl).joinToString("  ·  "),
                                style = JbosType.Body,
                                color = JbosPalette.Secondary,
                            )
                            when {
                                status.status != null -> AccountStatusPanel(status.status!!)
                                status.loading -> Text("Checking account…", style = JbosType.Body, color = JbosPalette.Secondary)
                                status.error != null -> Text(status.error!!, style = JbosType.Body, color = JbosPalette.Error)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JbosButton("Refresh", onClick = vm::refreshStatus, icon = JbosIcons.Refresh, modifier = Modifier.entryFocus(pageStart))
                                LeavingButton("Change account", onChangeAccount)
                                ConfirmButton("Sign out", "OK again to sign out", onConfirm = { vm.signOut(onSignedOut) })
                            }
                        }
                        SettingsPanel("Servers") {
                            Hint("Other addresses for the same login: switch when one is slow or down.")
                            for (url in servers) {
                                val active = url == creds?.serverUrl
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val time = when {
                                        url !in serverTimes -> ""
                                        serverTimes[url] == null -> "  ·  not answering"
                                        else -> "  ·  ${serverTimes[url]} ms"
                                    }
                                    Text(
                                        url + (if (active) "  ·  in use" else "") + time,
                                        style = JbosType.Body,
                                        color = if (active) JbosPalette.Text else JbosPalette.Secondary,
                                        modifier = Modifier.width(560.dp),
                                    )
                                    if (!active) {
                                        JbosButton("Use this one", onClick = { vm.useServer(url) })
                                        JbosButton("Remove", onClick = { vm.removeServer(url) })
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JbosButton("Add server…", onClick = { addingServer = true })
                                if (servers.size > 1) JbosButton("Test all", onClick = vm::testServers)
                            }
                            serverMessage?.let { Hint(it) }
                        }
                    }
                    SettingsPage.PROFILES -> {
                        SettingsPanel("Profiles") {
                            Hint(
                                "Everyone gets their own favourite channels, lists, Watchlist and Continue watching. Switch from the top of the side menu.",
                            )
                            profiles.forEach { profile ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    ProfileAvatar(profile)
                                    Text(profile.name, style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    // Stays put when pressed (only its label changes), so focus isn't lost.
                                    val inUse = profile.id == activeProfile.id
                                    JbosButton(if (inUse) "In use" else "Use", onClick = { profilesVm.switchTo(profile) }, selected = inUse, modifier = Modifier.entryFocus(pageStart, active = profile == profiles.first()))
                                }
                                // On a line of their own: beside the name they'd squeeze it (and each other) in the panel.
                                if (!profile.isHousehold) {
                                    Row(Modifier.padding(start = 40.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        JbosButton("Rename", onClick = { renamingProfile = profile })
                                        JbosButton("Colour", onClick = { profilesVm.nextColor(profile) })
                                        // Deleting takes everything the person saved, for good: a second OK confirms.
                                        val confirming = confirmDeleteId == profile.id
                                        JbosButton(
                                            if (confirming) "OK again to delete" else "Delete",
                                            onClick = {
                                                if (confirming) {
                                                    confirmDeleteId = null
                                                    refocusAfterDelete = true
                                                    profilesVm.delete(profile)
                                                } else {
                                                    confirmDeleteId = profile.id
                                                }
                                            },
                                            selected = confirming,
                                            // Disarmed once focus leaves it: coming back, one OK mustn't delete.
                                            modifier = Modifier.onFocusChanged { if (!it.isFocused && confirmDeleteId == profile.id) confirmDeleteId = null },
                                        )
                                    }
                                    if (confirmDeleteId == profile.id) {
                                        Text(
                                            "Deletes everything ${profile.name} saved: favourites, channel lists, Watchlist, Continue watching and what they've watched.",
                                            style = JbosType.Meta,
                                            color = JbosPalette.Error,
                                            modifier = Modifier.padding(start = 40.dp),
                                        )
                                    }
                                }
                            }
                            if (profiles.size < Profiles.MAX_PROFILES) {
                                JbosButton("Add profile…", onClick = { addingProfile = true }, modifier = Modifier.focusRequester(addProfileFocus))
                            }
                        }
                    }
                    SettingsPage.TRAKT -> {
                        if (traktVm.available) SettingsPanel("Trakt") {
                            val signIn = traktSignIn
                            when {
                                signIn is dev.jbos.data.repo.TraktSignIn.Waiting -> {
                                    Hint("On your phone or computer, go to ${signIn.url.removePrefix("https://")} and enter this code:")
                                    Text(signIn.code, style = JbosType.Headline.copy(fontSize = JbosType.Headline.fontSize * 1.6f, letterSpacing = 6.sp))
                                    Hint("Waiting for it to be entered… The code works for ${((signIn.expiresAtMs - System.currentTimeMillis()) / 60_000).coerceAtLeast(1)} minutes.")
                                }
                                signIn is dev.jbos.data.repo.TraktSignIn.Starting -> Hint("Getting a code from Trakt…")
                                traktUser != null -> Hint(
                                    "${activeProfile.name} is connected" + (traktUser?.takeIf { it.isNotBlank() }?.let { " as $it" } ?: "") +
                                        ". What ${activeProfile.name} watches in JBOS is recorded on Trakt.",
                                )
                                else -> Hint(
                                    "Connect ${activeProfile.name}'s Trakt account to record what you watch and pick up where you left off in other apps. " +
                                        "JBOS sends Trakt the titles and how far through you are, never your IPTV account or channels.",
                                )
                            }
                            if (signIn is dev.jbos.data.repo.TraktSignIn.Failed) Text(signIn.message, style = JbosType.Body, color = JbosPalette.Error)
                            // One button whose label changes, so focus stays on it. Disconnecting takes a
                            // second OK: signing in again means codes typed on a phone.
                            val signingIn = signIn is dev.jbos.data.repo.TraktSignIn.Waiting || signIn is dev.jbos.data.repo.TraktSignIn.Starting
                            var disconnectArmed by remember { mutableStateOf(false) }
                            androidx.compose.runtime.LaunchedEffect(disconnectArmed) {
                                if (disconnectArmed) { kotlinx.coroutines.delay(5_000); disconnectArmed = false }
                            }
                            JbosButton(
                                when {
                                    signingIn -> "Cancel"
                                    traktUser != null -> if (disconnectArmed) "OK again to disconnect" else "Disconnect"
                                    else -> "Connect Trakt"
                                },
                                onClick = {
                                    if (!signingIn && traktUser != null && !disconnectArmed) {
                                        disconnectArmed = true
                                    } else {
                                        disconnectArmed = false
                                        traktVm.onButton()
                                    }
                                },
                                selected = disconnectArmed,
                                modifier = Modifier.entryFocus(pageStart).onFocusChanged { if (!it.isFocused) disconnectArmed = false },
                            )
                        }
                    }
                    SettingsPage.HOME -> {
                        SettingsPanel("Home page") {
                            Hint("Rows on Home and their order. Hold OK on a category in Movies or Series to add it.")
                            homeRows.forEachIndexed { i, row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        row.title,
                                        style = JbosType.BodyStrong,
                                        color = if (row.visible) JbosPalette.Text else JbosPalette.Tertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    JbosButton("▲", onClick = { vm.moveHomeRow(row.key, -1) }, enabled = i > 0)
                                    JbosButton("▼", onClick = { vm.moveHomeRow(row.key, +1) }, enabled = i < homeRows.lastIndex)
                                    when {
                                        row.pinned -> JbosButton("Remove", onClick = { leaveUp(); vm.unpinHomeRow(row.key) }, modifier = Modifier.entryFocus(pageStart, active = i == 0))
                                        row.visible -> JbosButton("Hide", onClick = { vm.setHomeRowVisible(row.key, false) }, modifier = Modifier.entryFocus(pageStart, active = i == 0))
                                        else -> JbosButton("Show", onClick = { vm.setHomeRowVisible(row.key, true) }, modifier = Modifier.entryFocus(pageStart, active = i == 0))
                                    }
                                }
                            }
                        }
                        SettingsPanel("Things I follow") {
                            Hint("Teams, shows or words: matching programmes show on Home under Coming up. Teams you follow in Sport add their matches (only their fixtures, not anything naming them).")
                            follows.forEach { keyword ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(keyword, style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    JbosButton("Remove", onClick = { leaveUp(); vm.setFollowing(keyword, false) })
                                }
                            }
                            JbosButton("Add…", onClick = { addingFollow = true })
                        }
                        SettingsPanel("Reminders") {
                            Hint("When something you follow starts on live TV, a pop-up offers to watch it, wherever you are in the app. Programmes you pick in the guide (hold OK or press ☰), on Home or in Search remind you either way; they're listed here.")
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JbosButton("Pop up for things I follow", onClick = { vm.setRemindFollows(true) }, selected = remindFollows)
                                JbosButton("Off", onClick = { vm.setRemindFollows(false) }, selected = !remindFollows, modifier = Modifier.focusRequester(remindersTop))
                            }
                            // A reminder leaves the list when it fires; if its Cancel had focus, keep
                            // focus on this page instead of letting it fall to the side menu.
                            LaunchedEffect(lostReminderFocus) {
                                if (lostReminderFocus) { focusDirectly(remindersTop); lostReminderFocus = false }
                            }
                            // The ones set by hand: what's coming, and a way to cancel each.
                            if (reminders.isNotEmpty()) {
                                Text("Set", style = JbosType.Meta, color = JbosPalette.Tertiary, modifier = Modifier.padding(top = 8.dp))
                            }
                            reminders.forEach { r -> key(r.key) {
                                var hasFocus by remember { mutableStateOf(false) }
                                val focusedNow by rememberUpdatedState(hasFocus)
                                DisposableEffect(Unit) { onDispose { if (focusedNow) lostReminderFocus = true } }
                                Row(Modifier.fillMaxWidth().onFocusChanged { hasFocus = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(r.title, style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(reminderLine(r), style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    JbosButton("Cancel", onClick = { leaveUp(); vm.cancelReminder(r) })
                                }
                            } }
                        }
                    }
                    SettingsPage.LIVE -> {
                        SettingsPanel("TV guide") {
                            Text(
                                when (val s = guideState) {
                                    is GuideState.Updating -> "Updating the guide…"
                                    is GuideState.Failed -> "The last update failed: " + Format.error(s.error)
                                    is GuideState.Ready -> "Updated " + (s.updatedAtMs ?: guideUpdatedAt)?.let(Format::dateTime).orEmpty() +
                                        " · ${s.programmes} programmes"
                                    GuideState.Idle -> "Last updated: " + (guideUpdatedAt?.let(Format::dateTime) ?: "never")
                                },
                                style = JbosType.Body,
                                color = JbosPalette.Secondary,
                            )
                            Hint("Updates after each sync and every 12 hours.")
                            Row { JbosButton("Update guide now", onClick = vm::updateGuide, enabled = guideState !is GuideState.Updating, modifier = Modifier.entryFocus(pageStart)) }
                        }
                        SettingsPanel("Your channel lists") {
                            if (channelLists.isEmpty()) {
                                Hint("Make your own lists, such as Football or Kids: in the guide, hold OK (or press ☰) on a channel, then Add to list…")
                            } else {
                                Hint("Your lists show under ★ Favourites in the guide, and Up / Down in the player stay within them.")
                                channelLists.forEachIndexed { i, list ->
                                    // The name on its own line: with four buttons beside it, the last ones were squeezed out of sight.
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            "${list.name}  ·  ${list.channelCount} ${if (list.channelCount == 1) "channel" else "channels"}",
                                            style = JbosType.BodyStrong,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            JbosButton("▲", onClick = { vm.moveList(list, -1) }, enabled = i > 0)
                                            JbosButton("▼", onClick = { vm.moveList(list, +1) }, enabled = i < channelLists.lastIndex)
                                            JbosButton("Rename", onClick = { renaming = list })
                                            JbosButton("Delete", onClick = { leaveUp(); vm.deleteList(list) })
                                        }
                                    }
                                }
                            }
                        }
                        SettingsPanel("Live stream format") {
                            Hint("Try HLS if channels fail to start or keep buffering.")
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JbosButton("MPEG-TS (.ts)", onClick = { vm.setLiveFormat(LiveFormat.TS) }, selected = liveFormat == LiveFormat.TS)
                                JbosButton("HLS (.m3u8)", onClick = { vm.setLiveFormat(LiveFormat.HLS) }, selected = liveFormat == LiveFormat.HLS)
                            }
                        }
                        SettingsPanel("Live previews") {
                            Hint(
                                "A small muted picture of the focused channel. Off if your provider allows one connection.",
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JbosButton("On", onClick = { vm.setLivePreviews(true) }, selected = livePreviews)
                                JbosButton("Off", onClick = { vm.setLivePreviews(false) }, selected = !livePreviews)
                            }
                        }
                    }
                    SettingsPage.CATALOG -> {
                        SettingsPanel("Catalog") {
                            Text(
                                "Last synced: " + (lastSync?.let(Format::dateTime) ?: "never"),
                                style = JbosType.Body,
                                color = JbosPalette.Secondary,
                            )
                            Row { JbosButton("Sync now", onClick = onResync, modifier = Modifier.entryFocus(pageStart)) }
                            Hint("Nightly sync: around ${NightlySync.HOUR} am, while the TV is idle, new movies, shows and the guide are fetched by themselves.")
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JbosButton("Nightly sync on", onClick = { vm.setNightlySync(true) }, selected = nightlySync)
                                JbosButton("Off", onClick = { vm.setNightlySync(false) }, selected = !nightlySync)
                            }
                            Text(
                                "Last nightly sync: " + (lastBackgroundSync?.let { Format.dateTime(it.atEpochMs) + if (it.ok) "" else " (failed; the previous catalog was kept)" } ?: "not yet"),
                                style = JbosType.Body,
                                color = if (lastBackgroundSync?.ok == false) JbosPalette.Error else JbosPalette.Secondary,
                            )
                        }
                        SettingsPanel("Categories") {
                            Hint("Hide the countries and categories you never watch.")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                LeavingButton("Live categories") { onManageCategories(ContentType.LIVE) }
                                LeavingButton("Movie categories") { onManageCategories(ContentType.MOVIE) }
                                LeavingButton("Series categories") { onManageCategories(ContentType.SERIES) }
                            }
                            Hint("Many providers repeat categories in other formats. Hide the copies you don't need:")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                for (format in CategoryFormat.entries) {
                                    val hidden = format in hiddenFormats
                                    JbosButton(
                                        (if (hidden) "✓ " else "") + "Hide ${format.label} copies",
                                        onClick = { vm.setFormatHidden(format, !hidden) },
                                        selected = hidden,
                                    )
                                }
                                JbosButton(
                                    (if (hideSeparators) "✓ " else "") + "Hide heading rows",
                                    onClick = { vm.setHideSeparators(!hideSeparators) },
                                    selected = hideSeparators,
                                )
                            }
                            Hint("Live TV, Movies and TV Shows list genres (Sport, News, Comedy…). Or list the provider's own categories:")
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JbosButton("Genres", onClick = { vm.setProviderCategories(false) }, selected = !providerCategories)
                                JbosButton("Provider's categories", onClick = { vm.setProviderCategories(true) }, selected = providerCategories)
                            }
                            Hint("Channels that didn't play are greyed out in the guide for a week, or until they play again:")
                            Row {
                                JbosButton(
                                    (if (hideDeadChannels) "✓ " else "") + "Hide channels that don't work",
                                    onClick = { vm.setHideDeadChannels(!hideDeadChannels) },
                                    selected = hideDeadChannels,
                                )
                            }
                            Hint("Country tags at the start of names, such as \"UK| NEWS\", \"UK: BBC ONE\" or \"EN - Film (2020)\":")
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JbosButton("Show them", onClick = { vm.setStripPrefixes(false) }, selected = !stripPrefixes)
                                JbosButton("Remove them", onClick = { vm.setStripPrefixes(true) }, selected = stripPrefixes)
                            }
                        }
                    }
                    SettingsPage.PLAYBACK -> {
                        SettingsPanel("Match frame rate") {
                            Hint(
                                "50 Hz for UK channels, 24 Hz for films: no judder. The screen blinks when it switches.",
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JbosButton("On", onClick = { vm.setMatchFrameRate(true) }, selected = matchFrameRate, modifier = Modifier.entryFocus(pageStart))
                                JbosButton("Off", onClick = { vm.setMatchFrameRate(false) }, selected = !matchFrameRate)
                            }
                        }
                        SettingsPanel("Navigation sounds") {
                            Hint("Soft clicks in the menus, never in the player.")
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JbosButton("On", onClick = { vm.setNavigationSounds(true) }, selected = navigationSounds)
                                JbosButton("Off", onClick = { vm.setNavigationSounds(false) }, selected = !navigationSounds)
                            }
                        }
                        SettingsPanel("Next episode") {
                            Hint("Near the end of an episode, the next one can start by itself after a short countdown, or wait for you to press OK.")
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JbosButton("Plays by itself", onClick = { vm.setAutoplayNext(true) }, selected = autoplayNext)
                                JbosButton("Waits for OK", onClick = { vm.setAutoplayNext(false) }, selected = !autoplayNext)
                            }
                        }
                        SettingsPanel("Intros and recaps") {
                            Hint("Where an episode's intro or recap is known, it can offer a Skip button, or skip it by itself once an episode.")
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JbosButton("Skip button", onClick = { vm.setAutoSkipIntros(false) }, selected = !autoSkipIntros)
                                JbosButton("Skip by themselves", onClick = { vm.setAutoSkipIntros(true) }, selected = autoSkipIntros)
                            }
                        }
                        if (subtitlesVm.available) {
                            SettingsPanel("Subtitles") {
                                Hint(
                                    "Films and episodes without subtitles of their own get some from OpenSubtitles, in the language below. " +
                                        "Signing in to a free OpenSubtitles account allows more downloads a day.",
                                )
                                val user = subtitlesUser
                                if (user != null) {
                                    Text("Signed in to OpenSubtitles as $user", style = JbosType.Body, color = JbosPalette.Secondary)
                                    ConfirmButton("Sign out of OpenSubtitles", "OK again to sign out", onConfirm = { refocusSubtitles = true; subtitlesVm.signOut() })
                                } else {
                                    JbosButton("Sign in to OpenSubtitles", onClick = { askingSubtitlesUser = true }, modifier = Modifier.focusRequester(subtitlesSignInButton))
                                    if (refocusSubtitles) androidx.compose.runtime.LaunchedEffect(Unit) {
                                        refocusSubtitles = false
                                        androidx.compose.runtime.withFrameNanos { }
                                        focusDirectly(subtitlesSignInButton)
                                    }
                                }
                                subtitlesMessage?.let { Text(it, style = JbosType.Body, color = JbosPalette.Secondary) }
                                Text("Language", style = JbosType.BodyStrong, color = JbosPalette.Secondary)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    for (lang in SubtitleLanguage.entries) {
                                        JbosButton(lang.label, onClick = { subtitlesVm.setLanguage(lang.code) }, selected = lang.code == subtitlesLanguage)
                                    }
                                }
                            }
                        }
                    }
                    SettingsPage.ABOUT -> {
                        SettingsPanel("About") {
                            Text("JBOS ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = JbosType.Body, color = JbosPalette.Secondary)
                            Text("Set in Inter, SIL Open Font License 1.1.", style = JbosType.Meta, color = JbosPalette.Tertiary)
                            Text(
                                "Skip intro, Skip recap and Next episode times contain data from IntroDB (introdb.app), available under the ODbL.",
                                style = JbosType.Meta, color = JbosPalette.Tertiary,
                            )
                            Text("Subtitles a stream lacks come from OpenSubtitles.com.", style = JbosType.Meta, color = JbosPalette.Tertiary)
                        }
                    }
                }
            }
        }
    }
    renaming?.let { list ->
        TextDialog("Rename ${list.name}", list.name, "Save", onDone = { vm.renameList(list, it); renaming = null }, onDismiss = { renaming = null })
    }
    if (addingServer) {
        TextDialog(
            "Add server", "http://", "Add",
            label = "Server address",
            kind = KeyboardKind.URL,
            onDone = { vm.addServer(it); addingServer = false },
            onDismiss = { addingServer = false },
        )
    }
    if (askingSubtitlesUser) {
        TextDialog(
            "OpenSubtitles username", "", "Next", label = "Username",
            onDone = { subtitlesSignIn = it; askingSubtitlesUser = false }, onDismiss = { askingSubtitlesUser = false },
        )
    }
    subtitlesSignIn?.let { user ->
        TextDialog(
            "OpenSubtitles password", "", "Sign in", label = "Password", isPassword = true,
            onDone = { subtitlesVm.signIn(user, it); subtitlesSignIn = null }, onDismiss = { subtitlesSignIn = null },
        )
    }
    if (addingProfile) {
        TextDialog("Add profile", "", "Add", onDone = { profilesVm.add(it); addingProfile = false }, onDismiss = { addingProfile = false })
    }
    renamingProfile?.let { profile ->
        TextDialog("Rename ${profile.name}", profile.name, "Save", onDone = { profilesVm.rename(profile, it); renamingProfile = null }, onDismiss = { renamingProfile = null })
    }
    if (addingFollow) {
        TextDialog("Follow", "", "Add", onDone = { vm.setFollowing(it, true); addingFollow = false }, onDismiss = { addingFollow = false })
    }
}

/** Asks for a line of text: a channel list's new name, or a keyword to follow. */
@Composable
private fun TextDialog(
    title: String,
    initial: String,
    action: String,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
    label: String = "Name",
    kind: KeyboardKind = KeyboardKind.TEXT,
    isPassword: Boolean = false,
) {
    var name by remember(title) { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
      KeyboardHost {
       Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val field = remember { FocusRequester() }
        InitialFocus(field)
        Column(
            Modifier.width(560.dp).background(JbosPalette.Panel, JbosShapes.Panel).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(title, style = JbosType.Headline)
            JbosInputField(
                value = name,
                onValueChange = { name = it },
                label = label,
                placeholder = "Press OK to type",
                kind = kind,
                isPassword = isPassword,
                onDone = { if (name.isNotBlank()) onDone(name.trim()) },
                modifier = Modifier.fillMaxWidth().focusRequester(field),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                JbosButton(action, onClick = { onDone(name.trim()) }, enabled = name.isNotBlank())
                JbosButton("Cancel", onClick = onDismiss)
            }
        }
       }
      }
    }
}

/**
 * A button for something that can't be undone (signing out, disconnecting): the first OK turns it
 * into [confirmLabel] for a few seconds, and only a second OK then does it. Its label changes in
 * place, so focus stays on it.
 */
@Composable
private fun ConfirmButton(label: String, confirmLabel: String, onConfirm: () -> Unit, modifier: Modifier = Modifier) {
    var armed by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(armed) {
        if (armed) { kotlinx.coroutines.delay(5_000); armed = false }
    }
    JbosButton(
        if (armed) confirmLabel else label,
        onClick = { if (armed) { armed = false; onConfirm() } else armed = true },
        selected = armed,
        modifier = modifier.onFocusChanged { if (!it.isFocused) armed = false },
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, style = JbosType.Body, color = JbosPalette.Secondary)
}

@Composable
private fun SettingsPanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = JbosType.RowHeader)
            content()
        }
    }
}

/** Status / expiry / connections summary, shared by onboarding and settings. */
@Composable
fun AccountStatusPanel(status: AccountStatus) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Stat("Status", status.status ?: "Unknown", valueColor = if (status.isActive) JbosPalette.Success else JbosPalette.Error)
        Stat("Expires", status.expiresAtEpochSec?.let(Format::date) ?: "Never")
        Stat("Streams in use", "${status.activeConnections ?: "?"} of ${status.maxConnections ?: "?"}")
        if (status.isTrial) Stat("Plan", "Trial")
    }
}

@Composable
private fun Stat(label: String, value: String, valueColor: Color = JbosPalette.Text) {
    GlassPanel(Modifier.widthIn(min = 120.dp), shape = JbosShapes.Row) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Text(label, style = JbosType.Meta, color = JbosPalette.Secondary)
            Text(value, style = JbosType.BodyStrong, color = valueColor)
        }
    }
}

/** Settings' pages, in the order of the list on the left: a name and what's in it. */
enum class SettingsPage(val title: String, val blurb: String) {
    ACCOUNT("Account", "Login, status and servers"),
    PROFILES("Profiles", "Who's watching"),
    TRAKT("Trakt", "History and For you"),
    HOME("Home page", "Rows and things you follow"),
    LIVE("Live TV", "Guide, lists and streams"),
    CATALOG("Catalog", "Sync and categories"),
    PLAYBACK("Playback", "Episodes, subtitles and more"),
    ABOUT("About", "Version"),
}

/** "Tomorrow 20:00 – 21:00 · BBC One", or for a match "Sat kick-off 15:00 · Sky Sports". */
internal fun reminderLine(r: dev.jbos.data.repo.Reminder, now: Long = System.currentTimeMillis()): String {
    val at = r.kickoffMs ?: r.startMs
    val day = Format.relativeDay(at, now)?.let { "$it " } ?: "Today "
    val kickoff = r.kickoffMs
    val time = if (kickoff != null) "kick-off ${Format.time(kickoff)}" else Format.timeRange(r.startMs, r.stopMs)
    return "$day$time  ·  ${r.channelName}"
}
