package st.monochrome.app.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import st.monochrome.app.data.Profile
import st.monochrome.app.data.Profiles
import st.monochrome.app.data.SearchResults
import st.monochrome.app.data.SyncShapes
import st.monochrome.app.data.artistLine
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.Artwork
import st.monochrome.app.ui.components.MonoTextField
import st.monochrome.app.ui.components.monoSwitchColors
import st.monochrome.app.ui.theme.Mono
import st.monochrome.core.FavoriteAlbum

private const val MAX_FAVORITES = 5

@Composable
fun ProfileEditorDialog(profile: Profile?, fallbackName: String?, onDismiss: () -> Unit) {
    val mono = LocalMono.current
    val account = mono.container.account
    val scope = rememberCoroutineScope()
    var displayName by remember { mutableStateOf(profile?.displayName ?: fallbackName ?: "") }
    var username by remember { mutableStateOf(profile?.username ?: "") }
    var avatar by remember { mutableStateOf(profile?.avatarUrl ?: "") }
    var banner by remember { mutableStateOf(profile?.banner ?: "") }
    var about by remember { mutableStateOf(profile?.about ?: "") }
    var website by remember { mutableStateOf(profile?.website ?: "") }
    var lastfm by remember { mutableStateOf(profile?.lastfmUsername ?: "") }
    var status by remember { mutableStateOf(profile?.status) }
    val albums = remember { mutableStateListOf<FavoriteAlbum>().apply { addAll(profile?.favoriteAlbums.orEmpty()) } }
    var publicPlaylists by remember { mutableStateOf(profile?.publicPlaylists ?: true) }
    var publicLastfm by remember { mutableStateOf(profile?.publicLastfm ?: true) }
    var usernameError by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val avatarInvalid = avatar.isNotBlank() && !SyncShapes.isUrl(avatar.trim())
    val bannerInvalid = banner.isNotBlank() && !SyncShapes.isUrl(banner.trim())
    val websiteInvalid = website.isNotBlank() && !SyncShapes.isUrl(website.trim())
    val canSave = !busy && username.isNotBlank() && !avatarInvalid && !bannerInvalid && !websiteInvalid

    fun save() {
        val newUsername = username.trim()
        val base = profile ?: Profile()
        val next = base.copy(
            username = newUsername,
            displayName = displayName.trim().ifEmpty { null },
            avatarUrl = avatar.trim().ifEmpty { null },
            about = about.trim().ifEmpty { null },
            website = website.trim().ifEmpty { null },
            banner = banner.trim().ifEmpty { null },
            status = status,
            lastfmUsername = lastfm.trim().ifEmpty { null },
            favoriteAlbums = albums.take(MAX_FAVORITES),
            publicPlaylists = publicPlaylists,
            publicLastfm = publicLastfm,
        )
        busy = true
        error = null
        usernameError = null
        scope.launch {
            try {
                if (newUsername != profile?.username && account.isUsernameTaken(newUsername)) {
                    usernameError = "Username is already taken"
                    return@launch
                }
                mono.container.profiles.save(next)
                mono.toast("Profile saved")
                onDismiss()
            } catch (e: Exception) {
                error = e.message ?: "Couldn't save profile"
            } finally {
                busy = false
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(Modifier.fillMaxSize().background(Mono.Raised).statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = !busy, onClick = onDismiss) { Icon(Icons.Rounded.Close, "Cancel", tint = Mono.Text) }
                Text("Edit profile", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(enabled = canSave, onClick = ::save) {
                    if (busy) CircularProgressIndicator(color = Mono.Muted, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    else Text("Save", color = if (canSave) Mono.Text else Mono.Faint)
                }
            }
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MonoTextField(displayName, { displayName = it.take(64) }, "Display name", Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                MonoTextField(
                    username, { username = it.replace(" ", "").take(32); usernameError = null }, "Username",
                    Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                    isError = usernameError != null,
                    supportingText = usernameError ?: if (username.isBlank()) "Username cannot be empty" else null,
                )
                UrlField(avatar, { avatar = it }, "Avatar image URL", avatarInvalid)
                UrlField(banner, { banner = it }, "Banner image URL", bannerInvalid)
                StatusPicker(status) { status = it }
                FavoritesPicker(albums)
                MonoTextField(about, { about = it.take(500) }, "About me", Modifier.fillMaxWidth(), singleLine = false)
                UrlField(website, { website = it }, "Website", websiteInvalid, "Use an https:// link")
                MonoTextField(
                    lastfm, { lastfm = it.replace(" ", "") }, "Last.fm username",
                    Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                )
                Text("PRIVACY", style = MaterialTheme.typography.labelSmall, color = Mono.Muted, modifier = Modifier.padding(top = 8.dp))
                ToggleRow("Public playlists", "Show your public playlists on your profile", publicPlaylists) { publicPlaylists = it }
                ToggleRow("Show Last.fm link & stats", "Show your scrobbles and top music on your profile", publicLastfm) { publicLastfm = it }
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.size(24.dp))
            }
        }
    }
}

@Composable
private fun UrlField(value: String, onChange: (String) -> Unit, label: String, invalid: Boolean, hint: String = "Use an https:// image link") {
    MonoTextField(
        value, onChange, label,
        Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
        isError = invalid,
        supportingText = if (invalid) hint else null,
    )
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Mono.Muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, colors = monoSwitchColors())
    }
}

