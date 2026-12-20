package dev.jbos.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import dev.jbos.domain.AccountStatus
import dev.jbos.tv.BuildConfig
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.components.GlassPanel
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType
import dev.jbos.xtream.LiveFormat

/**
 * Settings section. It takes no initial focus of its own: focus stays on the rail until the
 * user presses Right, which lands on the first button ("Refresh").
 */
@Composable
fun SettingsScreen(
    entry: EntryFocus,
    onChangeAccount: () -> Unit,
    onResync: () -> Unit,
    onSignedOut: () -> Unit,
) {
    val vm = jbosViewModel { SettingsViewModel(accountRepository, settingsStore) }
    val creds by vm.credentials.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val liveFormat by vm.liveFormat.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle()
    val livePreviews by vm.livePreviews.collectAsStateWithLifecycle()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = JbosSpacing.XL, end = JbosSpacing.SafeHorizontal, top = JbosSpacing.SafeVertical, bottom = JbosSpacing.SafeVertical),
        verticalArrangement = Arrangement.spacedBy(JbosSpacing.L),
    ) {
        Text("Settings", style = JbosType.Headline.copy(fontSize = JbosType.Headline.fontSize * 1.4f))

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
                JbosButton("Refresh", onClick = vm::refreshStatus, icon = JbosIcons.Refresh, modifier = Modifier.entryFocus(entry))
                JbosButton("Change account", onClick = onChangeAccount)
                JbosButton("Sign out", onClick = { vm.signOut(onSignedOut) })
            }
        }

        SettingsPanel("Catalog") {
            Text(
                "Last synced: " + (lastSync?.let(Format::dateTime) ?: "never"),
                style = JbosType.Body,
                color = JbosPalette.Secondary,
            )
            Row { JbosButton("Sync now", onClick = onResync) }
        }

        SettingsPanel("Live stream format") {
            Text(
                "MPEG-TS works with most providers. Try HLS if live channels fail to start or keep buffering.",
                style = JbosType.Body,
                color = JbosPalette.Secondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                JbosButton("MPEG-TS (.ts)", onClick = { vm.setLiveFormat(LiveFormat.TS) }, selected = liveFormat == LiveFormat.TS)
                JbosButton("HLS (.m3u8)", onClick = { vm.setLiveFormat(LiveFormat.HLS) }, selected = liveFormat == LiveFormat.HLS)
            }
        }

        SettingsPanel("Live previews") {
            Text(
                "A small muted picture of the focused channel in the guide and on Home. " +
                    "Turn it off if your provider allows only one connection at a time.",
                style = JbosType.Body,
                color = JbosPalette.Secondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                JbosButton("On", onClick = { vm.setLivePreviews(true) }, selected = livePreviews)
                JbosButton("Off", onClick = { vm.setLivePreviews(false) }, selected = !livePreviews)
            }
        }

        SettingsPanel("About") {
            Text("JBOS ${BuildConfig.VERSION_NAME}", style = JbosType.Body, color = JbosPalette.Secondary)
            Text("Set in Inter, SIL Open Font License 1.1.", style = JbosType.Meta, color = JbosPalette.Tertiary)
        }
    }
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
        Stat("Connections", "${status.activeConnections ?: "?"} / ${status.maxConnections ?: "?"}")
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
