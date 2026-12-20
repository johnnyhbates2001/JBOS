package dev.jbos.tv.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.theme.JbosPalette

/** Hold OK (or ☰) on a favourite, inside Favourites: move it, or take it off the list. */
@Composable
fun FavouriteMenu(name: String, onMove: () -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        val moveFocus = remember { FocusRequester() }
        InitialFocus(moveFocus, key = name)
        Column(
            Modifier
                .widthIn(min = 360.dp, max = 560.dp)
                .background(JbosPalette.Panel, RoundedCornerShape(16.dp))
                .padding(24.dp),
        ) {
            Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                JbosButton("↕  Move", onClick = onMove, modifier = Modifier.focusRequester(moveFocus))
                JbosButton("Remove from Favourites", onClick = onRemove)
                JbosButton("Cancel", onClick = onDismiss)
            }
        }
    }
}

/** The hint shown while a favourite is being moved. */
const val MOVE_HINT = "Moving: use the arrows, then OK to place it"
