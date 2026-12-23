package dev.jbos.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay

/**
 * The time now, moving on at the start of each minute: for "now" lines and progress bars that
 * should keep up while a screen stays open. Read it where it's drawn (or in a small composable),
 * so only that recomposes once a minute.
 */
@Composable
fun rememberMinuteClock(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(60_000 - System.currentTimeMillis() % 60_000)
        value = System.currentTimeMillis()
    }
}
