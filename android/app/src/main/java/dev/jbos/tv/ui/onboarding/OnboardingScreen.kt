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
import androidx.tv.material3.Text
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.settings.AccountStatusPanel
import dev.jbos.tv.ui.components.GlassPanel
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType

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

    Row(Modifier.fillMaxSize().background(JbosPalette.Base)) {
        // Left: branding / instructions, on a glass panel inside the safe area.
        GlassPanel(
            Modifier
                .fillMaxHeight()
                .width(400.dp)
                .padding(start = JbosSpacing.SafeHorizontal, top = JbosSpacing.SafeVertical, bottom = JbosSpacing.SafeVertical),
        ) {
            Column(Modifier.fillMaxSize().padding(JbosSpacing.XL), verticalArrangement = Arrangement.Center) {
                Text("JBOS", style = JbosType.Hero, color = JbosPalette.Text)
                Spacer(Modifier.height(24.dp))
                Text(
                    if (editing) "Change your IPTV account" else "Welcome. Connect your IPTV provider to get started.",
                    style = JbosType.Headline,
                    color = JbosPalette.Text,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Enter the Xtream Codes details from your provider. They're stored encrypted on this device only.",
                    style = JbosType.Body,
                    color = JbosPalette.Secondary,
                )
            }
        }

        // Right: form.
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(start = JbosSpacing.XXL, end = JbosSpacing.SafeHorizontal, top = JbosSpacing.SafeVertical, bottom = JbosSpacing.SafeVertical),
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
                        primary = true,
                        onClick = { vm.save(onSaved) },
                        enabled = !state.saving,
                        modifier = Modifier.focusRequester(saveFocus),
                    )
                }
                if (onCancel != null) JbosButton(text = "Cancel", onClick = onCancel)
            }

            state.error?.let {
                Text(it, color = JbosPalette.Error, style = JbosType.BodyStrong)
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
        textStyle = JbosType.Body,
        shape = JbosShapes.Row,
        placeholder = placeholder?.let { { M3Text(it, color = JbosPalette.Tertiary) } },
        singleLine = true,
        visualTransformation = if (isPassword) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isPassword) KeyboardType.Password else keyboardType,
            imeAction = imeAction,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onNext = { onNext() }, onDone = { onNext() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = JbosPalette.Text,
            unfocusedTextColor = JbosPalette.Text,
            focusedBorderColor = JbosPalette.Focus,
            unfocusedBorderColor = JbosPalette.GlassStroke,
            focusedLabelColor = JbosPalette.Text,
            unfocusedLabelColor = JbosPalette.Secondary,
            cursorColor = JbosPalette.Text,
            focusedContainerColor = JbosPalette.PanelHigh,
            unfocusedContainerColor = JbosPalette.GlassFill,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}
