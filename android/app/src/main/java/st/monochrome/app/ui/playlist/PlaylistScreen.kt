package st.monochrome.app.ui.playlist

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import st.monochrome.app.data.PlaylistSlot
import st.monochrome.app.data.SavedTrack
import st.monochrome.app.data.UserPlaylist
import st.monochrome.app.data.artistLine
import st.monochrome.app.data.byId
import st.monochrome.app.data.durationMs
import st.monochrome.app.data.images
import st.monochrome.app.data.isSaved
import st.monochrome.app.data.shareUrl
import st.monochrome.app.data.trackList
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.Artwork
import st.monochrome.app.ui.components.ConfirmDialog
import st.monochrome.app.ui.components.DetailScaffold
import st.monochrome.app.ui.components.DownloadButton
import st.monochrome.app.ui.components.Loadable
import st.monochrome.app.ui.mix.RadioMixButtons
import st.monochrome.app.ui.mix.startRadio
import st.monochrome.app.ui.components.LoadingState
import st.monochrome.app.ui.components.MessageState
import st.monochrome.app.ui.components.PlaylistSlotProvider
import st.monochrome.app.ui.components.TrackRow
import st.monochrome.app.ui.components.formatLongDuration
import st.monochrome.app.ui.theme.LocalAccent
import st.monochrome.app.ui.theme.Mono
import st.monochrome.app.ui.theme.rememberAccent

private enum class Ask { None, Edit, Delete, Share, Login }

@Composable
fun PlaylistScreen(id: String, contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val state by mono.playlists.state.collectAsStateWithLifecycle()
    val own = state.byId(id)
    var remote by remember(id) { mutableStateOf<Loadable<UserPlaylist?>>(Loadable.Loading) }
    var attempt by remember { mutableStateOf(0) }

    LaunchedEffect(id, own == null, attempt) {
        if (own != null) return@LaunchedEffect
        remote = Loadable.Loading
        remote = runCatching { mono.container.sync.publicPlaylist(id) }
            .fold({ Loadable.Ready(it) }, { Loadable.Failed(it.message ?: "Couldn't load playlist") })
    }

    if (own != null) {
        PlaylistContent(own, editable = true, pinned = id in state.pinned, contentPadding = contentPadding)
        return
    }
    when (val r = remote) {
        is Loadable.Loading -> Box(Modifier.fillMaxSize()) { LoadingState() }
        is Loadable.Failed -> Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
            MessageState("Couldn't load playlist", r.message, action = "Retry", onAction = { attempt++ })
        }
        is Loadable.Ready -> {
            val p = r.value
            if (p == null) Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
                MessageState(
                    "Playlist not found",
                    "It may be private or deleted.",
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    action = "Go back",
                    onAction = mono.back,
                )
            } else PlaylistContent(p, editable = false, pinned = false, contentPadding = contentPadding)
        }
    }
}

private data class Row2(val key: String, val item: SavedTrack)

private fun keyed(tracks: List<SavedTrack>): List<Row2> {
    val seen = HashMap<String, Int>()
    return tracks.map { s ->
        val n = seen.merge(s.track.id, 1, Int::plus) ?: 1
        Row2("t:${s.track.id}#$n", s)
    }
}

