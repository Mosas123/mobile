package st.monochrome.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Calendar
import st.monochrome.app.data.Album
import st.monochrome.app.data.Artist
import st.monochrome.app.data.ExploreFeed
import st.monochrome.app.data.HomePrefs
import st.monochrome.app.data.Shelf
import st.monochrome.app.data.Track
import st.monochrome.app.data.byId
import st.monochrome.app.data.images
import st.monochrome.app.ui.GenreRoute
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.AlbumCard
import st.monochrome.app.ui.components.ArtistCard
import st.monochrome.app.ui.components.Artwork
import st.monochrome.app.ui.components.MediaCard
import st.monochrome.app.ui.components.TrackRow
import st.monochrome.app.ui.theme.Mono

private data class Shortcut(val title: String, val artwork: String?, val icon: ImageVector?, val brush: Brush?, val onClick: () -> Unit)

private data class JumpItem(val key: String, val title: String, val subtitle: String, val artwork: String?, val circle: Boolean, val onClick: () -> Unit)

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

private val SongRowHeight = 62.dp

@Composable
fun HomeScreen(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val feed = mono.container.home
    val lib by mono.library.state.collectAsStateWithLifecycle()
    val lists by mono.playlists.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var genre by rememberSaveable { mutableIntStateOf(0) }
    val hasActivity = lib.history.isNotEmpty() || lib.liked.isNotEmpty() || lists.playlists.isNotEmpty()

    val songs by feed.songs.collectAsStateWithLifecycle()
    val albums by feed.albums.collectAsStateWithLifecycle()
    val artists by feed.artists.collectAsStateWithLifecycle()
    val genres by feed.genres.collectAsStateWithLifecycle()
    val explore by feed.explore.collectAsStateWithLifecycle()
    val prefs = mono.container.homePrefs
    val showSongs by prefs.flow(HomePrefs.SONGS).collectAsStateWithLifecycle()
    val showAlbums by prefs.flow(HomePrefs.ALBUMS).collectAsStateWithLifecycle()
    val showArtists by prefs.flow(HomePrefs.ARTISTS).collectAsStateWithLifecycle()
    val showJump by prefs.flow(HomePrefs.JUMP).collectAsStateWithLifecycle()
    val showPicks by prefs.flow(HomePrefs.PICKS).collectAsStateWithLifecycle()
    val picks = rememberEditorsPicks(tab == 2)

    LaunchedEffect(hasActivity, tab) { if (hasActivity && tab == 0) feed.ensure() }
    LaunchedEffect(showPicks) { if (!showPicks && tab == 2) tab = 0 }
    LaunchedEffect(tab, genre) {
        if (tab == 1) {
            feed.ensureGenres()
            feed.ensureExplore(genre)
        }
    }

    val recentAlbums = remember(lib.history) {
        lib.history.map { it.track }.filter { it.albumId != null }.distinctBy { it.albumId }.take(6)
    }
    val shortcuts = buildList {
        if (lib.liked.isNotEmpty()) add(
            Shortcut("Liked Songs", null, Icons.Rounded.Favorite, Brush.linearGradient(listOf(Color(0xFF3A3A3A), Color(0xFF8A8A8A)))) {
                mono.openCollection("liked")
            },
        )
        recentAlbums.take(if (lib.liked.isNotEmpty()) 5 else 6).forEach { t ->
            add(Shortcut(t.albumTitle ?: t.title, t.artwork, null, null) { mono.openAlbumOf(t) })
        }
    }
    val jump = remember(lib.recents, lists.playlists) {
        val fromRecents = lib.recents.map { r ->
            val own = if (r.kind == "playlist") lists.byId(r.id) else null
            JumpItem(
                key = r.kind + ":" + r.id,
                title = own?.name ?: r.title,
                subtitle = when (r.kind) {
                    "album" -> r.subtitle.ifBlank { "Album" }
                    "artist" -> "Artist"
                    "mix" -> "Mix"
                    else -> "Playlist"
                },
                artwork = own?.let { it.cover ?: it.images.firstOrNull() } ?: r.artwork,
                circle = r.kind == "artist",
            ) {
                when (r.kind) {
                    "album" -> mono.openAlbum(r.id)
                    "artist" -> mono.openArtist(r.id)
                    "mix" -> mono.openMix(r.id)
                    else -> mono.openPlaylist(r.id)
                }
            }
        }
        val seen = fromRecents.mapTo(HashSet()) { it.key }
        val extra = lists.playlists.sortedByDescending { it.updatedAt }.filter { "playlist:${it.id}" !in seen }.map { p ->
            JumpItem("playlist:${p.id}", p.name, "Playlist", p.cover ?: p.images.firstOrNull(), false) { mono.openPlaylist(p.id) }
        }
        (fromRecents + extra).take(12)
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "header") {
            Row(
                Modifier.statusBarsPadding().fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(greeting(), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { mono.openCollection("history") }) { Icon(Icons.Rounded.History, "History", tint = Mono.Text) }
                IconButton(onClick = mono.openSettings) { Icon(Icons.Rounded.Settings, "Settings", tint = Mono.Text) }
            }
        }
        item(key = "tabs") {
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Home", tab == 0) { tab = 0 }
                Chip("Explore", tab == 1) { tab = 1 }
                if (showPicks) Chip("Editor's picks", tab == 2) { tab = 2 }
            }
        }

        if (tab == 0) {
            if (shortcuts.isNotEmpty()) item(key = "shortcuts") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shortcuts.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { ShortcutTile(it, Modifier.weight(1f)) }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            if (!hasActivity) {
                item(key = "welcome") { Welcome() }
            } else {
                if (showJump && jump.isNotEmpty()) {
                    item(key = "jumpHeader") {
                        ShelfHeader("Jump back in", if (lib.recents.isNotEmpty()) Icons.Rounded.Delete else null, "Clear recents") {
                            mono.library.clearRecents()
                        }
                    }
                    item(key = "jump") {
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(jump, key = { it.key }) { j ->
                                MediaCard(j.title, j.subtitle, j.artwork, j.onClick, width = 140.dp, circle = j.circle)
                            }
                        }
                    }
                }
                if (showSongs) {
                    item(key = "songsHeader") {
                        ShelfHeader("Recommended songs", Icons.Rounded.Refresh, "Refresh", enabled = !songs.loading) { feed.refreshSongs() }
                    }
                    item(key = "songs") {
                        SongsShelf(songs, "No song recommendations found.", "Failed to load song recommendations.", "Recommended songs")
                    }
                }
                if (showAlbums) {
                    item(key = "albumsHeader") {
                        ShelfHeader("Recommended albums", Icons.Rounded.Refresh, "Refresh", enabled = !albums.loading) { feed.refreshAlbums() }
                    }
                    item(key = "albums") {
                        AlbumsShelf(albums, "Tell us more about what you like so we can recommend albums!", "Failed to load album recommendations.")
                    }
                }
                if (showArtists) {
                    item(key = "artistsHeader") {
                        ShelfHeader("Recommended artists", Icons.Rounded.Refresh, "Refresh", enabled = !artists.loading) { feed.refreshArtists() }
                    }
                    item(key = "artists") {
                        ArtistsShelf(artists, "Listen to more music to get artist recommendations.", "Failed to load artist recommendations.")
                    }
                }
            }
        } else if (tab == 1) {
            exploreContent(genres.map { it.id to it.name }, genre, { id ->
                if (id == 0) genre = 0 else mono.navigate(GenreRoute(id, genres.firstOrNull { it.id == id }?.name.orEmpty()))
            }, explore[genre] ?: ExploreFeed())
        } else {
            editorsPicks(picks)
        }
        item(key = "end") { Spacer(Modifier.height(24.dp)) }
    }
}

