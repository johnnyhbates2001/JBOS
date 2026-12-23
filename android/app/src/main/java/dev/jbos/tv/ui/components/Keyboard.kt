package dev.jbos.tv.ui.components

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.insertTextAtCursor
import androidx.compose.ui.semantics.isEditable
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosType

/** What the keyboard offers on its letters page. */
enum class KeyboardKind {
    /** Names and search: an apostrophe on the letters page. */
    TEXT,
    /** Server addresses: ':' and '/' on the letters page, no Shift. */
    URL,
}

/** One open keyboard: the text it edits and where it reports back. */
class KeyboardRequest(
    val label: String,
    val initial: String,
    val isPassword: Boolean,
    val kind: KeyboardKind,
    val doneLabel: String,
    val onChange: (String) -> Unit,
    /** After the keyboard closes with Done (focus is already back on the field). */
    val onDone: (() -> Unit)?,
    /** The field, to put focus back on when the keyboard closes. */
    val field: FocusRequester,
)

/** The keyboard shown by a [KeyboardHost], if any. */
class KeyboardState {
    var request by mutableStateOf<KeyboardRequest?>(null)
        private set

    /** The request just closed, and whether with Done: focus goes back once the keys are gone. */
    internal var closed: Pair<KeyboardRequest, Boolean>? = null
        private set

    fun open(request: KeyboardRequest) { this.request = request }

    fun close(withDone: Boolean = false) {
        closed = request?.let { it to withDone }
        request = null
    }
}

val LocalKeyboard = staticCompositionLocalOf<KeyboardState?> { null }

/**
 * Hosts JBOS's on-screen keyboard over [content]. The app root has one (in `JbosTheme`); a
 * dialog with a text box needs its own, as a dialog is a separate window.
 *
 * The keyboard is drawn in the same window rather than as a pop-up: it keeps what's above it
 * visible (search results update as you type) and the remote's keys reach it directly.
 */
@Composable
fun KeyboardHost(content: @Composable () -> Unit) {
    val state = remember { KeyboardState() }
    CompositionLocalProvider(LocalKeyboard provides state) {
        Box(Modifier.fillMaxSize()) {
            content()
            val request = state.request
            if (request != null) KeyboardOverlay(request, state)
            // Back on the field once the keys have gone (focus can't leave them while they're shown).
            LaunchedEffect(request) {
                if (request != null) return@LaunchedEffect
                val (closed, withDone) = state.closed ?: return@LaunchedEffect
                withFrameNanos { }
                runCatching { closed.field.requestFocus() }
                if (withDone) closed.onDone?.invoke()
            }
        }
    }
}

/**
 * A text box for the remote. Moving onto it doesn't open anything; OK opens the QWERTY
 * keyboard. Done (or Back) closes it and focus returns here, then [onDone] runs after Done.
 */
@Composable
fun JbosInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    isPassword: Boolean = false,
    kind: KeyboardKind = KeyboardKind.TEXT,
    doneLabel: String = "Done",
    onDone: (() -> Unit)? = null,
) {
    val keyboard = LocalKeyboard.current
    val field = remember { FocusRequester() }
    val editing = keyboard?.request?.field == field
    // The keys call whatever the field has now, not what it had when OK was pressed.
    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentOnDone by rememberUpdatedState(onDone)
    // The field gone (the screen changed): its keyboard goes with it.
    DisposableEffect(keyboard, field) { onDispose { if (keyboard?.request?.field == field) keyboard.close() } }
    LightSurface(
        onClick = {
            keyboard?.open(KeyboardRequest(label, value, isPassword, kind, doneLabel, { currentOnChange(it) }, onDone?.let { { currentOnDone?.invoke() } }, field))
        },
        modifier = modifier
            .focusRequester(field)
            // For tests and accessibility: the box can be typed into like a text field.
            .semantics {
                // A password is read out as dots, not given to accessibility services as it is.
                editableText = AnnotatedString(if (isPassword) "•".repeat(value.length) else value)
                if (isPassword) password()
                isEditable = true
                setText { onValueChange(it.text); true }
                insertTextAtCursor { onValueChange(value + it.text); true }
            },
        shape = JbosShapes.Row,
        containerColor = if (editing) JbosPalette.PanelHigh else JbosPalette.GlassFill,
        contentColor = JbosPalette.Text,
        focusedContainerColor = JbosPalette.Focus,
        focusedContentColor = JbosPalette.OnFocus,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(label, style = JbosType.Meta, maxLines = 1)
            val shown = if (isPassword) "•".repeat(value.length) else value
            Text(
                when {
                    shown.isNotEmpty() -> shown
                    placeholder != null -> placeholder
                    else -> " "
                },
                style = JbosType.BodyStrong,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
                color = if (shown.isEmpty()) JbosPalette.Tertiary else Color.Unspecified,
            )
        }
    }
}

