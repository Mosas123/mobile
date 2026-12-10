package st.monochrome.app.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import st.monochrome.app.data.SyncShapes
import st.monochrome.app.data.UserFolder
import st.monochrome.app.data.UserPlaylist
import st.monochrome.app.data.byId
import st.monochrome.app.data.folder
import st.monochrome.app.data.folderOf
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.Artwork
import st.monochrome.app.ui.components.ConfirmDialog
import st.monochrome.app.ui.components.MessageState
import st.monochrome.app.ui.components.MonoTextField
import st.monochrome.app.ui.components.PillButton
import st.monochrome.app.ui.playlist.PlaylistCover
import st.monochrome.app.ui.playlist.playlistSubtitle
import st.monochrome.app.ui.theme.Mono

fun folderSubtitle(f: UserFolder): String =
    "Folder · ${f.playlists.size} ${if (f.playlists.size == 1) "playlist" else "playlists"}"

@Composable
fun FolderCover(folder: UserFolder, modifier: Modifier = Modifier) {
    if (folder.cover != null) Artwork(folder.cover, modifier, radius = 4.dp)
    else Box(modifier.clip(RoundedCornerShape(4.dp)).background(Mono.Elevated), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Folder, null, tint = Mono.Muted, modifier = Modifier.size(28.dp))
    }
}

