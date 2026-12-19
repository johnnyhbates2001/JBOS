package dev.jbos.tv.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.jbos.tv.di.AppContainer

/** Makes the [AppContainer] reachable from any composable (like a React context). */
val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }

/**
 * Creates (or reuses) a ViewModel scoped to the current navigation destination, built from the
 * container. ViewModels survive recomposition and configuration changes; they're cleared when the
 * destination is popped off the back stack.
 */
@Composable
inline fun <reified VM : ViewModel> jbosViewModel(
    key: String? = null,
    crossinline create: AppContainer.(SavedStateHandle) -> VM,
): VM {
    val container = LocalAppContainer.current
    return viewModel(key = key) { container.create(createSavedStateHandle()) }
}
