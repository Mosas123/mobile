package st.monochrome.app.ui.settings

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import st.monochrome.app.AppContainer
import st.monochrome.app.data.Transcoder
import st.monochrome.app.data.done
import st.monochrome.app.data.formatBytes
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.ConfirmDialog
import st.monochrome.app.ui.components.monoSwitchColors
import st.monochrome.app.ui.theme.Mono
import st.monochrome.core.DownloadFormat

private val coverSizes = listOf(80, 160, 320, 640, 1280)

private val DownloadFormat.label: String
    get() = when (this) {
        DownloadFormat.ORIGINAL -> "FLAC"
        DownloadFormat.ALAC -> "Apple Lossless"
        DownloadFormat.AAC -> "AAC 256kbps"
        DownloadFormat.OPUS -> "Opus 256kbps"
    }

private val DownloadFormat.detail: String
    get() = when (this) {
        DownloadFormat.ORIGINAL -> "Original file · .flac"
        DownloadFormat.ALAC -> "Lossless · .m4a"
        DownloadFormat.AAC -> "Lossy · .m4a"
        DownloadFormat.OPUS -> "Lossy · .opus"
    }

private enum class Backup { Library, Settings }

@Composable
fun DataSettingsScreen(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val context = LocalContext.current
    val core = mono.container.core
    val scope = rememberCoroutineScope()
    val downloads by mono.downloads.state.collectAsStateWithLifecycle()
    val done = remember(downloads.items) { downloads.items.filter { it.done }.map { it.track.id } }
    val formats = remember { Transcoder.supported }
    var settings by remember { mutableStateOf(core.dataSettings()) }
    var cacheBytes by remember { mutableLongStateOf(-1L) }
    var resetting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var pickingCover by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf<Backup?>(null) }
    var importing by remember { mutableStateOf<Backup?>(null) }

    LaunchedEffect(Unit) { cacheBytes = cacheSize(context, mono.container) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val kind = exporting
        exporting = null
        if (uri == null || kind == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val json = if (kind == Backup.Library) core.exportLibraryJson() else core.exportSettingsJson()
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray()) }
                }.isSuccess
            }
            mono.toast(if (!ok) "Couldn't create the backup" else if (kind == Backup.Library) "Library exported" else "Settings exported")
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val kind = importing
        importing = null
        if (uri == null || kind == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val json = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                    if (kind == Backup.Library) core.importLibraryJson(json) else core.importSettingsJson(json)
                }.isSuccess
            }
            if (kind == Backup.Library) {
                mono.toast(if (ok) "Library imported successfully!" else "Failed to import library. Please check the file format.")
            } else {
                settings = core.dataSettings()
                mono.toast(if (ok) "Settings imported successfully!" else "Failed to import settings. Please check the file format.")
            }
        }
    }

    fun backup(kind: Backup) {
        exporting = kind
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        save.launch("monochrome-${if (kind == Backup.Library) "library" else "settings"}-$date.json")
    }

    fun restore(kind: Backup) {
        importing = kind
        open.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = !busy).padding(contentPadding)) {
        Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = mono.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Mono.Text) }
            Text("Data", style = MaterialTheme.typography.titleLarge)
        }
        DataGroup("Backups")
        DataRow("Library Backup", "Export or import your library and history as JSON") {
            SmallButton("Export") { backup(Backup.Library) }
            SmallButton("Import") { restore(Backup.Library) }
        }
        DataRow("Settings Backup", "Export or import all app settings as JSON") {
            SmallButton("Export") { backup(Backup.Settings) }
            SmallButton("Import") { restore(Backup.Settings) }
        }
        DataDivider()
        DataGroup("Exported files")
        formats.forEach { f ->
            val pick = {
                core.setDownloadFormat(f)
                settings = core.dataSettings()
            }
            DataRow(f.label, f.detail, onClick = pick) {
                RadioButton(
                    selected = settings.format == f,
                    onClick = pick,
                    colors = RadioButtonDefaults.colors(selectedColor = Mono.Text, unselectedColor = Mono.Faint),
                )
            }
        }
        Text(
            "Lossless downloads are converted when you export them. Other downloads keep their format.",
            style = MaterialTheme.typography.bodySmall,
            color = Mono.Faint,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        DataRow("Cover Art Size", "${settings.coverSize}x${settings.coverSize} · Size of embedded cover art", onClick = { pickingCover = true }) {
            Box {
                IconButton(onClick = { pickingCover = true }) { Icon(Icons.Rounded.UnfoldMore, "Cover Art Size", tint = Mono.Muted) }
                DropdownMenu(pickingCover, onDismissRequest = { pickingCover = false }, containerColor = Mono.Raised) {
                    coverSizes.forEach { s ->
                        DropdownMenuItem(
                            text = { Text("${s}x$s", color = if (s == settings.coverSize) Mono.Text else Mono.Muted) },
                            onClick = {
                                pickingCover = false
                                core.setCoverSize(s)
                                settings = core.dataSettings()
                            },
                        )
                    }
                }
            }
        }
        DataRow(
            "Export all downloads",
            if (done.isEmpty()) "No downloaded songs yet" else "Save ${done.size} ${if (done.size == 1) "song" else "songs"} to a folder, one folder per album",
        ) {
            if (done.isNotEmpty()) SmallButton("Export") { mono.container.exporter.request(done, true) }
        }
        DataDivider()
        DataGroup("Storage")
        DataRow("Cache", "Artwork and audio · " + if (cacheBytes < 0) "Calculating…" else formatBytes(cacheBytes)) {
            SmallButton("Clear Cache") {
                scope.launch {
                    clearCaches(context, mono.container)
                    cacheBytes = cacheSize(context, mono.container)
                    mono.toast("Cache cleared")
                }
            }
        }
        DataRow(
            "Reset local data",
            "Clear settings, cache, downloads and library on this device. Cloud-synced data will not be affected.",
            danger = true,
            onClick = { resetting = true },
        )
        Spacer(Modifier.height(24.dp))
    }

    if (resetting) ConfirmDialog(
        "Reset Local Data",
        "This will clear all local data including settings, cache, and library. Cloud-synced data will not be affected.\n\nAre you sure you want to continue?",
        "Reset",
        onConfirm = {
            resetting = false
            busy = true
            scope.launch {
                core.resetLocalData()
                listOf("downloads", "api", "session", "stream_probes").forEach {
                    context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().apply()
                }
                mono.container.offline.setMode(false)
                clearCaches(context, mono.container)
                settings = core.dataSettings()
                cacheBytes = cacheSize(context, mono.container)
                busy = false
                mono.toast("Local data reset")
            }
        },
        onDismiss = { resetting = false },
        destructive = true,
    )
}

