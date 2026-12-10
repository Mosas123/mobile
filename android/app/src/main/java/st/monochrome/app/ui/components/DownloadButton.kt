package st.monochrome.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import st.monochrome.app.data.Track
import st.monochrome.app.data.active
import st.monochrome.app.data.byId
import st.monochrome.app.data.done
import st.monochrome.app.data.summaryOf
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.theme.LocalAccent
import st.monochrome.app.ui.theme.Mono

@Composable
fun DownloadButton(tracks: List<Track>, name: String, modifier: Modifier = Modifier) {
    val mono = LocalMono.current
    val state by mono.downloads.state.collectAsStateWithLifecycle()
    val accent = LocalAccent.current
    val playable = remember(tracks) { tracks.filter { it.playable } }
    val s = remember(state, playable) { state.summaryOf(playable) }
    val done = s.total > 0 && s.completed == s.total
    var confirm by remember { mutableStateOf(false) }

    IconButton(
        onClick = {
            when {
                s.pending > 0 -> mono.downloads.cancel(playable.map { it.id }.filter { state.byId[it]?.active == true })
                done -> confirm = true
                else -> mono.download(playable)
            }
        },
        enabled = playable.isNotEmpty(),
        modifier = modifier,
    ) {
        when {
            s.pending > 0 -> Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { s.completed / s.total.toFloat() },
                    modifier = Modifier.size(26.dp),
                    color = accent,
                    trackColor = Mono.Line,
                    strokeWidth = 2.dp,
                )
                Icon(Icons.Rounded.Stop, "Cancel download", tint = Mono.Text, modifier = Modifier.size(12.dp))
            }
            done -> Icon(Icons.Rounded.DownloadForOffline, "Remove download", tint = accent, modifier = Modifier.size(28.dp))
            else -> Icon(Icons.Rounded.ArrowCircleDown, "Download", tint = Mono.Muted, modifier = Modifier.size(28.dp))
        }
    }

    if (confirm) ConfirmDialog(
        "Remove download?",
        "\"$name\" will no longer be available offline.",
        "Remove",
        onConfirm = {
            confirm = false
            mono.downloads.remove(playable.map { it.id })
        },
        onDismiss = { confirm = false },
        destructive = true,
        extra = {
            TextButton(onClick = {
                confirm = false
                mono.container.exporter.request(playable.map { it.id }.filter { state.byId[it]?.done == true }, true)
            }) { Text("Export to folder", color = Mono.Text) }
        },
    )
}
