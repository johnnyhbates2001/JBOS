package dev.jbos.tv.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.jbos.tv.ui.theme.JbosColors
import kotlinx.coroutines.delay

/** A short confirmation ("Added to Favourites") shown at the bottom of the screen. Never takes focus. */
@Stable
class ToastState {
    var message by mutableStateOf<String?>(null)
        private set
    internal var shownAt by mutableIntStateOf(0)
        private set

    fun show(text: String) {
        message = text
        shownAt++
    }

    internal fun hide() { message = null }
}

@Composable
fun rememberToastState() = remember { ToastState() }

@Composable
fun BoxScope.ToastHost(state: ToastState) {
    LaunchedEffect(state.shownAt) {
        if (state.message != null) {
            delay(2_000)
            state.hide()
        }
    }
    AnimatedVisibility(
        visible = state.message != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp),
    ) {
        Box(
            Modifier
                .background(JbosColors.SurfaceHigh, RoundedCornerShape(24.dp))
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Text(state.message.orEmpty(), style = MaterialTheme.typography.titleSmall, color = JbosColors.OnBackground)
        }
    }
}
