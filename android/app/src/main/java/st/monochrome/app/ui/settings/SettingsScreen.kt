package st.monochrome.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import st.monochrome.app.BuildConfig
import st.monochrome.app.data.CatalogApi
import st.monochrome.app.data.StreamQuality
import st.monochrome.app.data.detail
import st.monochrome.app.data.formatBytes
import st.monochrome.app.data.label
import st.monochrome.app.ui.HomeSettingsRoute
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.Artwork
import st.monochrome.app.ui.components.MonoTextField
import st.monochrome.app.ui.components.monoSwitchColors
import st.monochrome.app.ui.theme.Mono

@Composable
fun SettingsScreen(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val context = LocalContext.current
    val lib by mono.library.state.collectAsStateWithLifecycle()
    val downloads by mono.downloads.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val user by mono.container.account.user.collectAsStateWithLifecycle()
    val profile by mono.container.account.profile.collectAsStateWithLifecycle()
    var cacheBytes by remember { mutableLongStateOf(-1L) }
    var scrobbling by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        cacheBytes = withContext(Dispatchers.IO) { mono.container.audioCache.cacheSpace }
    }
    if (scrobbling) return ScrobblingScreen(contentPadding) { scrobbling = false }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding)) {
        Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = mono.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Mono.Text) }
            Text("Settings", style = MaterialTheme.typography.titleLarge)
        }
        Group("Account")
        Row(
            Modifier.fillMaxWidth().clickable { if (user == null) mono.openLogin() else mono.openAccount() }
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val u = user
            if (u != null) {
                Artwork(profile?.avatarUrl ?: u.image, Modifier.size(44.dp), circle = true)
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (u == null) "Sign in" else profile?.displayName ?: u.name ?: profile?.username ?: "Your account",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    if (u == null) "Sync your library and playlists with monochrome.st" else u.email ?: "Manage your account",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Mono.Muted,
                )
            }
        }
        Divider()
        Group("Display")
        Column(Modifier.fillMaxWidth().clickable { mono.openAppearance() }.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Text("Appearance", style = MaterialTheme.typography.titleMedium)
            Text("Theme, colors and text size", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
        }
        Divider()
        Group("Streaming quality")
        StreamQuality.entries.forEach { q ->
            Row(
                Modifier.fillMaxWidth().clickable { mono.player.setQuality(q) }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(q.label, style = MaterialTheme.typography.titleMedium)
                    Text(q.detail, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
                }
                RadioButton(
                    selected = lib.quality == q,
                    onClick = { mono.player.setQuality(q) },
                    colors = RadioButtonDefaults.colors(selectedColor = Mono.Text, unselectedColor = Mono.Faint),
                )
            }
        }
        Text(
            "Applies to songs you start after changing it.",
            style = MaterialTheme.typography.bodySmall,
            color = Mono.Faint,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        Divider()
        Group("Playback")
        Row(
            Modifier.fillMaxWidth().clickable { mono.player.setAutoplay(!lib.autoplay) }.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Autoplay", style = MaterialTheme.typography.titleMedium)
                Text("Keep playing similar songs when your queue ends", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            }
            Switch(
                checked = lib.autoplay,
                onCheckedChange = mono.player::setAutoplay,
                colors = monoSwitchColors(),
            )
        }
        Row(
            Modifier.fillMaxWidth().clickable(onClick = mono.openPlaybackSettings).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Speed, crossfade & volume", style = MaterialTheme.typography.titleMedium)
                Text("Playback speed, gapless, crossfade and ReplayGain", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            }
        }
        Row(
            Modifier.fillMaxWidth().clickable { mono.navigate(HomeSettingsRoute) }.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Home page", style = MaterialTheme.typography.titleMedium)
                Text("Choose what shows on Home", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            }
        }
        AudioEffectsRow()
        Row(Modifier.fillMaxWidth().clickable { scrobbling = true }.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Column {
                Text("Scrobbling", style = MaterialTheme.typography.titleMedium)
                Text("Last.fm, ListenBrainz, Libre.fm and more", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            }
        }
        OfflineModeRow()
        Divider()
        Group("Downloads")
        val downloadQuality = downloads.settings.quality
        (listOf<StreamQuality?>(null) + StreamQuality.entries).forEach { q ->
            Row(
                Modifier.fillMaxWidth().clickable { mono.downloads.setQuality(q) }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(q?.label ?: "Same as streaming", style = MaterialTheme.typography.titleMedium)
                    Text(q?.detail ?: "Currently ${lib.quality.label}", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
                }
                RadioButton(
                    selected = downloadQuality == q,
                    onClick = { mono.downloads.setQuality(q) },
                    colors = RadioButtonDefaults.colors(selectedColor = Mono.Text, unselectedColor = Mono.Faint),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().clickable { mono.downloads.setDownloadLiked(!downloads.settings.liked) }
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Download liked songs", style = MaterialTheme.typography.titleMedium)
                Text("Keep every liked song available offline", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            }
            Switch(
                checked = downloads.settings.liked,
                onCheckedChange = mono.downloads::setDownloadLiked,
                colors = monoSwitchColors(),
            )
        }
        DownloadLocationRow()
        Text(
            "${downloads.completed} ${if (downloads.completed == 1) "song" else "songs"} · ${formatBytes(downloads.totalBytes)} used. Manage them in Library.",
            style = MaterialTheme.typography.bodySmall,
            color = Mono.Faint,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        RemoveDownloadsRow()
        Divider()
        Group("Storage")
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Audio cache", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (cacheBytes < 0) "Calculating…" else "%.1f MB of 768 MB used".format(cacheBytes / 1_048_576.0),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Mono.Muted,
                )
            }
            Text(
                "Clear",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clickable {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            val c = mono.container.audioCache
                            c.keys.toList().forEach { runCatching { c.removeResource(it) } }
                        }
                        cacheBytes = withContext(Dispatchers.IO) { mono.container.audioCache.cacheSpace }
                        mono.toast("Cache cleared")
                    }
                }.padding(8.dp),
            )
        }
        DataLinkRow()
        Divider()
        Group("Advanced")
        Row(Modifier.fillMaxWidth().clickable(onClick = mono.openBlocked).padding(horizontal = 20.dp, vertical = 12.dp)) {
            Column {
                Text("Blocked content", style = MaterialTheme.typography.titleMedium)
                Text("Manage blocked artists, albums and tracks", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            }
        }
        ApiRow()
        Divider()
        Group("About")
        Row(
            Modifier.fillMaxWidth().clickable {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://monochrome.st")))
            }.padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Column {
                Text("Monochrome", style = MaterialTheme.typography.titleMedium)
                Text("Version ${BuildConfig.VERSION_NAME} · monochrome.st", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            }
        }
        Row(
            Modifier.fillMaxWidth().clickable {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://monochrome.st/donate")))
            }.padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Column {
                Text("Support Monochrome", style = MaterialTheme.typography.titleMedium)
                Text("Monochrome is free and runs on donations.", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Group(title: String) {
    Text(
        title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = Mono.Muted,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp),
    )
}

@Composable
private fun Divider() {
    HorizontalDivider(color = Mono.Line, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun ApiRow() {
    val mono = LocalMono.current
    val root by mono.container.apiRoot.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    val custom = root != CatalogApi.DEFAULT_API_ROOT
    Row(
        Modifier.fillMaxWidth().clickable { editing = true }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("API URL", style = MaterialTheme.typography.titleMedium)
            Text(if (custom) root.removePrefix("https://") else "Default", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
        }
    }
    if (editing) ApiDialog(root, custom, onDismiss = { editing = false })
}

@Composable
private fun ApiDialog(root: String, custom: Boolean, onDismiss: () -> Unit) {
    val mono = LocalMono.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(if (custom) root else "") }
    var error by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!testing) onDismiss() },
        containerColor = Mono.Raised,
        titleContentColor = Mono.Text,
        textContentColor = Mono.Muted,
        title = { Text("Custom API URL") },
        text = {
            Column {
                Text(
                    "Point the app at your own Monochrome-compatible API. Search, albums, artists and streaming will use it.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(14.dp))
                MonoTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    label = "https://your-api.example.com",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    isError = error != null,
                    supportingText = error ?: if (testing) "Checking…" else null,
                    enabled = !testing,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !testing,
                onClick = {
                    val n = CatalogApi.normalizeRoot(text)
                    if (n == null) {
                        if (text.isBlank()) {
                            mono.container.setApiRoot(null)
                            onDismiss()
                        } else error = "Enter a valid URL"
                        return@TextButton
                    }
                    testing = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                val req = Request.Builder().url("$n/catalog/search?q=test").header("Accept", "application/json").build()
                                mono.container.http.newCall(req).execute().use { r ->
                                    r.isSuccessful && r.body.string().trimStart().startsWith("{")
                                }
                            }.getOrDefault(false)
                        }
                        testing = false
                        if (ok) {
                            mono.container.setApiRoot(if (n == CatalogApi.DEFAULT_API_ROOT) null else n)
                            mono.toast("API URL saved")
                            onDismiss()
                        } else error = "Couldn't reach a compatible API at that URL"
                    }
                },
            ) { Text("Save", color = Mono.Text) }
        },
        dismissButton = {
            Row {
                if (custom) TextButton(
                    enabled = !testing,
                    onClick = {
                        mono.container.setApiRoot(null)
                        mono.toast("Using default API")
                        onDismiss()
                    },
                ) { Text("Reset", color = Mono.Muted) }
                TextButton(enabled = !testing, onClick = onDismiss) { Text("Cancel", color = Mono.Muted) }
            }
        },
    )
}
