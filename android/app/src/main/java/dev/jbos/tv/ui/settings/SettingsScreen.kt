package dev.jbos.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.jbos.data.repo.GuideState
import dev.jbos.domain.AccountStatus
import dev.jbos.domain.rules.CategoryFormat
import dev.jbos.domain.ContentType
import dev.jbos.tv.BuildConfig
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.InitialFocus
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import dev.jbos.tv.ui.common.JbosButton
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.theme.JbosColors
import dev.jbos.xtream.LiveFormat

/**
 * Settings, opened from the cog on the home page. Focus starts on the first button ("Refresh");
 * Back returns home.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onChangeAccount: () -> Unit,
    onResync: () -> Unit,
    onManageCategories: (ContentType) -> Unit,
    onSignedOut: () -> Unit,
) {
    val vm = jbosViewModel { SettingsViewModel(accountRepository, settingsStore, catalogRepository, epgRepository) }
    val stripPrefixes by vm.stripPrefixes.collectAsStateWithLifecycle()
    val creds by vm.credentials.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val liveFormat by vm.liveFormat.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle()
    val hiddenFormats by vm.hiddenFormats.collectAsStateWithLifecycle()
    val hideSeparators by vm.hideSeparators.collectAsStateWithLifecycle()
    val hideDeadChannels by vm.hideDeadChannels.collectAsStateWithLifecycle()
    val guideState by vm.guideState.collectAsStateWithLifecycle()
    val guideUpdatedAt by vm.guideUpdatedAt.collectAsStateWithLifecycle()
    val refresh = remember { FocusRequester() }
    InitialFocus(refresh)
    BackHandler(onBack = onBack)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 64.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        Section("Account")
        Text(
            listOfNotNull(creds?.username, creds?.serverUrl).joinToString("  ·  "),
            style = MaterialTheme.typography.bodyLarge,
        )
        when {
            status.status != null -> AccountStatusPanel(status.status!!)
            status.loading -> Text("Checking account…", color = JbosColors.Muted)
            status.error != null -> Text(status.error!!, color = JbosColors.Error)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            JbosButton("Refresh", onClick = vm::refreshStatus, modifier = Modifier.focusRequester(refresh))
            JbosButton("Change account", onClick = onChangeAccount)
            JbosButton("Sign out", onClick = { vm.signOut(onSignedOut) })
        }

        Section("Catalog")
        Text(
            "Last synced: " + (lastSync?.let(Format::dateTime) ?: "never"),
            style = MaterialTheme.typography.bodyLarge,
            color = JbosColors.Muted,
        )
        Row { JbosButton("Sync now", onClick = onResync) }

        Section("TV guide")
        Text(
            when (val s = guideState) {
                is GuideState.Updating -> "Updating the guide…"
                is GuideState.Failed -> "The last update failed: " + Format.error(s.error)
                is GuideState.Ready -> "Updated " + (s.updatedAtMs ?: guideUpdatedAt)?.let(Format::dateTime).orEmpty() +
                    " · ${s.programmes} programmes"
                GuideState.Idle -> "Last updated: " + (guideUpdatedAt?.let(Format::dateTime) ?: "never")
            },
            style = MaterialTheme.typography.bodyLarge,
            color = JbosColors.Muted,
        )
        Text(
            "The guide covers the channels in the categories you show, plus your favourites. It updates after each sync and every 12 hours.",
            style = MaterialTheme.typography.bodyMedium,
            color = JbosColors.Muted,
        )
        Row { JbosButton("Update guide now", onClick = vm::updateGuide, enabled = guideState !is GuideState.Updating) }

        Section("Categories")
        Text(
            "Hide the countries and categories you never watch. Hidden ones stay hidden after a sync.",
            style = MaterialTheme.typography.bodyMedium,
            color = JbosColors.Muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            JbosButton("Live categories", onClick = { onManageCategories(ContentType.LIVE) })
            JbosButton("Movie categories", onClick = { onManageCategories(ContentType.MOVIE) })
            JbosButton("Series categories", onClick = { onManageCategories(ContentType.SERIES) })
        }
        Text(
            "Many providers repeat categories in other formats. Hide the copies you don't need:",
            style = MaterialTheme.typography.bodyMedium,
            color = JbosColors.Muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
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
        Text(
            "Channels that didn't play are greyed out in the guide for a week, or until they play again:",
            style = MaterialTheme.typography.bodyMedium,
            color = JbosColors.Muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            JbosButton(
                (if (hideDeadChannels) "✓ " else "") + "Hide channels that don't work",
                onClick = { vm.setHideDeadChannels(!hideDeadChannels) },
                selected = hideDeadChannels,
            )
        }
        Text(
            "Country tags at the start of names, such as \"UK| NEWS\", \"UK: BBC ONE\" or \"EN - Film (2020)\":",
            style = MaterialTheme.typography.bodyMedium,
            color = JbosColors.Muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            JbosButton("Show them", onClick = { vm.setStripPrefixes(false) }, selected = !stripPrefixes)
            JbosButton("Remove them", onClick = { vm.setStripPrefixes(true) }, selected = stripPrefixes)
        }

        Section("Live stream format")
        Text(
            "MPEG-TS works with most providers. Try HLS if live channels fail to start or keep buffering.",
            style = MaterialTheme.typography.bodyMedium,
            color = JbosColors.Muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            JbosButton("MPEG-TS (.ts)", onClick = { vm.setLiveFormat(LiveFormat.TS) }, selected = liveFormat == LiveFormat.TS)
            JbosButton("HLS (.m3u8)", onClick = { vm.setLiveFormat(LiveFormat.HLS) }, selected = liveFormat == LiveFormat.HLS)
        }

        Section("About")
        Text("JBOS ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium, color = JbosColors.Muted)
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
}

/** Status / expiry / connections summary, shared by onboarding and settings. */
@Composable
fun AccountStatusPanel(status: AccountStatus) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Stat(
            "Status",
            status.status ?: "Unknown",
            valueColor = if (status.isActive) JbosColors.Success else JbosColors.Error,
        )
        Stat("Expires", status.expiresAtEpochSec?.let(Format::date) ?: "Never")
        Stat(
            "Connections",
            "${status.activeConnections ?: "?"} / ${status.maxConnections ?: "?"}",
        )
        if (status.isTrial) Stat("Plan", "Trial")
    }
}

@Composable
private fun Stat(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color = JbosColors.OnBackground) {
    Column(
        Modifier
            .widthIn(min = 140.dp)
            .background(JbosColors.Surface, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = JbosColors.Muted)
        Text(value, style = MaterialTheme.typography.titleMedium, color = valueColor)
    }
}
