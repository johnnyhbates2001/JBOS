package dev.jbos.tv.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.settings.AccountStatusPanel
import dev.jbos.tv.ui.theme.JbosColors

/**
 * First-run (and "change account") screen. Initial focus: the server URL field, or the
 * "Save & sync" button once the account has been checked.
 */
@Composable
fun OnboardingScreen(
    editing: Boolean,
    onSaved: () -> Unit,
    onCancel: (() -> Unit)?,
) {
    val vm = jbosViewModel { OnboardingViewModel(accountRepository) }
    val state by vm.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current

    val serverFocus = remember { FocusRequester() }
    val checkFocus = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }

    if (onCancel != null) BackHandler(onBack = onCancel)

    InitialFocus(serverFocus)
    // When a check succeeds, jump straight to "Save & sync"; when it fails, back to "Check".
    InitialFocus(saveFocus, key = state.validated, enabled = state.validated != null)
    InitialFocus(checkFocus, key = state.error, enabled = state.error != null)

    Row(Modifier.fillMaxSize()) {
        // Left: branding / instructions.
        Column(
            Modifier
                .fillMaxHeight()
                .width(420.dp)
                .background(JbosColors.Surface)
                .padding(48.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("JBOS", style = MaterialTheme.typography.displaySmall, color = JbosColors.OnBackground)
            Spacer(Modifier.height(8.dp))
            Box(Modifier.width(64.dp).height(4.dp).background(JbosColors.Accent, RoundedCornerShape(2.dp)))
            Spacer(Modifier.height(24.dp))
            Text(
                if (editing) "Change your IPTV account" else "Welcome. Connect your IPTV provider to get started.",
                style = MaterialTheme.typography.titleLarge,
                color = JbosColors.OnBackground,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "Enter the Xtream Codes details from your provider. They're stored encrypted on this device only.",
                style = MaterialTheme.typography.bodyMedium,
                color = JbosColors.Muted,
            )
        }

        // Right: form.
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 64.dp, vertical = 48.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            JbosTextField(
                label = "Server URL",
                value = state.serverUrl,
                onValueChange = vm::onServerUrl,
                placeholder = "http://provider.example:8080",
                keyboardType = KeyboardType.Uri,
                onNext = { focusManager.moveFocus(FocusDirection.Down) },
                modifier = Modifier.focusRequester(serverFocus),
            )
            JbosTextField(
                label = "Username",
                value = state.username,
                onValueChange = vm::onUsername,
                onNext = { focusManager.moveFocus(FocusDirection.Down) },
            )
            JbosTextField(
                label = "Password",
                value = state.password,
                onValueChange = vm::onPassword,
                isPassword = true,
                imeAction = ImeAction.Done,
                onNext = { vm.check() },
            )

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                JbosButton(
                    text = if (state.checking) "Checking…" else "Check account",
                    onClick = vm::check,
                    enabled = !state.checking,
                    modifier = Modifier.focusRequester(checkFocus),
                )
                if (state.validated != null) {
                    JbosButton(
                        text = if (state.saving) "Saving…" else "Save & sync",
                        onClick = { vm.save(onSaved) },
                        enabled = !state.saving,
                        modifier = Modifier.focusRequester(saveFocus),
                    )
                }
                if (onCancel != null) JbosButton(text = "Cancel", onClick = onCancel)
            }

            state.error?.let {
                Text(it, color = JbosColors.Error, style = MaterialTheme.typography.bodyLarge)
            }
            state.status?.let { AccountStatusPanel(it) }
        }
    }
}

@Composable
private fun JbosTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    onNext: () -> Unit,
) {
    // Material 3 text field: tv-material has none. On Fire TV, focusing it with the D-pad and
    // pressing select opens the on-screen keyboard; Up/Down move focus out of a single-line field.
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        // Material 3 Text here (not the TV one): the text field provides Material 3's content color.
        label = { M3Text(label) },
        placeholder = placeholder?.let { { M3Text(it, color = JbosColors.Muted) } },
        singleLine = true,
        visualTransformation = if (isPassword) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isPassword) KeyboardType.Password else keyboardType,
            imeAction = imeAction,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onNext = { onNext() }, onDone = { onNext() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = JbosColors.OnBackground,
            unfocusedTextColor = JbosColors.OnBackground,
            focusedBorderColor = JbosColors.Focused,
            unfocusedBorderColor = JbosColors.SurfaceHigh,
            focusedLabelColor = JbosColors.Focused,
            unfocusedLabelColor = JbosColors.Muted,
            cursorColor = JbosColors.Accent,
            focusedContainerColor = JbosColors.Surface,
            unfocusedContainerColor = JbosColors.Surface,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}