@Composable
fun OfflineModeRow() {
    val mono = LocalMono.current
    val on by mono.container.offline.mode.collectAsStateWithLifecycle()
    DataRow("Offline mode", "Only play downloaded songs", onClick = { mono.container.offline.setMode(!on) }) {
        Switch(checked = on, onCheckedChange = mono.container.offline::setMode, colors = monoSwitchColors())
    }
}

@Composable
fun RemoveDownloadsRow() {
    val mono = LocalMono.current
    val state by mono.downloads.state.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    if (state.items.isEmpty()) return
    DataRow("Remove all downloads", "${state.completed} ${if (state.completed == 1) "song" else "songs"} · ${formatBytes(state.totalBytes)}") {
        SmallButton("Remove all", danger = true) { confirm = true }
    }
    if (confirm) ConfirmDialog(
        "Remove all downloads?",
        "Downloaded songs will be removed from this device. Your library isn't affected.",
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

@Composable
fun DownloadLocationRow() {
    val mono = LocalMono.current
    val state by mono.downloads.state.collectAsStateWithLifecycle()
    val mover = mono.container.downloadFolder
    val folder = state.settings.folder
    val name = remember(folder) { folder?.let(mover::label) }
    val inFolder = state.items.count { it.uri != null }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            mover.choose(tree)
            mono.toast("Downloads will be saved to ${mover.label(tree.toString())}")
        }
    }
    val choose = { runCatching { pick.launch(null) }; Unit }
    DataRow(
        "Download location",
        if (name == null) "Inside the app · only Monochrome can see these files" else "$name · Artist/Album/Track, visible to other apps",
        onClick = choose,
    ) {
        if (folder != null) SmallButton("In app") {
            mover.reset()
            mono.toast("New downloads stay inside the app")
        }
        SmallButton(if (folder == null) "Choose" else "Change", onClick = choose)
    }
    if (folder != null || inFolder > 0) Text(
        if (folder != null) "Songs you already downloaded move there too. Removing a download deletes its file."
        else "$inFolder ${if (inFolder == 1) "song stays" else "songs stay"} in the folder you picked before.",
        style = MaterialTheme.typography.bodySmall,
        color = Mono.Faint,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

@Composable
fun DataLinkRow() {
    val mono = LocalMono.current
    DataRow("Data", "Backups, export formats, cache and local data", onClick = mono.openData)
}

private suspend fun cacheSize(context: Context, container: AppContainer): Long = withContext(Dispatchers.IO) {
    runCatching { container.audioCache.cacheSpace }.getOrDefault(0L) +
        dirSize(File(context.cacheDir, "images")) + dirSize(File(context.cacheDir, "http"))
}

private fun dirSize(dir: File): Long = dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

private suspend fun clearCaches(context: Context, container: AppContainer) {
    val loader = SingletonImageLoader.get(context)
    loader.memoryCache?.clear()
    withContext(Dispatchers.IO) {
        val c = container.audioCache
        c.keys.toList().forEach { runCatching { c.removeResource(it) } }
        loader.diskCache?.clear()
        runCatching { container.http.cache?.evictAll() }
        container.core.streams().clearCache()
        File(context.cacheDir, "export").listFiles()?.forEach { it.delete() }
    }
}

@Composable
private fun DataGroup(title: String) {
    Text(
        title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = Mono.Muted,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp),
    )
}

@Composable
private fun DataDivider() {
    HorizontalDivider(color = Mono.Line, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun DataRow(
    title: String,
    subtitle: String,
    danger: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
        }
        trailing()
    }
}

@Composable
private fun SmallButton(text: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = if (danger) MaterialTheme.colorScheme.error else Mono.Text,
        modifier = Modifier.clickable(onClick = onClick).padding(8.dp),
    )
}
