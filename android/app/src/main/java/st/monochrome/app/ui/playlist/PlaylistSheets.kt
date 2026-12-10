package st.monochrome.app.ui.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import st.monochrome.app.data.SyncShapes
import st.monochrome.app.data.Track
import st.monochrome.app.data.UserPlaylist
import st.monochrome.app.data.byId
import st.monochrome.app.data.images
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.Artwork
import st.monochrome.app.ui.components.MonoTextField
import st.monochrome.app.ui.components.monoSwitchColors
import st.monochrome.app.ui.theme.Mono

@Composable
fun PlaylistCover(playlist: UserPlaylist, modifier: Modifier = Modifier, radius: Dp = 4.dp) {
    val cover = playlist.cover
    val images = remember(playlist.tracks, cover) { playlist.images }
    when {
        cover != null -> Artwork(cover, modifier, radius = radius)
        images.size < 4 -> Artwork(images.firstOrNull(), modifier, radius = radius)
        else -> Column(modifier.clip(RoundedCornerShape(radius)).background(Mono.Raised)) {
            for (r in 0..1) Row(Modifier.weight(1f).fillMaxWidth()) {
                for (c in 0..1) Artwork(images[r * 2 + c], Modifier.weight(1f).fillMaxSize(), radius = 0.dp)
            }
        }
    }
}

fun playlistSubtitle(p: UserPlaylist): String =
    "Playlist · ${p.tracks.size} ${if (p.tracks.size == 1) "song" else "songs"}"

@Composable
fun PlaylistListRow(playlist: UserPlaylist, pinned: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistCover(playlist, Modifier.size(56.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(playlist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (pinned) {
                    Icon(Icons.Rounded.PushPin, null, tint = Mono.Text, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(playlistSubtitle(playlist), style = MaterialTheme.typography.bodyMedium, color = Mono.Muted, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(tracks: List<Track>, onDismiss: () -> Unit) {
    val mono = LocalMono.current
    val state by mono.playlists.state.collectAsStateWithLifecycle()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var creating by remember { mutableStateOf(false) }
    val ordered = remember(state) {
        val pins = state.pinned.mapNotNull(state::byId)
        pins + state.playlists.filterNot { it.id in state.pinned }.sortedByDescending { it.updatedAt }
    }

    fun addTo(p: UserPlaylist) {
        val added = mono.playlists.addTracks(p.id, tracks)
        mono.toast(
            when {
                added == 0 -> "Already in ${p.name}"
                added == 1 -> "Added to ${p.name}"
                else -> "Added $added songs to ${p.name}"
            },
        )
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Mono.Raised, dragHandle = null) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Text(
                if (tracks.size == 1) "Add to playlist" else "Add ${tracks.size} songs to playlist",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(20.dp),
            )
            HorizontalDivider(color = Mono.Line)
            Row(
                Modifier.fillMaxWidth().clickable { creating = true }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)).background(Mono.Elevated), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, tint = Mono.Text)
                }
                Spacer(Modifier.width(14.dp))
                Text("New playlist", style = MaterialTheme.typography.titleMedium)
            }
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(ordered, key = { it.id }) { p ->
                    val contains = tracks.size == 1 && p.tracks.any { it.track.id == tracks[0].id }
                    Row(
                        Modifier.fillMaxWidth().clickable { addTo(p) }.padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlaylistCover(p, Modifier.size(48.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (contains) "Already added" else "${p.tracks.size} ${if (p.tracks.size == 1) "song" else "songs"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Mono.Muted,
                            )
                        }
                    }
                }
            }
            if (ordered.isEmpty()) Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = Mono.Faint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text("You don't have any playlists yet.", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            }
        }
    }

    if (creating) PlaylistEditorDialog(
        initial = null,
        onDismiss = { creating = false },
    ) { name, description, cover, isPublic ->
        val p = mono.playlists.create(name, tracks, description, cover, isPublic)
        mono.toast("Added to ${p.name}")
        creating = false
        onDismiss()
    }
}

@Composable
fun PlaylistEditorDialog(
    initial: UserPlaylist?,
    onDismiss: () -> Unit,
    onSave: (name: String, description: String, cover: String?, isPublic: Boolean) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial?.name ?: "") }
    var description by rememberSaveable { mutableStateOf(initial?.description ?: "") }
    var cover by rememberSaveable { mutableStateOf(initial?.cover ?: "") }
    var isPublic by rememberSaveable { mutableStateOf(initial?.isPublic ?: false) }
    val coverInvalid = cover.isNotBlank() && !SyncShapes.isUrl(cover.trim())
    val canSave = name.isNotBlank() && !coverInvalid

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Mono.Raised,
        titleContentColor = Mono.Text,
        title = { Text(if (initial == null) "New playlist" else "Edit playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MonoTextField(
                    name, { name = it.take(100) }, "Name",
                    Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                )
                MonoTextField(
                    description, { description = it.take(500) }, "Description",
                    Modifier.fillMaxWidth(),
                    singleLine = false,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                MonoTextField(
                    cover, { cover = it }, "Cover image URL",
                    Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    isError = coverInvalid,
                    supportingText = if (coverInvalid) "Use an https:// image link" else "Leave empty to use album covers",
                )
                Row(
                    Modifier.fillMaxWidth().clickable { isPublic = !isPublic }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Public", style = MaterialTheme.typography.titleSmall, color = Mono.Text)
                        Text("Anyone with the link can view it", style = MaterialTheme.typography.bodySmall, color = Mono.Muted)
                    }
                    Switch(
                        checked = isPublic,
                        onCheckedChange = { isPublic = it },
                        colors = monoSwitchColors(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canSave, onClick = { onSave(name, description, cover.trim().ifEmpty { null }, isPublic) }) {
                Text(if (initial == null) "Create" else "Save", color = if (canSave) Mono.Text else Mono.Faint)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mono.Muted) } },
    )
}
