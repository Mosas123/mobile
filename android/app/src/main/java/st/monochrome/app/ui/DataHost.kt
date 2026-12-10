package st.monochrome.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import st.monochrome.app.ui.theme.Mono

@Composable
fun OfflineBanner(modifier: Modifier = Modifier) {
    val mono = LocalMono.current
    val offline by mono.container.offline.offline.collectAsStateWithLifecycle()
    val mode by mono.container.offline.mode.collectAsStateWithLifecycle()
    AnimatedVisibility(offline, modifier, enter = fadeIn(), exit = fadeOut()) {
        Pill {
            Icon(if (mode) Icons.Rounded.AirplanemodeActive else Icons.Rounded.WifiOff, null, tint = Mono.Text, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (mode) "Offline mode · only downloads play" else "No connection · only downloads play",
                style = MaterialTheme.typography.labelMedium,
                color = Mono.Text,
            )
        }
    }
}

@Composable
fun ExportHost(modifier: Modifier = Modifier) {
    val mono = LocalMono.current
    val exporter = mono.container.exporter
    val request by exporter.request.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val req = exporter.request.value
        exporter.request.value = null
        if (tree == null || req == null) return@rememberLauncherForActivityResult
        progress = 0f
        scope.launch {
            val count = runCatching { exporter.export(req, tree) { p -> withContext(Dispatchers.Main) { progress = p } } }.getOrDefault(0)
            progress = null
            mono.toast(
                when {
                    count == 0 -> "Couldn't export downloads"
                    count == 1 && req.ids.size == 1 -> "Song exported"
                    else -> "Exported $count ${if (count == 1) "song" else "songs"}"
                },
            )
        }
    }

    LaunchedEffect(request) {
        if (request == null) return@LaunchedEffect
        if (progress != null) exporter.request.value = null
        else runCatching { pick.launch(null) }.onFailure { exporter.request.value = null }
    }

    progress?.let { p ->
        Pill(modifier) {
            Text("Exporting · ${(p * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = Mono.Text)
        }
    }
}

@Composable
private fun Pill(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(
        modifier.clip(CircleShape).background(Mono.Elevated).height(28.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}
