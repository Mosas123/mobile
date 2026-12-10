package st.monochrome.app.ui.library

import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import st.monochrome.app.data.formatBytes
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.monoSwitchColors
import st.monochrome.app.ui.theme.LocalAccent
import st.monochrome.app.ui.theme.Mono

@Composable
fun DownloadsStorage(modifier: Modifier = Modifier) {
    val mono = LocalMono.current
    val state by mono.downloads.state.collectAsStateWithLifecycle()
    val offline by mono.container.offline.mode.collectAsStateWithLifecycle()
    val accent = LocalAccent.current
    var free by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(state.totalBytes) {
        free = withContext(Dispatchers.IO) { runCatching { StatFs(Environment.getDataDirectory().path).availableBytes }.getOrNull() }
    }
    val used = state.totalBytes
    val total = used + (free ?: 0L)
    val fraction = if (total > 0) (used.toDouble() / total).toFloat() else 0f
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mono.Elevated.copy(alpha = 0.6f)).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(formatBytes(used), style = MaterialTheme.typography.headlineSmall, color = Mono.Text)
            Text(
                " · ${state.completed} ${if (state.completed == 1) "song" else "songs"}",
                style = MaterialTheme.typography.bodyMedium,
                color = Mono.Muted,
                modifier = Modifier.padding(bottom = 3.dp),
            )
            Spacer(Modifier.weight(1f))
            free?.let {
                Text("${formatBytes(it)} free", style = MaterialTheme.typography.bodySmall, color = Mono.Muted, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Mono.Line)) {
            if (used > 0) Box(
                Modifier.fillMaxHeight().widthIn(min = 6.dp).fillMaxWidth(fraction).clip(CircleShape)
                    .background(if (accent == Mono.DefaultAccent) Mono.Text else accent),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp).clickable { mono.container.offline.setMode(!offline) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Offline mode", style = MaterialTheme.typography.titleMedium, color = Mono.Text)
                Text("Only play downloaded songs", style = MaterialTheme.typography.bodySmall, color = Mono.Muted)
            }
            Switch(checked = offline, onCheckedChange = mono.container.offline::setMode, colors = monoSwitchColors())
        }
    }
}
