package st.monochrome.app.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import st.monochrome.app.data.ItemRef
import st.monochrome.app.data.byId
import st.monochrome.app.data.done
import st.monochrome.app.data.formatBytes
import st.monochrome.app.data.inFolders
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.AlbumCard
import st.monochrome.app.ui.components.ArtistCard
import st.monochrome.app.ui.components.ConfirmDialog
import st.monochrome.app.ui.components.MessageState
import st.monochrome.app.ui.components.PillButton
import st.monochrome.app.ui.components.TrackRow
import st.monochrome.app.ui.playlist.PlaylistEditorDialog
import st.monochrome.app.ui.search.ListRow
import st.monochrome.app.ui.theme.LocalAccent
import st.monochrome.app.ui.theme.Mono

private val Tabs = listOf("Liked Tracks", "Albums", "Artists", "Playlists and Mixes", "Downloads")

@Composable
fun LibraryScreen(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    var folderId by rememberSaveable { mutableStateOf<String?>(null) }
    val pager = rememberPagerState { Tabs.size }
    val scope = rememberCoroutineScope()
    val accent = LocalAccent.current

    folderId?.let { id ->
        BackHandler { folderId = null }
        FolderView(id, contentPadding) { folderId = null }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.statusBarsPadding().fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Library", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { mono.openCollection("history") }) { Icon(Icons.Rounded.History, "Recently played", tint = Mono.Text) }
            IconButton(onClick = mono.openSettings) { Icon(Icons.Rounded.Settings, "Settings", tint = Mono.Text) }
        }
        SecondaryScrollableTabRow(
            selectedTabIndex = pager.currentPage,
            containerColor = Color.Transparent,
            contentColor = Mono.Text,
            edgePadding = 12.dp,
            minTabWidth = 0.dp,
            indicator = {
                TabRowDefaults.SecondaryIndicator(
                    Modifier.tabIndicatorOffset(pager.currentPage, matchContentSize = true),
                    color = if (accent == Mono.DefaultAccent) Mono.Text else accent,
                )
            },
            divider = { HorizontalDivider(color = Mono.Line) },
        ) {
            Tabs.forEachIndexed { i, title ->
                Tab(
                    selected = pager.currentPage == i,
                    onClick = { scope.launch { pager.animateScrollToPage(i) } },
                    selectedContentColor = Mono.Text,
                    unselectedContentColor = Mono.Muted,
                    text = { Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1) },
                )
            }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { it }) { page ->
            when (page) {
                0 -> LikedTracksPage(contentPadding)
                1 -> AlbumsPage(contentPadding)
                2 -> ArtistsPage(contentPadding)
                3 -> PlaylistsPage(contentPadding) { folderId = it }
                else -> DownloadsPage(contentPadding)
            }
        }
    }
}

@Composable
private fun LikedTracksPage(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val lib by mono.library.state.collectAsStateWithLifecycle()
    val tracks = remember(lib.liked) { lib.liked.map { it.track } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        if (tracks.isEmpty()) {
            item(key = "empty") {
                MessageState("No liked tracks yet.", "Tap the heart on any song to save it here.", icon = Icons.Rounded.FavoriteBorder)
            }
            return@LazyColumn
        }
        item(key = "actions") {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "${tracks.size} ${if (tracks.size == 1) "song" else "songs"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Mono.Muted,
                    modifier = Modifier.weight(1f),
                )
                PillButton("Shuffle", icon = Icons.Rounded.Shuffle) { mono.player.play(tracks, shuffle = true, from = "Liked Tracks") }
                PillButton("Play", filled = true, icon = Icons.Rounded.PlayArrow) { mono.player.play(tracks, from = "Liked Tracks") }
            }
        }
        itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
            TrackRow(t, onClick = { mono.player.play(tracks, i, from = "Liked Tracks") })
        }
    }
}

