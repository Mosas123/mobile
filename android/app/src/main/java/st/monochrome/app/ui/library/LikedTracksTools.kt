package st.monochrome.app.ui.library

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import st.monochrome.app.data.PlaylistIO
import st.monochrome.app.data.Track
import st.monochrome.app.data.active
import st.monochrome.app.data.artistLine
import st.monochrome.app.data.byId
import st.monochrome.app.data.summaryOf
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.MediaCard
import st.monochrome.app.ui.components.MessageState
import st.monochrome.app.ui.components.PillButton
import st.monochrome.app.ui.components.TrackRow
import st.monochrome.app.ui.playlist.InlineSearchField
import st.monochrome.app.ui.theme.Mono

private const val From = "Liked Tracks"

@Composable
fun LikedTracksList(tracks: List<Track>, contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val prefs = LocalContext.current.getSharedPreferences("ui", Context.MODE_PRIVATE)
    var cards by remember { mutableStateOf(prefs.getBoolean("liked_cards", false)) }
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim()
    val shown = remember(tracks, q) { if (q.isEmpty()) tracks else PlaylistIO.filter(tracks, q).map { tracks[it] } }

    if (tracks.isEmpty()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
            item(key = "empty") {
                MessageState("No liked tracks yet.", "Tap the heart on any song to save it here.", icon = Icons.Rounded.FavoriteBorder)
            }
        }
        return
    }

    val header: @Composable (Modifier) -> Unit = { m ->
        LikedHeader(tracks, query, { query = it }, cards, m) {
            cards = !cards
            prefs.edit().putBoolean("liked_cards", cards).apply()
        }
    }
    val noMatch: @Composable () -> Unit = {
        Text(
            "No matching songs",
            style = MaterialTheme.typography.bodyMedium,
            color = Mono.Muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
        )
    }

    if (cards) {
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp),
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header(Modifier) }
            if (shown.isEmpty()) item(key = "nomatch", span = { GridItemSpan(maxLineSpan) }) { noMatch() }
            itemsIndexed(shown, key = { _, t -> t.id }) { i, t ->
                MediaCard(t.title, t.artistLine, t.artwork, onClick = { mono.player.play(shown, i, from = From) }, modifier = Modifier.fillMaxWidth())
            }
        }
    } else {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
            item(key = "header") { header(Modifier.padding(horizontal = 20.dp)) }
            if (shown.isEmpty()) item(key = "nomatch") { noMatch() }
            itemsIndexed(shown, key = { _, t -> t.id }) { i, t ->
                TrackRow(t, onClick = { mono.player.play(shown, i, from = From) })
            }
        }
    }
}

@Composable
private fun LikedHeader(tracks: List<Track>, query: String, onQuery: (String) -> Unit, cards: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val mono = LocalMono.current
    val downloads by mono.downloads.state.collectAsStateWithLifecycle()
    val playable = remember(tracks) { tracks.filter { it.playable } }
    val s = remember(downloads, playable) { downloads.summaryOf(playable) }
    val done = s.total > 0 && s.completed == s.total
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "${tracks.size} ${if (tracks.size == 1) "song" else "songs"}",
                style = MaterialTheme.typography.bodyMedium,
                color = Mono.Muted,
                modifier = Modifier.weight(1f),
            )
            PillButton("Shuffle", icon = Icons.Rounded.Shuffle) { mono.player.play(tracks, shuffle = true, from = From) }
            PillButton("Play", filled = true, icon = Icons.Rounded.PlayArrow) { mono.player.play(tracks, from = From) }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            InlineSearchField(query, onQuery, "Search liked songs", Modifier.weight(1f))
            IconButton(onClick = onToggle) {
                Icon(
                    if (cards) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                    if (cards) "List view" else "Card view",
                    tint = Mono.Muted,
                )
            }
        }
        Row(Modifier.padding(top = 4.dp, bottom = 8.dp)) {
            when {
                s.pending > 0 -> PillButton("Downloading…", icon = Icons.Rounded.Stop) {
                    mono.downloads.cancel(playable.map { it.id }.filter { downloads.byId[it]?.active == true })
                }
                done -> PillButton("Downloaded", icon = Icons.Rounded.DownloadForOffline) { mono.toast("All liked songs are downloaded") }
                else -> PillButton("Download all", icon = Icons.Rounded.ArrowCircleDown) {
                    mono.download(playable)
                }
            }
        }
    }
}