private fun LazyListScope.exploreContent(
    genres: List<Pair<Int, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    data: ExploreFeed,
) {
    item(key = "genres") {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 4.dp),
        ) {
            item(key = 0) { Chip("All", selected == 0) { onSelect(0) } }
            items(genres, key = { it.first }) { (id, name) -> Chip(name, selected == id) { onSelect(id) } }
        }
    }
    item(key = "newHeader") { ShelfHeader("New & Noteworthy") }
    item(key = "new") { AlbumsShelf(data.newAlbums, "No new releases found.", "Failed to load new releases.") }
    item(key = "tracksHeader") { ShelfHeader("Trending Tracks") }
    item(key = "tracks") { SongsShelf(data.tracks, "No trending tracks found.", "Failed to load trending tracks.", "Trending Tracks") }
    item(key = "topHeader") { ShelfHeader("Trending Albums") }
    item(key = "top") { AlbumsShelf(data.albums, "No trending albums found.", "Failed to load trending albums.") }
}

private fun <T> Shelf<T>.pending() = items.isEmpty() && (loading || at == 0L) && !failed

@Composable
internal fun ShelfHeader(
    title: String,
    icon: ImageVector? = null,
    description: String? = null,
    enabled: Boolean = true,
    onAction: () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 24.dp, bottom = 8.dp).height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (icon != null) IconButton(onClick = onAction, enabled = enabled) {
            Icon(icon, description, tint = if (enabled) Mono.Muted else Mono.Faint)
        }
    }
}

