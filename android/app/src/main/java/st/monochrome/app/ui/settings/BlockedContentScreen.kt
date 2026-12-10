package st.monochrome.app.ui.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.ConfirmDialog
import st.monochrome.app.ui.components.MessageState
import st.monochrome.app.ui.theme.Mono

private data class BlockedRow(val id: String, val title: String, val artist: String, val at: Long)

@Composable
fun BlockedContentScreen(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val menu = mono.container.menu
    val blocked by menu.blocked.collectAsStateWithLifecycle()
    var clearing by remember { mutableStateOf(false) }
    val content = blocked.content
    val artists = content.artists.map { BlockedRow(it.id, it.name, "", it.blockedAt) }
    val albums = content.albums.map { BlockedRow(it.id, it.title, it.artist, it.blockedAt) }
    val tracks = content.tracks.map { BlockedRow(it.id, it.title, it.artist, it.blockedAt) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.statusBarsPadding().fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = mono.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Mono.Text) }
            Text("Blocked content", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (!blocked.isEmpty) TextButton(onClick = { clearing = true }) {
                Text("Clear all", color = MaterialTheme.colorScheme.error)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
            if (blocked.isEmpty) item {
                Spacer(Modifier.height(40.dp))
                MessageState(
                    "No blocked content",
                    "Blocked artists, albums and tracks are hidden from search, recommendations and your queue.",
                    icon = Icons.Rounded.Block,
                )
            }
            section("Artists", artists) { menu.unblockArtist(it.id) }
            section("Albums", albums) { menu.unblockAlbum(it.id) }
            section("Tracks", tracks) { menu.unblockTrack(it.id) }
        }
    }

    if (clearing) ConfirmDialog(
        title = "Clear all blocked content?",
        body = "Are you sure you want to unblock all artists, albums, and tracks?",
        confirm = "Unblock all",
        destructive = true,
        onConfirm = {
            menu.unblockAll()
            mono.toast("All content unblocked")
            clearing = false
        },
        onDismiss = { clearing = false },
    )
}

private fun LazyListScope.section(title: String, rows: List<BlockedRow>, unblock: (BlockedRow) -> Unit) {
    if (rows.isEmpty()) return
    item(key = "h-$title") {
        Text(
            "${title.uppercase()} (${rows.size})",
            style = MaterialTheme.typography.labelSmall,
            color = Mono.Muted,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp),
        )
    }
    items(rows, key = { "$title-${it.id}" }) { row -> BlockedItem(row) { unblock(row) } }
}

@Composable
private fun BlockedItem(row: BlockedRow, onUnblock: () -> Unit) {
    val mono = LocalMono.current
    val date = remember(row.at) { if (row.at > 0) DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(row.at)) else null }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(row.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(row.artist.ifEmpty { null }, date).joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = Mono.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            "Unblock",
            style = MaterialTheme.typography.labelLarge,
            color = Mono.Text,
            modifier = Modifier.clip(CircleShape).border(1.dp, Mono.Line, CircleShape).clickable {
                onUnblock()
                mono.toast("Unblocked ${row.title}")
            }.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}