@Composable
private fun PlaylistContent(playlist: UserPlaylist, editable: Boolean, pinned: Boolean, contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val context = LocalContext.current
    val account by mono.container.account.user.collectAsStateWithLifecycle()
    val library by mono.library.state.collectAsStateWithLifecycle()
    val saved = !editable && library.isSaved("playlist", playlist.id)
    val accent = LocalAccent.current
    val listState = rememberLazyListState()
    val tint by rememberAccent(playlist.cover ?: playlist.images.firstOrNull())
    val tracks = remember(playlist.tracks) { playlist.trackList }
    val rows = remember(playlist.tracks) { keyed(playlist.tracks) }
    var reorder by rememberSaveable { mutableStateOf(false) }
    var ask by remember { mutableStateOf(Ask.None) }
    val order = remember { mutableStateListOf<Row2>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val tools = rememberPlaylistTools(playlist, editable)
    val export = rememberPlaylistExport(playlist)

    LaunchedEffect(playlist.id, playlist.name) {
        mono.library.recordRecent("playlist", playlist.id, playlist.name, "Playlist", playlist.cover ?: playlist.images.firstOrNull())
    }

    LaunchedEffect(playlist.tracks) {
        if (dragging == null) {
            order.clear()
            order.addAll(rows)
        }
    }

    fun commit() = mono.playlists.setOrder(playlist.id, order.map { it.item })

    fun share() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "${playlist.name}\n${playlist.shareUrl}")
        }
        context.startActivity(Intent.createChooser(send, null))
    }

    DetailScaffold(playlist.name, listState, tint, threshold = 520) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
            item(key = "header") {
                Column(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.45f), Mono.Black)))
                        .statusBarsPadding()
                        .padding(start = 20.dp, end = 16.dp, top = 64.dp, bottom = 8.dp),
                ) {
                    PlaylistCover(playlist, Modifier.size(200.dp).align(Alignment.CenterHorizontally), radius = 6.dp)
                    Spacer(Modifier.height(20.dp))
                    Text(playlist.name, style = MaterialTheme.typography.headlineLarge)
                    if (playlist.description.isNotBlank()) Text(
                        playlist.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Mono.Muted,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (editable) {
                            Icon(
                                if (playlist.isPublic) Icons.Rounded.Public else Icons.Rounded.Lock,
                                null,
                                tint = Mono.Muted,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            buildList {
                                if (editable) add(if (playlist.isPublic) "Public" else "Private")
                                add("${tracks.size} ${if (tracks.size == 1) "song" else "songs"}")
                                if (playlist.durationMs > 0) add(formatLongDuration(playlist.durationMs))
                            }.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Mono.Muted,
                        )
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (editable) {
                            IconButton(onClick = { mono.playlists.togglePin(playlist.id) }) {
                                Icon(
                                    if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                                    if (pinned) "Unpin" else "Pin",
                                    tint = if (pinned) Mono.Text else Mono.Muted,
                                )
                            }
                            DownloadButton(tracks, playlist.name)
                            IconButton(onClick = {
                                ask = when {
                                    account == null -> Ask.Login
                                    !playlist.isPublic -> Ask.Share
                                    else -> Ask.None.also { share() }
                                }
                            }) { Icon(Icons.Rounded.Share, "Share", tint = Mono.Muted) }
                            if (!reorder) Box {
                                var more by remember { mutableStateOf(false) }
                                IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = Mono.Muted) }
                                DropdownMenu(more, onDismissRequest = { more = false }, containerColor = Mono.Raised) {
                                    DropdownMenuItem(
                                        text = { Text("Edit details") },
                                        leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = Mono.Muted) },
                                        onClick = { more = false; ask = Ask.Edit },
                                    )
                                    if (tracks.isNotEmpty()) DropdownMenuItem(
                                        text = { Text("Start radio") },
                                        leadingIcon = { Icon(Icons.Rounded.Radio, null, tint = Mono.Muted) },
                                        onClick = { more = false; mono.startRadio(tracks, playlist.name, "playlist") },
                                    )
                                    if (tracks.size > 1) DropdownMenuItem(
                                        text = { Text("Reorder songs") },
                                        leadingIcon = { Icon(Icons.Rounded.SwapVert, null, tint = Mono.Muted) },
                                        onClick = { more = false; reorder = true },
                                    )
                                    if (tracks.isNotEmpty()) PlaylistExportItems { more = false; export(it) }
                                    DropdownMenuItem(
                                        text = { Text("Delete playlist") },
                                        leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = Mono.Muted) },
                                        onClick = { more = false; ask = Ask.Delete },
                                    )
                                }
                            }
                        } else {
                            IconButton(onClick = {
                                val now = mono.library.toggleSaved(playlist, null)
                                mono.toast(if (now) "Saved to Library" else "Removed from Library")
                            }) {
                                Icon(
                                    if (saved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    if (saved) "Remove from library" else "Save to library",
                                    tint = if (saved) accent else Mono.Muted,
                                )
                            }
                            IconButton(onClick = {
                                val copy = mono.playlists.create(playlist.name, tracks, playlist.description, playlist.cover)
                                mono.toast("Saved to your playlists")
                                mono.openPlaylist(copy.id)
                            }) { Icon(Icons.Rounded.LibraryAdd, "Save a copy", tint = Mono.Muted) }
                            IconButton(onClick = ::share) { Icon(Icons.Rounded.Share, "Share", tint = Mono.Muted) }
                            DownloadButton(tracks, playlist.name)
                            if (tracks.isNotEmpty()) RadioMixButtons("playlist", playlist.name, tracks = tracks)
                        }
                        Spacer(Modifier.weight(1f))
                        if (tracks.isNotEmpty() && !reorder) {
                            IconButton(onClick = { mono.player.play(tracks, shuffle = true, from = playlist.name) }) {
                                Icon(Icons.Rounded.Shuffle, "Shuffle", tint = Mono.Muted, modifier = Modifier.size(26.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier.size(56.dp).clip(CircleShape).background(Mono.Text)
                                    .clickable { mono.player.play(tracks, from = playlist.name) },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.PlayArrow, "Play", tint = Mono.OnText, modifier = Modifier.size(30.dp)) }
                        }
                        if (reorder) TextButton(onClick = { reorder = false }) { Text("Done", color = Mono.Text) }
                    }
                }
            }
            if (tracks.isEmpty()) item(key = "empty") {
                MessageState(
                    "This playlist is empty",
                    if (editable) "Long-press any song and choose Add to playlist." else null,
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                )
            }
            if (reorder && editable) {
                itemsIndexed(order, key = { _, r -> r.key }) { _, r ->
                    val isDragging = dragging == r.key
                    EditRow(
                        r.item,
                        modifier = if (isDragging) Modifier.zIndex(1f).graphicsLayer { translationY = dragOffset }.background(Mono.Elevated)
                        else Modifier.animateItem(),
                        handle = Modifier.pointerInput(r.key) {
                            detectDragGestures(
                                onDragStart = { dragging = r.key; dragOffset = 0f },
                                onDragEnd = { dragging = null; dragOffset = 0f; commit() },
                                onDragCancel = { dragging = null; dragOffset = 0f; commit() },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount.y
                                    dragOffset = dragStep(listState, order, r.key, dragOffset)
                                },
                            )
                        },
                        onRemove = {
                            order.removeAll { it.key == r.key }
                            commit()
                        },
                    )
                }
            } else {
                itemsIndexed(rows, key = { _, r -> r.key }) { i, r ->
                    PlaylistSlotProvider(if (editable) PlaylistSlot(playlist.id, i) else null) {
                        TrackRow(r.item.track, onClick = { mono.player.play(tracks, i, from = playlist.name) })
                    }
                }
                playlistTrackItems(tools, playlist, editable, mono)
            }
            item(key = "end") { Spacer(Modifier.height(16.dp)) }
        }
    }

    when (ask) {
        Ask.Edit -> PlaylistEditorDialog(playlist, onDismiss = { ask = Ask.None }) { name, description, cover, isPublic ->
            mono.playlists.update(playlist.id, name, description, cover, isPublic)
            ask = Ask.None
        }
        Ask.Delete -> ConfirmDialog(
            "Delete playlist?",
            "\"${playlist.name}\" will be removed from all your devices.",
            "Delete",
            onConfirm = {
                ask = Ask.None
                mono.playlists.delete(playlist.id)
                mono.toast("Playlist deleted")
                mono.back()
            },
            onDismiss = { ask = Ask.None },
            destructive = true,
        )
        Ask.Share -> ConfirmDialog(
            "Make playlist public?",
            "Only public playlists can be opened from a link. Anyone with the link will be able to view it.",
            "Make public",
            onConfirm = {
                ask = Ask.None
                mono.playlists.setPublic(playlist.id, true)
                share()
            },
            onDismiss = { ask = Ask.None },
        )
        Ask.Login -> ConfirmDialog(
            "Sign in to share",
            "Playlists are shared from your Monochrome account. Sign in so the link works for others.",
            "Sign in",
            onConfirm = {
                ask = Ask.None
                mono.openLogin()
            },
            onDismiss = { ask = Ask.None },
        )
        Ask.None -> {}
    }
}