@Composable
internal fun Placeholder(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = Mono.Muted,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
    )
}

@Composable
internal fun SongsShelf(shelf: Shelf<Track>, empty: String, failed: String, from: String) {
    val mono = LocalMono.current
    val height = SongRowHeight * 4
    when {
        shelf.pending() -> Column(Modifier.padding(horizontal = 20.dp)) {
            repeat(4) {
                Row(Modifier.height(SongRowHeight), verticalAlignment = Alignment.CenterVertically) {
                    Skeleton(Modifier.size(48.dp), 4.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Skeleton(Modifier.width(180.dp).height(14.dp), 3.dp)
                        Spacer(Modifier.height(8.dp))
                        Skeleton(Modifier.width(110.dp).height(11.dp), 3.dp)
                    }
                }
            }
        }
        shelf.items.isEmpty() -> Placeholder(if (shelf.failed) failed else empty)
        else -> {
            val tracks = shelf.items
            LazyHorizontalGrid(GridCells.Fixed(4), Modifier.fillMaxWidth().height(height)) {
                itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                    TrackRow(t, onClick = { mono.player.play(tracks, i, from = from) }, modifier = Modifier.width(320.dp))
                }
            }
        }
    }
}

@Composable
internal fun AlbumsShelf(shelf: Shelf<Album>, empty: String, failed: String) {
    val mono = LocalMono.current
    when {
        shelf.pending() -> CardSkeletons(150.dp, false)
        shelf.items.isEmpty() -> Placeholder(if (shelf.failed) failed else empty)
        else -> LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(shelf.items, key = { it.id }) { a -> AlbumCard(a, onClick = { mono.open(a) }) }
        }
    }
}

@Composable
private fun ArtistsShelf(shelf: Shelf<Artist>, empty: String, failed: String) {
    val mono = LocalMono.current
    when {
        shelf.pending() -> CardSkeletons(130.dp, true)
        shelf.items.isEmpty() -> Placeholder(if (shelf.failed) failed else empty)
        else -> LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(shelf.items, key = { it.id }) { a -> ArtistCard(a, onClick = { mono.open(a) }) }
        }
    }
}

@Composable
private fun CardSkeletons(width: Dp, circle: Boolean) {
    Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(3) {
            Column(Modifier.width(width), horizontalAlignment = if (circle) Alignment.CenterHorizontally else Alignment.Start) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(if (circle) CircleShape else RoundedCornerShape(6.dp)).background(Mono.Raised),
                )
                Spacer(Modifier.height(10.dp))
                Skeleton(Modifier.width(width * 0.7f).height(13.dp), 3.dp)
                if (!circle) {
                    Spacer(Modifier.height(6.dp))
                    Skeleton(Modifier.width(width * 0.45f).height(11.dp), 3.dp)
                }
            }
        }
    }
}

@Composable
private fun Skeleton(modifier: Modifier, radius: Dp) {
    Box(modifier.clip(RoundedCornerShape(radius)).background(Mono.Raised))
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape)
            .background(if (selected) Mono.Text else Mono.Elevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) Mono.Black else Mono.Text, maxLines = 1)
    }
}

@Composable
private fun Welcome() {
    val mono = LocalMono.current
    Column(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(Mono.Elevated, Mono.Raised)))
            .padding(24.dp),
    ) {
        Text("Welcome to Monochrome", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            "You haven't listened to anything yet. Search for your favorite songs to get started!",
            style = MaterialTheme.typography.bodyMedium,
            color = Mono.Muted,
        )
        Spacer(Modifier.height(18.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Mono.Text).clickable { mono.openSearch(null) }
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = Mono.Black)
            Spacer(Modifier.width(10.dp))
            Text("Artists, songs or albums", color = Mono.Faint, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun ShortcutTile(s: Shortcut, modifier: Modifier) {
    Row(
        modifier.height(56.dp).clip(RoundedCornerShape(6.dp)).background(Mono.Raised).clickable(onClick = s.onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (s.brush != null && s.icon != null) {
            Box(Modifier.size(56.dp).background(s.brush), contentAlignment = Alignment.Center) {
                Icon(s.icon, null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
        } else {
            Artwork(s.artwork, Modifier.size(56.dp), radius = 0.dp)
        }
        Text(
            s.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
    }
}
