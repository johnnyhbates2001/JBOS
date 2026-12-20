package dev.jbos.tv.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosType

@Composable
fun LoadingState(message: String? = null, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = JbosPalette.Text, strokeWidth = 3.dp, modifier = Modifier.size(40.dp))
            if (message != null) {
                Text(message, style = JbosType.Body, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 16.dp))
            }
        }
    }
}

/** Centered title + message, with optional action buttons (first one should get focus). */
@Composable
fun MessageState(
    title: String,
    message: String?,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 560.dp).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                title,
                style = JbosType.Headline.copy(fontSize = JbosType.Headline.fontSize * 1.2f),
                color = if (isError) JbosPalette.Error else JbosPalette.Text,
                textAlign = TextAlign.Center,
            )
            if (message != null) {
                Text(
                    message,
                    style = JbosType.Body,
                    color = JbosPalette.Secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 10.dp),
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), content = actions)
        }
    }
}
