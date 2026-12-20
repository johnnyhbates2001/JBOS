package dev.jbos.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosType

/**
 * Home's featured film: artwork on the right fading into the background, title and actions on
 * the left. The artwork is decoded at 1280x720 RGB_565 (see [artRequest]).
 */
@Composable
fun FeatureBanner(
    title: String,
    imageUrl: String?,
    modifier: Modifier = Modifier,
    kicker: String? = null,
    meta: String? = null,
    description: String? = null,
    height: Dp = 260.dp,
    actions: @Composable RowScope.() -> Unit,
) {
    val context = LocalContext.current
    Box(modifier.fillMaxWidth().height(height).clip(JbosShapes.Panel)) {
        if (imageUrl != null) {
            AsyncImage(
                model = artRequest(context, imageUrl),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(artScrim()))
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 20.dp, end = 24.dp).widthIn(max = 520.dp),
        ) {
            if (kicker != null) Text(kicker.uppercase(), style = JbosType.Meta, color = JbosPalette.Secondary)
            Text(title, style = JbosType.Hero.copy(fontSize = JbosType.Headline.fontSize * 2), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (meta != null) Text(meta, style = JbosType.Meta, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 4.dp))
            if (description != null) {
                Text(
                    description,
                    style = JbosType.Body,
                    color = JbosPalette.Secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), content = actions)
        }
    }
}
