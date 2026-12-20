package dev.jbos.tv.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import dev.jbos.tv.ui.theme.JbosTheme
import dev.jbos.tv.ui.theme.JbosType

/**
 * Every component on one 960x540dp screen, with fake data. Rendered by the @Preview below and
 * screenshotted by ComponentGalleryTest, so a visual change to any component shows up in one image.
 */
@Composable
fun ComponentGallery(nowMs: Long = 1_700_000_000_000L) {
    val entries = listOf(
        RailEntry("Home", JbosIcons.Home), RailEntry("Live", JbosIcons.Live), RailEntry("Movies", JbosIcons.Movies),
        RailEntry("Series", JbosIcons.Series), RailEntry("Search", JbosIcons.Search), RailEntry("Settings", JbosIcons.Settings),
    )
    val requesters = remember { entries.map { FocusRequester() } }
    var selected by remember { mutableIntStateOf(0) }
    dev.jbos.tv.ui.common.InitialFocus(requesters[0])
    Row(Modifier.fillMaxSize()) {
        SideRail(entries, selected, requesters, onFocusEntry = { selected = it }, onClickEntry = {}, contentEntry = { FocusRequester.Default })
        Column(Modifier.padding(top = 27.dp, end = 48.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                JbosButton("Play", onClick = {}, icon = JbosIcons.Play, primary = true)
                JbosButton("Details", onClick = {})
                JbosButton("Selected", onClick = {}, selected = true)
                JbosIconButton(JbosIcons.Pause, "Pause", onClick = {})
                LiveBadge()
            }
            PillRow(
                items = listOf("All", "News", "Sport", "Kids", "Films"),
                key = { it }, label = { it }, selectedKey = "News", onFocused = {}, onClick = {},
            )
            JbosRow(title = "Continue watching", startPadding = 0.dp) {
                item { PosterCard("Harbour Lights", null, onClick = {}, width = 96.dp, progress = 0.4f) }
                item { LandscapeCard("The Long Field", null, onClick = {}, width = 176.dp, subtitle = "42 min left", progress = 0.6f) }
                item { ChannelTile("Northline News", null, onClick = {}, number = 101, nowTitle = "Evening Bulletin", nowProgress = 0.3f, width = 150.dp) }
                item { AppTile("Files", null, onClick = {}, icon = JbosIcons.Apps, width = 120.dp) }
            }
            GlassPanel(Modifier.width(420.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("Glass panel", style = JbosType.RowHeader)
                    ProgressLine(0.35f, Modifier.padding(top = 8.dp))
                }
            }
            val start = guideWindowStart(nowMs)
            GuideTimeHeader(start)
            GuideRow(
                101, "Northline News", null,
                listOf(
                    GuideProgramme("Morning Brief", start - GUIDE_SLOT_MS, start + GUIDE_SLOT_MS),
                    GuideProgramme("Weather", start + GUIDE_SLOT_MS, start + 2 * GUIDE_SLOT_MS),
                ),
                start, nowMs, onClick = {}, favourite = true,
            )
            ListItem(onClick = {}, selected = true) { Text("List item (selected)") }
        }
    }
}

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun ComponentGalleryPreview() {
    JbosTheme { Box(Modifier.fillMaxHeight()) { ComponentGallery() } }
}
