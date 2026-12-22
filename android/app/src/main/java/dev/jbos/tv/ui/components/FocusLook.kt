package dev.jbos.tv.ui.components

import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo

/**
 * Whether to draw this as focused: it has focus, and its window has the remote. A pop-up in a
 * window of its own (a reminder over the guide) keeps the focus underneath, which mustn't look
 * like a second place the remote would act on.
 */
@Composable
fun InteractionSource.shownFocused(): Boolean = collectIsFocusedAsState().value && windowHasRemote()

/** Whether this window has the remote (not a pop-up over it, nor the system's own). */
@Composable
fun windowHasRemote(): Boolean = LocalWindowInfo.current.isWindowFocused