@Composable
private fun AlbumsPage(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val lib by mono.library.state.collectAsStateWithLifecycle()
    if (lib.albums.isEmpty()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
            item(key = "empty") { MessageState("No liked albums yet.", "Save albums to find them here.", icon = Icons.Rounded.Album) }
        }
        return
    }
    LazyVerticalGrid(
        GridCells.Adaptive(150.dp),
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(lib.albums, key = { it.album.id }) { s ->
            AlbumCard(s.album, onClick = { mono.open(s.album) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ArtistsPage(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val lib by mono.library.state.collectAsStateWithLifecycle()
    if (lib.artists.isEmpty()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
            item(key = "empty") { MessageState("No liked artists yet.", "Follow artists to find them here.", icon = Icons.Rounded.Person) }
        }
        return
    }
    LazyVerticalGrid(
        GridCells.Adaptive(104.dp),
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(lib.artists, key = { it.artist.id }) { s ->
            ArtistCard(s.artist, onClick = { mono.open(s.artist) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun PlaylistsPage(contentPadding: PaddingValues, openFolder: (String) -> Unit) {
    val mono = LocalMono.current
    val state by mono.playlists.state.collectAsStateWithLifecycle()
    val lib by mono.library.state.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var creatingFolder by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<String?>(null) }
    val folders = remember(state.folders) { state.folders.sortedByDescending { it.createdAt } }
    val pinned = remember(state.pinned, state.playlists) { state.pinned.mapNotNull(state::byId) }
    val others = remember(state.playlists, state.pinned, state.folders) {
        val hidden = state.inFolders
        state.playlists.filter { it.id !in state.pinned && it.id !in hidden }.sortedByDescending { it.updatedAt }
    }
    val saved = lib.saved
    val empty = folders.isEmpty() && state.playlists.isEmpty() && saved.isEmpty()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "actions") {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PillButton("New playlist", icon = Icons.Rounded.Add) { creating = true }
                PillButton("New folder", icon = Icons.Rounded.CreateNewFolder) { creatingFolder = true }
            }
        }
        if (empty) item(key = "empty") {
            MessageState("No liked playlists or mixes yet.", "Create a playlist or save one to see it here.", icon = Icons.AutoMirrored.Rounded.QueueMusic)
        }
        items(folders, key = { "f:" + it.id }) { f -> FolderRow(f) { openFolder(f.id) } }
        items(pinned, key = { "p:" + it.id }) { p ->
            PlaylistMenuRow(p, pinned = true, onClick = { mono.openPlaylist(p.id) }, onMenu = { menu = p.id })
        }
        items(others, key = { "u:" + it.id }) { p ->
            PlaylistMenuRow(p, pinned = false, onClick = { mono.openPlaylist(p.id) }, onMenu = { menu = p.id })
        }
        if (saved.isNotEmpty()) {
            item(key = "savedHeader") {
                Text(
                    "Saved playlists and mixes",
                    style = MaterialTheme.typography.titleMedium,
                    color = Mono.Muted,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 4.dp),
                )
            }
            items(saved, key = { "s:" + it.kind + it.id }) { s -> SavedRow(s) }
        }
        item(key = "bottom") { Spacer(Modifier.padding(bottom = 8.dp)) }
    }

    menu?.let { id -> PlaylistMenuSheet(id) { menu = null } }
    if (creating) PlaylistEditorDialog(null, onDismiss = { creating = false }) { name, description, cover, isPublic ->
        val p = mono.playlists.create(name, emptyList(), description, cover, isPublic)
        creating = false
        mono.openPlaylist(p.id)
    }
    if (creatingFolder) FolderDialog(null, onDismiss = { creatingFolder = false }) { name, cover ->
        mono.playlists.createFolder(name, cover)
        creatingFolder = false
    }
}

@Composable
private fun SavedRow(item: ItemRef) {
    val mono = LocalMono.current
    val accent = LocalAccent.current
    ListRow(
        item.artwork,
        item.title,
        item.subtitle,
        trailing = {
            IconButton(onClick = {
                mono.library.toggleSaved(item)
                mono.toast("Removed from Library")
            }) { Icon(Icons.Rounded.Favorite, "Remove from library", tint = accent) }
        },
    ) {
        if (item.kind == "playlist") mono.openPlaylist(item.id)
        else mono.toast("Mixes can be played on the web for now")
    }
}

@Composable
private fun DownloadsPage(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val state by mono.downloads.state.collectAsStateWithLifecycle()
    val ready = remember(state.items) { state.items.filter { it.done }.map { it.track } }
    var confirm by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        if (state.items.isEmpty()) {
            item(key = "empty") {
                MessageState(
                    "No downloads yet.",
                    "Download songs, albums and playlists to listen offline.",
                    icon = Icons.Rounded.DownloadForOffline,
                )
            }
            return@LazyColumn
        }
        item(key = "summary") {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${state.completed} ${if (state.completed == 1) "song" else "songs"} · ${formatBytes(state.totalBytes)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Mono.Muted,
                    )
                    if (state.pending > 0) Text(
                        "Downloading ${state.pending} more",
                        style = MaterialTheme.typography.bodySmall,
                        color = Mono.Muted,
                    )
                }
                if (ready.isNotEmpty()) {
                    PillButton("Shuffle", icon = Icons.Rounded.Shuffle) { mono.player.play(ready, shuffle = true, from = "Downloads") }
                    PillButton("Play", filled = true, icon = Icons.Rounded.PlayArrow) { mono.player.play(ready, from = "Downloads") }
                }
            }
        }
        item(key = "manage") {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.failed > 0) PillButton("Retry ${state.failed} failed", icon = Icons.Rounded.Refresh) { mono.downloads.retryFailed() }
                PillButton("Remove all", icon = Icons.Rounded.DeleteOutline) { confirm = true }
            }
        }
        items(state.items, key = { it.track.id }) { d ->
            TrackRow(d.track, onClick = {
                val i = ready.indexOfFirst { it.id == d.track.id }
                if (i >= 0) mono.player.play(ready, i, from = "Downloads")
                else mono.player.play(listOf(d.track), from = "Downloads")
            })
        }
    }
    if (confirm) ConfirmDialog(
        "Remove all downloads?",
        "This frees ${formatBytes(state.totalBytes)}. Songs will no longer be available offline.",
        "Remove all",
        onConfirm = {
            confirm = false
            mono.downloads.removeAll()
            mono.toast("Downloads removed")
        },
        onDismiss = { confirm = false },
        destructive = true,
    )
}
