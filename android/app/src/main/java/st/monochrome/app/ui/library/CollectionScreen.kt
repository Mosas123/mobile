package st.monochrome.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import st.monochrome.app.data.artistLine
import st.monochrome.app.data.typeLabel
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.DetailScaffold
import st.monochrome.app.ui.components.MessageState
import st.monochrome.app.ui.components.TrackRow
import st.monochrome.app.ui.search.ListRow
import st.monochrome.app.ui.theme.Mono

@Composable
fun CollectionScreen(kind: String, contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val lib by mono.library.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val title = when (kind) {
        "liked" -> "Liked Songs"
        "history" -> "Recently played"
        else -> "Saved albums"
    }
    val tracks = when (kind) {
        "liked" -> lib.liked.map { it.track }
        "history" -> lib.history.map { it.track }
        else -> emptyList()
    }
    val tint = if (kind == "liked") Color(0xFF8A8A8A) else Color(0xFF4A4A4A)

    DetailScaffold(title, listState, tint, threshold = 240) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
            item {
                Column(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.45f), Color.Black)))
                        .statusBarsPadding()
                        .padding(start = 20.dp, end = 16.dp, top = 72.dp, bottom = 8.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.displayMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (kind == "albums") "${lib.albums.size} albums" else "${tracks.size} ${if (tracks.size == 1) "song" else "songs"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Mono.Muted,
                    )
                    if (tracks.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (kind == "history") TextButton(onClick = mono.library::clearHistory) { Text("Clear", color = Mono.Muted) }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { mono.player.play(tracks, shuffle = true, from = title) }) {
                            Icon(Icons.Rounded.Shuffle, "Shuffle", tint = Mono.Muted, modifier = Modifier.size(26.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.size(56.dp).clip(CircleShape).background(Mono.Text).clickable { mono.player.play(tracks, from = title) },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.PlayArrow, "Play", tint = Color.Black, modifier = Modifier.size(30.dp)) }
                    }
                }
            }
            if (kind == "albums") {
                if (lib.albums.isEmpty()) item { MessageState("No saved albums", "Tap + on any album to save it.", icon = Icons.Rounded.Album) }
                items(lib.albums, key = { it.album.id }) { s ->
                    ListRow(s.album.artwork, s.album.title, "${s.album.typeLabel} · ${s.album.artistLine}") { mono.open(s.album) }
                }
            } else {
                if (tracks.isEmpty()) item {
                    if (kind == "liked") MessageState("Songs you like will appear here", "Tap the heart in the player to save a song.", icon = Icons.Rounded.FavoriteBorder)
                    else MessageState("Nothing played yet", "Your listening history stays on this device.", icon = Icons.Rounded.History)
                }
                itemsIndexed(tracks, key = { i, t -> if (kind == "history") "$i-${t.id}" else t.id }) { i, t ->
                    TrackRow(t, onClick = { mono.player.play(tracks, i, from = title) })
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}
