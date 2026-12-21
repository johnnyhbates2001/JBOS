package dev.jbos.tv.ui.profiles

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.jbos.data.repo.ProfileRepository
import dev.jbos.domain.rules.Profile
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.focusProgress
import dev.jbos.tv.ui.components.jbosFocus
import dev.jbos.tv.ui.theme.JbosFocus
import dev.jbos.tv.ui.theme.JbosMotion
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosType
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The chip colours, by [Profile.colorIndex]: as many as Profiles.COLORS. */
val ProfileColors = listOf(
    Color(0xFF8D929C), // household grey
    Color(0xFF4F8DF7), // blue
    Color(0xFFE5703A), // orange
    Color(0xFF5BD38A), // green
    Color(0xFFC86BE0), // purple
    Color(0xFFF2C94C), // yellow
)

fun Profile.color(): Color = ProfileColors[colorIndex.mod(ProfileColors.size)]

/** Profiles for the rail chip, its picker and Settings → Profiles (TODO 10). */
class ProfilesViewModel(private val repo: ProfileRepository) : ViewModel() {
    val profiles: StateFlow<List<Profile>> = repo.profiles.stateIn(viewModelScope, SharingStarted.Eagerly, listOf(Profile.HOUSEHOLD))
    val active: StateFlow<Profile> = repo.active.stateIn(viewModelScope, SharingStarted.Eagerly, Profile.HOUSEHOLD)

    fun switchTo(profile: Profile) { viewModelScope.launch { repo.switchTo(profile.id) } }
    fun add(name: String, thenUse: Boolean = false) {
        viewModelScope.launch { repo.add(name)?.let { if (thenUse) repo.switchTo(it.id) } }
    }
    fun rename(profile: Profile, name: String) { viewModelScope.launch { repo.rename(profile.id, name) } }
    fun nextColor(profile: Profile) { viewModelScope.launch { repo.setColor(profile.id, profile.colorIndex + 1) } }
    fun delete(profile: Profile) { viewModelScope.launch { repo.delete(profile.id) } }
}

/** A round coloured badge with the profile's first letter. */
@Composable
fun ProfileAvatar(profile: Profile, size: Dp = 28.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(profile.color(), CircleShape), contentAlignment = Alignment.Center) {
        Text(profile.initial, style = JbosType.BodyStrong, color = JbosPalette.OnFocus)
    }
}

/** The rail's top item: who is watching. OK opens the picker. */
@Composable
fun ProfileChip(profile: Profile, expanded: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val p = focusProgress(focused)
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.height(44.dp).then(if (expanded) Modifier.fillMaxWidth() else Modifier.width(44.dp))
            .jbosFocus(JbosFocus.Surface, p, JbosShapes.Pill),
        shape = ClickableSurfaceDefaults.shape(JbosShapes.Pill),
        scale = ClickableSurfaceDefaults.scale(scale = 1f, focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = JbosPalette.Text,
            focusedContainerColor = JbosPalette.Focus,
            focusedContentColor = JbosPalette.OnFocus,
        ),
    ) {
        Row(
            Modifier.fillMaxHeight().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ProfileAvatar(profile)
            if (expanded) Text(profile.name, style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Who's watching? A full-screen choice: one big avatar per profile, the one in use focused first. */
@Composable
fun ProfilePickerDialog(
    profiles: List<Profile>,
    active: Profile,
    onPick: (Profile) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ProfilePicker(profiles, active, onPick)
    }
}

/** The picker's page itself (the dialog's content). */
@Composable
fun ProfilePicker(profiles: List<Profile>, active: Profile, onPick: (Profile) -> Unit) {
    run {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(JbosPalette.Base.copy(alpha = 0.96f), Color.Black))),
            contentAlignment = Alignment.Center,
        ) {
            val first = remember { FocusRequester() }
            InitialFocus(first)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Who's watching?", style = JbosType.Display, color = JbosPalette.Text)
                Spacer(Modifier.height(48.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.Top) {
                    profiles.forEach { profile ->
                        ProfileTile(
                            profile,
                            inUse = profile.id == active.id,
                            onClick = { onPick(profile) },
                            modifier = if (profile.id == active.id) Modifier.focusRequester(first) else Modifier,
                        )
                    }
                }
                Spacer(Modifier.height(48.dp))
                Text(
                    if (profiles.size == 1) "Add people in Settings → Profiles. Each has their own favourites and Continue watching."
                    else "Add, rename or remove people in Settings → Profiles.",
                    style = JbosType.Meta,
                    color = JbosPalette.Tertiary,
                )
            }
        }
    }
}

@Composable
private fun ProfileTile(profile: Profile, inUse: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, tween(JbosMotion.FocusInMs), label = "profile")
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.width(TileSize + 24.dp),
        shape = ClickableSurfaceDefaults.shape(JbosShapes.Panel),
        scale = ClickableSurfaceDefaults.scale(scale = 1f, focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = JbosPalette.Text,
            focusedContainerColor = Color.Transparent,
            focusedContentColor = JbosPalette.Text,
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(TileSize)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .border(if (focused) 4.dp else 0.dp, if (focused) JbosPalette.Text else Color.Transparent, CircleShape)
                    .padding(if (focused) 8.dp else 0.dp)
                    .background(profile.color(), CircleShape)
                    .alpha(if (focused) 1f else 0.85f),
                contentAlignment = Alignment.Center,
            ) {
                Text(profile.initial, style = JbosType.Display.copy(fontSize = 56.sp), color = JbosPalette.OnFocus)
            }
            Spacer(Modifier.height(18.dp))
            Text(
                profile.name,
                style = JbosType.Headline,
                color = if (focused) JbosPalette.Text else JbosPalette.Secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (inUse) "Watching now" else "",
                style = JbosType.Meta,
                color = JbosPalette.Accent,
                modifier = Modifier.height(20.dp),
            )
        }
    }
}

private val TileSize = 132.dp