private val KeyWidth = 72.dp
private val KeyHeight = 40.dp
private val KeyGap = 6.dp

private const val SHIFT = "⇧"
private const val DELETE = "⌫"

private fun letterRows(kind: KeyboardKind): List<List<String>> = listOf(
    "1234567890".map { it.toString() },
    "qwertyuiop".map { it.toString() },
    "asdfghjkl".map { it.toString() } + (if (kind == KeyboardKind.URL) ":" else "'"),
    listOf(if (kind == KeyboardKind.URL) "/" else SHIFT) + "zxcvbnm.".map { it.toString() } + DELETE,
)

private val symbolRows: List<List<String>> = listOf(
    "1234567890".map { it.toString() },
    "!@#\$%&*()?".map { it.toString() },
    "-_=+:;/\\\"'".map { it.toString() },
    ",.<>[]~|^".map { it.toString() } + DELETE,
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun BoxScope.KeyboardOverlay(request: KeyboardRequest, state: KeyboardState) {
    var text by remember(request) { mutableStateOf(request.initial) }
    var shift by remember(request) { mutableStateOf(false) }
    var symbols by remember(request) { mutableStateOf(false) }
    val first = remember(request) { FocusRequester() }
    val done = remember(request) { FocusRequester() }

    fun edit(new: String) {
        text = new
        request.onChange(new)
    }
    fun close(withDone: Boolean) = state.close(withDone)
    fun type(key: String) {
        when (key) {
            SHIFT -> shift = !shift
            DELETE -> if (text.isNotEmpty()) edit(text.dropLast(1))
            else -> {
                edit(text + if (shift) key.uppercase() else key)
                shift = false // one capital, like a phone keyboard
            }
        }
    }

    LaunchedEffect(request) {
        // Focus the first letter once the keys are laid out.
        repeat(5) { withFrameNanos { }; if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect }
    }

    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.12f to JbosPalette.Base.copy(alpha = 0.94f)))
            .padding(top = 28.dp, bottom = 18.dp)
            // Back closes the keyboard (and nothing behind it); the remote can't leave it.
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Back) {
                    if (event.type == KeyEventType.KeyUp) close(withDone = false)
                    true
                } else false
            }
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // What's being typed.
        Row(Modifier.width(KeyWidth * 10 + KeyGap * 9).padding(bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
            Text(request.label, style = JbosType.Meta, color = JbosPalette.Secondary, modifier = Modifier.padding(end = 14.dp, bottom = 3.dp))
            Text(
                (if (request.isPassword) "•".repeat(text.length) else text) + "▏",
                style = JbosType.Headline,
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis, // the end, being typed, stays in sight
            )
        }
        val rows = if (symbols) symbolRows else letterRows(request.kind)
        Column(verticalArrangement = Arrangement.spacedBy(KeyGap)) {
            rows.forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
                    row.forEachIndexed { c, key ->
                        val shown = when {
                            key == SHIFT -> if (shift) "⇧ ON" else SHIFT
                            shift && key.length == 1 && key[0].isLetter() -> key.uppercase()
                            else -> key
                        }
                        Key(
                            shown,
                            onClick = { type(key) },
                            modifier = if (r == 1 && c == 0) Modifier.focusRequester(first) else Modifier,
                            selected = key == SHIFT && shift,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
                Key(if (symbols) "ABC" else "#+=", onClick = { symbols = !symbols }, width = span(2))
                Key("Space", onClick = { edit("$text ") }, width = span(4))
                Key("Clear", onClick = { edit("") }, width = span(2))
                Key(request.doneLabel, onClick = { close(withDone = true) }, width = span(2), modifier = Modifier.focusRequester(done), primary = true)
            }
        }
    }
}

/** Width of a key that spans [n] ordinary keys (and the gaps between them). */
private fun span(n: Int): Dp = KeyWidth * n + KeyGap * (n - 1)

@Composable
private fun Key(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = KeyWidth,
    selected: Boolean = false,
    primary: Boolean = false,
) {
    LightSurface(
        onClick = onClick,
        modifier = modifier.width(width).height(KeyHeight),
        shape = JbosShapes.Small,
        focusedScale = 1.08f,
        containerColor = when {
            selected -> JbosPalette.Secondary
            primary -> JbosPalette.PanelHigh.copy(alpha = 1f)
            else -> JbosPalette.Panel
        },
        contentColor = JbosPalette.Text,
        focusedContainerColor = JbosPalette.Focus,
        focusedContentColor = JbosPalette.OnFocus,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, style = JbosType.BodyStrong, maxLines = 1)
        }
    }
}
