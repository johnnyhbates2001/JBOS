package dev.jbos.tv.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

/** A strip along the bottom of every screen while there is no internet connection. Never takes focus. */
@Composable
fun OfflineBanner(offline: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = offline, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        Text(
            OFFLINE_MESSAGE,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xE6B3261E))
                .padding(horizontal = 48.dp, vertical = 6.dp),
        )
    }
}

const val OFFLINE_MESSAGE = "No internet connection. You can still browse; playback will work again when it's back."