@Composable
private fun rememberSearch(query: String): SearchResults? {
    val mono = LocalMono.current
    var results by remember { mutableStateOf<SearchResults?>(null) }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            results = null
            return@LaunchedEffect
        }
        delay(300)
        runCatching { mono.container.catalog.search(q) }.onSuccess { results = it }
    }
    return if (query.isBlank()) null else results
}

@Composable
private fun PickerRow(artwork: String?, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(artwork, Modifier.size(40.dp), radius = 4.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Mono.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val box = RoundedCornerShape(10.dp)

@Composable
private fun StatusPicker(status: String?, onChange: (String?) -> Unit) {
    var query by remember { mutableStateOf("") }
    val results = rememberSearch(query)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Status (Listening to…)", style = MaterialTheme.typography.labelMedium, color = Mono.Muted)
        MonoTextField(query, { query = it }, "Search for a song or album…", Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
        results?.let { r ->
            Column(Modifier.fillMaxWidth().clip(box).background(Mono.Elevated).padding(vertical = 4.dp)) {
                r.tracks.take(3).forEach { t ->
                    PickerRow(t.artwork, t.title, "Song · ${t.artistLine}") { onChange(Profiles.status(t)); query = "" }
                }
                r.albums.take(3).forEach { a ->
                    PickerRow(a.artwork, a.title, "Album · ${a.artistLine}") { onChange(Profiles.status(a)); query = "" }
                }
                if (r.tracks.isEmpty() && r.albums.isEmpty()) Text("No results", style = MaterialTheme.typography.bodySmall, color = Mono.Faint, modifier = Modifier.padding(12.dp))
            }
        }
        Profiles.status(status)?.let { s ->
            Row(Modifier.fillMaxWidth().clip(box).background(Mono.Elevated).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(s.image, Modifier.size(32.dp), radius = 4.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    s.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Mono.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                IconButton(onClick = { onChange(null) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.Close, "Clear status", tint = Mono.Muted, modifier = Modifier.size(18.dp)) }
            }
        }
    }
}

@Composable
private fun FavoritesPicker(albums: MutableList<FavoriteAlbum>) {
    var query by remember { mutableStateOf("") }
    val results = rememberSearch(query)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Favorite albums (max $MAX_FAVORITES)", style = MaterialTheme.typography.labelMedium, color = Mono.Muted)
        albums.forEachIndexed { i, a ->
            Column(Modifier.fillMaxWidth().clip(box).background(Mono.Elevated).padding(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Artwork(a.cover, Modifier.size(40.dp), radius = 4.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(a.artist, style = MaterialTheme.typography.bodySmall, color = Mono.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { albums.removeAt(i) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.Close, "Remove ${a.title}", tint = Mono.Muted, modifier = Modifier.size(18.dp)) }
                }
                MonoTextField(
                    a.description, { albums[i] = a.copy(description = it.take(200)) }, "Why is this a favorite?",
                    Modifier.fillMaxWidth(),
                    singleLine = false,
                )
            }
        }
        if (albums.size >= MAX_FAVORITES) {
            Text("Max $MAX_FAVORITES albums reached", style = MaterialTheme.typography.bodySmall, color = Mono.Faint)
        } else {
            MonoTextField(query, { query = it }, "Search for an album…", Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
            results?.let { r ->
                val options = r.albums.filter { o -> albums.none { it.id == o.id } }.take(5)
                Column(Modifier.fillMaxWidth().clip(box).background(Mono.Elevated).padding(vertical = 4.dp)) {
                    options.forEach { o ->
                        PickerRow(o.artwork, o.title, o.artistLine) {
                            if (albums.size < MAX_FAVORITES) albums.add(Profiles.favorite(o))
                            query = ""
                        }
                    }
                    if (options.isEmpty()) Text("No albums found", style = MaterialTheme.typography.bodySmall, color = Mono.Faint, modifier = Modifier.padding(12.dp))
                }
            }
        }
    }
}