@Composable
fun FolderRow(folder: UserFolder, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FolderCover(folder, Modifier.size(56.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(folder.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(folderSubtitle(folder), style = MaterialTheme.typography.bodyMedium, color = Mono.Muted, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaylistMenuRow(playlist: UserPlaylist, pinned: Boolean, onClick: () -> Unit, onMenu: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onMenu).padding(start = 20.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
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
        IconButton(onClick = onMenu) { Icon(Icons.Rounded.MoreVert, "More", tint = Mono.Muted) }
    }
}

@Composable
private fun SheetAction(text: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Mono.Text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistMenuSheet(playlistId: String, onDismiss: () -> Unit) {
    val mono = LocalMono.current
    val state by mono.playlists.state.collectAsStateWithLifecycle()
    val playlist = state.byId(playlistId)
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var picking by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    LaunchedEffect(playlist == null) { if (playlist == null) onDismiss() }
    if (playlist == null) return
    val current = state.folderOf(playlist.id)
    val pinned = playlist.id in state.pinned

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Mono.Raised, dragHandle = null) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaylistCover(playlist, Modifier.size(48.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(playlist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        current?.let { "In ${it.name}" } ?: playlistSubtitle(playlist),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Mono.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            HorizontalDivider(color = Mono.Line)
            if (!picking) {
                SheetAction(if (pinned) "Unpin" else "Pin to top", if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin) {
                    mono.playlists.togglePin(playlist.id)
                    onDismiss()
                }
                SheetAction(if (current == null) "Move to folder" else "Move to another folder", Icons.AutoMirrored.Rounded.DriveFileMove) {
                    picking = true
                }
                if (current != null) SheetAction("Remove from ${current.name}", Icons.Rounded.FolderOff) {
                    mono.playlists.moveToFolder(playlist.id, null)
                    mono.toast("Removed from ${current.name}")
                    onDismiss()
                }
            } else {
                Text(
                    "Move to folder",
                    style = MaterialTheme.typography.labelLarge,
                    color = Mono.Muted,
                    modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp),
                )
                SheetAction("New folder", Icons.Rounded.CreateNewFolder) { creating = true }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(state.folders, key = { it.id }) { f ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (f.id != current?.id) {
                                    mono.playlists.moveToFolder(playlist.id, f.id)
                                    mono.toast("Moved to ${f.name}")
                                }
                                onDismiss()
                            }.padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FolderCover(f, Modifier.size(44.dp))
                            Spacer(Modifier.width(14.dp))
                            Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (f.id == current?.id) Icon(Icons.Rounded.Check, null, tint = Mono.Text)
                        }
                    }
                }
            }
        }
    }

    if (creating) FolderDialog(null, onDismiss = { creating = false }) { name, cover ->
        val f = mono.playlists.createFolder(name, cover)
        mono.playlists.moveToFolder(playlist.id, f.id)
        mono.toast("Moved to ${f.name}")
        creating = false
        onDismiss()
    }
}

@Composable
fun FolderDialog(initial: UserFolder?, onDismiss: () -> Unit, onSave: (name: String, cover: String?) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial?.name ?: "") }
    var cover by rememberSaveable { mutableStateOf(initial?.cover ?: "") }
    val coverInvalid = cover.isNotBlank() && !SyncShapes.isUrl(cover.trim())
    val canSave = name.isNotBlank() && !coverInvalid
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Mono.Raised,
        titleContentColor = Mono.Text,
        title = { Text(if (initial == null) "New folder" else "Edit folder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MonoTextField(
                    name, { name = it.take(100) }, "Name",
                    Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                )
                MonoTextField(
                    cover, { cover = it }, "Cover image URL",
                    Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    isError = coverInvalid,
                    supportingText = if (coverInvalid) "Use an https:// image link" else "Optional",
                )
            }
        },
        confirmButton = {
            TextButton(enabled = canSave, onClick = { onSave(name, cover.trim().ifEmpty { null }) }) {
                Text(if (initial == null) "Create" else "Save", color = if (canSave) Mono.Text else Mono.Faint)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mono.Muted) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddToFolderSheet(folder: UserFolder, onDismiss: () -> Unit) {
    val mono = LocalMono.current
    val state by mono.playlists.state.collectAsStateWithLifecycle()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val candidates = remember(state.playlists, folder.playlists) {
        state.playlists.filterNot { it.id in folder.playlists }.sortedByDescending { it.updatedAt }
    }
    val chosen = remember { mutableStateListOf<String>() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Mono.Raised, dragHandle = null) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Add to ${folder.name}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextButton(enabled = chosen.isNotEmpty(), onClick = {
                    mono.playlists.addToFolder(folder.id, chosen.toList())
                    onDismiss()
                }) { Text("Add", color = if (chosen.isNotEmpty()) Mono.Text else Mono.Faint) }
            }
            HorizontalDivider(color = Mono.Line)
            if (candidates.isEmpty()) Text(
                "All your playlists are already in this folder.",
                style = MaterialTheme.typography.bodyMedium,
                color = Mono.Muted,
                modifier = Modifier.padding(20.dp),
            )
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(candidates, key = { it.id }) { p ->
                    val on = p.id in chosen
                    val elsewhere = state.folderOf(p.id)
                    Row(
                        Modifier.fillMaxWidth().clickable { if (on) chosen.remove(p.id) else chosen.add(p.id) }.padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlaylistCover(p, Modifier.size(48.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                elsewhere?.let { "In ${it.name}" } ?: playlistSubtitle(p),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Mono.Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            Modifier.size(24.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Mono.Text else Mono.Elevated),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (on) Icon(Icons.Rounded.Check, null, tint = Mono.Black, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

private enum class FolderAsk { None, Edit, Delete, Add }

@Composable
fun FolderView(folderId: String, contentPadding: PaddingValues, onBack: () -> Unit) {
    val mono = LocalMono.current
    val state by mono.playlists.state.collectAsStateWithLifecycle()
    val folder = state.folder(folderId)
    var ask by remember { mutableStateOf(FolderAsk.None) }
    var menu by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(folder == null) { if (folder == null) onBack() }
    if (folder == null) return
    val lists = remember(folder.playlists, state.playlists) { folder.playlists.mapNotNull(state::byId) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "header") {
            Column(Modifier.statusBarsPadding().fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Mono.Text) }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { ask = FolderAsk.Edit }) { Icon(Icons.Rounded.Edit, "Edit folder", tint = Mono.Muted) }
                    IconButton(onClick = { ask = FolderAsk.Delete }) { Icon(Icons.Rounded.Delete, "Delete folder", tint = Mono.Muted) }
                }
                Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    FolderCover(folder, Modifier.size(96.dp))
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Folder", style = MaterialTheme.typography.labelLarge, color = Mono.Muted)
                        Text(folder.name, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${lists.size} ${if (lists.size == 1) "playlist" else "playlists"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Mono.Muted,
                        )
                    }
                }
                PillButton("Add playlists", Modifier.padding(start = 20.dp, top = 4.dp, bottom = 12.dp), icon = Icons.Rounded.Add) {
                    ask = FolderAsk.Add
                }
            }
        }
        if (lists.isEmpty()) item(key = "empty") {
            MessageState(
                "This folder is empty.",
                "Add playlists here, or use a playlist's menu to move it into this folder.",
                icon = Icons.Rounded.Folder,
            )
        }
        items(lists, key = { it.id }) { p ->
            PlaylistMenuRow(p, pinned = p.id in state.pinned, onClick = { mono.openPlaylist(p.id) }, onMenu = { menu = p.id })
        }
    }

    menu?.let { id -> PlaylistMenuSheet(id) { menu = null } }
    when (ask) {
        FolderAsk.Edit -> FolderDialog(folder, onDismiss = { ask = FolderAsk.None }) { name, cover ->
            mono.playlists.updateFolder(folder.id, name, cover)
            ask = FolderAsk.None
        }
        FolderAsk.Delete -> ConfirmDialog(
            title = "Delete folder?",
            body = "\"${folder.name}\" will be deleted. Its playlists stay in your library.",
            confirm = "Delete",
            destructive = true,
            onConfirm = {
                ask = FolderAsk.None
                mono.playlists.deleteFolder(folder.id)
                onBack()
            },
            onDismiss = { ask = FolderAsk.None },
        )
        FolderAsk.Add -> AddToFolderSheet(folder) { ask = FolderAsk.None }
        FolderAsk.None -> {}
    }
}