private fun dragStep(listState: LazyListState, order: MutableList<Row2>, key: String, offset: Float): Float {
    val info = listState.layoutInfo
    val current = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return offset
    var result = offset
    val center = current.offset + result + current.size / 2f
    val target = info.visibleItemsInfo.firstOrNull { item ->
        item.key != key && (item.key as? String)?.startsWith("t:") == true &&
            center > item.offset && center < item.offset + item.size
    }
    if (target != null) {
        val from = order.indexOfFirst { it.key == key }
        val to = order.indexOfFirst { it.key == target.key }
        if (from >= 0 && to >= 0) {
            order.add(to, order.removeAt(from))
            result -= (target.offset - current.offset)
        }
    }
    val top = current.offset + result
    val bottom = top + current.size
    val edge = when {
        bottom > info.viewportEndOffset - info.afterContentPadding - 24 -> 18f
        top < info.viewportStartOffset + 120 && listState.canScrollBackward -> -18f
        else -> 0f
    }
    if (edge != 0f) result += listState.dispatchRawDelta(edge)
    return result
}

@Composable
private fun EditRow(item: SavedTrack, modifier: Modifier, handle: Modifier, onRemove: () -> Unit) {
    val t = item.track
    Row(
        modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, "Remove", tint = Mono.Muted) }
        Artwork(t.artwork, Modifier.size(44.dp), radius = 4.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.artistLine, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(handle.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.DragHandle, "Drag to reorder", tint = Mono.Muted)
        }
    }
}
