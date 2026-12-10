package st.monochrome.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import st.monochrome.app.data.CatalogApi
import st.monochrome.app.data.CatalogPlaylist
import st.monochrome.app.data.Pages
import st.monochrome.app.data.SearchResults
import st.monochrome.app.data.Track
import st.monochrome.app.data.artistLine
import st.monochrome.app.data.isEmpty
import st.monochrome.app.data.typeLabel
import st.monochrome.app.data.year
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.AlbumCard
import st.monochrome.app.ui.components.ArtistRow
import st.monochrome.app.ui.components.Artwork
import st.monochrome.app.ui.components.ExplicitBadge
import st.monochrome.app.ui.components.Loadable
import st.monochrome.app.ui.components.LoadingState
import st.monochrome.app.ui.components.MediaCard
import st.monochrome.app.ui.components.MessageState
import st.monochrome.app.ui.components.SectionHeader
import st.monochrome.app.ui.components.TrackRow
import st.monochrome.app.ui.theme.Mono
import st.monochrome.core.TopResult

enum class Filter(val label: String) { All("All"), Songs("Songs"), Albums("Albums"), Artists("Artists"), Playlists("Playlists") }

@OptIn(FlowPreview::class)
class SearchViewModel(private val api: CatalogApi, private val pages: Pages) : ViewModel() {
    val query = MutableStateFlow("")
    val filter = MutableStateFlow(Filter.All)
    private val _results = MutableStateFlow<Loadable<SearchResults>?>(null)
    val results: StateFlow<Loadable<SearchResults>?> = _results.asStateFlow()
    val playlists = MutableStateFlow(emptyList<CatalogPlaylist>())
    val suggestions = MutableStateFlow(emptyList<Track>())
    val exhausted = MutableStateFlow(emptySet<Filter>())
    val loadingMore = MutableStateFlow(false)
    private var searched = ""

    init {
        viewModelScope.launch {
            query.map { it.trim() }.distinctUntilChanged().debounce(180).collectLatest { q ->
                suggestions.value = if (q.length < 2 || SearchLink.parse(q) != null) emptyList()
                else runCatching { pages.searchTracks(q, 8).take(7) }.getOrDefault(emptyList())
            }
        }
        viewModelScope.launch {
            query.map { it.trim() }.distinctUntilChanged().debounce(320).collectLatest { q ->
                if (q.isEmpty() || SearchLink.parse(q) != null) {
                    _results.value = null
                    playlists.value = emptyList()
                    return@collectLatest
                }
                if (_results.value !is Loadable.Ready) _results.value = Loadable.Loading
                _results.value = try {
                    val full = runCatching { pages.searchFull(q) }.getOrNull()
                    searched = q
                    exhausted.value = emptySet()
                    playlists.value = full?.playlists ?: emptyList()
                    Loadable.Ready(full?.results ?: api.search(q))
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    android.util.Log.w("MonoSearch", "search failed", e)
                    Loadable.Failed("Search is unavailable right now")
                }
            }
        }
    }

    fun loadMore(f: Filter) {
        val current = (_results.value as? Loadable.Ready)?.value ?: return
        if (loadingMore.value || f in exhausted.value) return
        val q = searched
        loadingMore.value = true
        viewModelScope.launch {
            try {
                val next = when (f) {
                    Filter.Songs -> pages.searchTracks(q, current.tracks.size + 20).let { current.copy(tracks = it) to (it.size < current.tracks.size + 20) }
                    Filter.Albums -> pages.searchAlbums(q, current.albums.size + 20).let { current.copy(albums = it) to (it.size < current.albums.size + 20) }
                    Filter.Artists -> pages.searchArtists(q, current.artists.size + 20).let { current.copy(artists = it) to (it.size < current.artists.size + 20) }
                    else -> null
                }
                if (next != null && q == searched) {
                    _results.value = Loadable.Ready(next.first)
                    if (next.second) exhausted.value = exhausted.value + f
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                exhausted.value = exhausted.value + f
            } finally {
                loadingMore.value = false
            }
        }
    }

    fun retry() {
        val q = query.value
        query.value = ""
        query.value = q
    }
}

@Composable
fun SearchScreen(initialQuery: String?, contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val vm: SearchViewModel = viewModel { SearchViewModel(mono.container.catalog, mono.container.pages) }
    val query by vm.query.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val suggestions by vm.suggestions.collectAsStateWithLifecycle()
    val exhausted by vm.exhausted.collectAsStateWithLifecycle()
    val loadingMore by vm.loadingMore.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    var suggestRect by remember { mutableStateOf(Rect.Zero) }
    val lib by mono.library.state.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(initialQuery) {
        if (!initialQuery.isNullOrBlank()) vm.query.value = initialQuery
        else if (vm.query.value.isEmpty()) focus.requestFocus()
    }

    LaunchedEffect(query) {
        val link = SearchLink.parse(query.trim()) ?: return@LaunchedEffect
        vm.query.value = ""
        focusManager.clearFocus()
        when (link) {
            is SearchLink.Album -> mono.openAlbum(link.id)
            is SearchLink.Artist -> mono.openArtist(link.id)
            is SearchLink.Playlist -> mono.openPlaylist(link.id)
            is SearchLink.CatalogPlaylist -> mono.toast("This playlist can't be opened in the app")
            is SearchLink.Song -> scope.launch {
                runCatching { mono.container.pages.track(link.id) }
                    .onSuccess { mono.player.play(listOf(it), from = "Search") }
                    .onFailure { mono.toast("Couldn't open this track") }
            }
        }
    }

    val commit = { mono.library.recordSearch(query) }
    var fieldRect by remember { mutableStateOf(Rect.Zero) }
    var rootOffset by remember { mutableStateOf(Offset.Zero) }

    Column(
        Modifier.fillMaxSize()
            .onGloballyPositioned { rootOffset = it.positionInRoot() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val p = down.position + rootOffset
                    if (!fieldRect.contains(p) && !(focused && suggestRect.contains(p))) focusManager.clearFocus()
                }
            },
    ) {
        Column(Modifier.statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
            Text("Search", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(start = 4.dp, bottom = 14.dp))
            Row(
                Modifier.fillMaxWidth().height(50.dp).onGloballyPositioned { fieldRect = it.boundsInRoot() }.clip(RoundedCornerShape(12.dp)).background(Mono.Elevated).padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = Mono.Muted)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Artists, songs or albums", color = Mono.Faint, style = MaterialTheme.typography.bodyLarge)
                    BasicTextField(
                        value = query,
                        onValueChange = { if (it.length > query.length + 1 && mono.container.menu.open(it)) vm.query.value = "" else vm.query.value = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Mono.Text),
                        cursorBrush = SolidColor(Mono.Text),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { commit(); focusManager.clearFocus() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused },
                    )
                }
                if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = ""; focus.requestFocus() }) {
                    Icon(Icons.Rounded.Close, "Clear", tint = Mono.Muted)
                }
            }
            if (query.isNotBlank()) {
                LazyRow(
                    Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(Filter.entries) { f ->
                        val selected = f == filter
                        Text(
                            f.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) Mono.Black else Mono.Text,
                            modifier = Modifier.clip(CircleShape)
                                .background(if (selected) Mono.Text else Mono.Elevated)
                                .clickable { vm.filter.value = f }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        Box(Modifier.weight(1f)) {
            when (val r = results) {
                null -> RecentSearches(lib.searches, contentPadding, onPick = { vm.query.value = it }, onRemove = mono.library::removeSearch, onClear = mono.library::clearSearches)
                Loadable.Loading -> LoadingState()
                is Loadable.Failed -> MessageState(r.message, "Check your connection and try again.", action = "Retry", onAction = vm::retry)
                is Loadable.Ready -> if (r.value.isEmpty && playlists.isEmpty()) MessageState(
                    "No results for “${query.trim()}”",
                    "Try a different spelling or fewer words.",
                    icon = Icons.Rounded.SearchOff,
                ) else Results(r.value, playlists, filter, contentPadding, commit, filter !in exhausted, loadingMore) { vm.loadMore(filter) }
            }
            if (focused && query.isNotBlank() && suggestions.isNotEmpty()) Suggestions(
                query.trim(),
                suggestions,
                Modifier.onGloballyPositioned { suggestRect = it.boundsInRoot() },
                pick = { vm.query.value = it; mono.library.recordSearch(it); focusManager.clearFocus() },
                play = { mono.library.recordSearch(query); focusManager.clearFocus(); mono.player.play(listOf(it), from = "Search") },
            )
        }
    }
}

@Composable
private fun RecentSearches(
    searches: List<String>,
    contentPadding: PaddingValues,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    if (searches.isEmpty()) {
        MessageState("Find your music", "Search millions of songs in lossless quality.", icon = Icons.Rounded.Search)
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Recent searches", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onClear) { Text("Clear", color = Mono.Muted) }
            }
        }
        items(searches, key = { it }) { s ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(s) }.padding(start = 20.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.History, null, tint = Mono.Faint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(16.dp))
                Text(s, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { onRemove(s) }) { Icon(Icons.Rounded.Close, "Remove", tint = Mono.Faint, modifier = Modifier.size(18.dp)) }
            }
        }
    }
}

@Composable
private fun Results(
    r: SearchResults,
    playlists: List<CatalogPlaylist>,
    filter: Filter,
    contentPadding: PaddingValues,
    commit: () -> Unit,
    canLoadMore: Boolean,
    loadingMore: Boolean,
    loadMore: () -> Unit,
) {
    val mono = LocalMono.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        when (filter) {
            Filter.All -> {
                r.top?.let { top -> item { TopResultCard(top, commit) } }
                if (r.tracks.isNotEmpty()) {
                    item { SectionHeader("Songs") }
                    itemsIndexed(r.tracks.take(5), key = { _, t -> "t" + t.id }) { i, t ->
                        TrackRow(t, onClick = { commit(); mono.player.play(r.tracks, i, from = "Search") })
                    }
                }
                if (r.artists.isNotEmpty()) {
                    item { SectionHeader("Artists") }
                    item { ArtistRow(r.artists) { commit(); mono.open(it) } }
                }
                if (r.albums.isNotEmpty()) {
                    item { SectionHeader("Albums") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(r.albums, key = { it.id }) { a -> AlbumCard(a, { commit(); mono.open(a) }) }
                        }
                    }
                }
                if (playlists.isNotEmpty()) {
                    item { SectionHeader("Playlists") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(playlists, key = { it.id }) { p ->
                                MediaCard(p.title, playlistSubtitle(p), p.artwork, { mono.toast("This playlist can't be opened in the app") })
                            }
                        }
                    }
                }
            }
            Filter.Songs -> itemsIndexed(r.tracks, key = { _, t -> t.id }) { i, t ->
                TrackRow(t, onClick = { commit(); mono.player.play(r.tracks, i, from = "Search") })
            }
            Filter.Albums -> items(r.albums, key = { it.id }) { a ->
                ListRow(a.artwork, a.title, listOfNotNull(a.typeLabel, a.artistLine, a.year).joinToString(" · "), explicit = a.explicit) {
                    commit(); mono.open(a)
                }
            }
            Filter.Artists -> items(r.artists, key = { it.id }) { a ->
                ListRow(a.avatar, a.name, "Artist", circle = true) { commit(); mono.open(a) }
            }
            Filter.Playlists -> if (playlists.isEmpty()) item {
                Text("No playlists found.", color = Mono.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(20.dp))
            } else items(playlists, key = { it.id }) { p ->
                ListRow(p.artwork, p.title, playlistSubtitle(p)) { mono.toast("This playlist can't be opened in the app") }
            }
        }
        val count = when (filter) {
            Filter.Songs -> r.tracks.size
            Filter.Albums -> r.albums.size
            Filter.Artists -> r.artists.size
            else -> 0
        }
        if (count > 0 && canLoadMore) item {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                if (loadingMore) CircularProgressIndicator(color = Mono.Muted, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                else TextButton(onClick = loadMore) { Text("Load more", color = Mono.Muted, style = MaterialTheme.typography.labelLarge) }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
fun ListRow(
    artwork: String?,
    title: String,
    subtitle: String,
    circle: Boolean = false,
    explicit: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(start = 20.dp, end = if (trailing == null) 20.dp else 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(artwork, Modifier.size(56.dp), radius = 4.dp, circle = circle)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                if (explicit) ExplicitBadge()
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun TopResultCard(top: TopResult, commit: () -> Unit) {
    val mono = LocalMono.current
    val (art, title, sub, circle) = when (top) {
        is TopResult.OfArtist -> Quad(top.artist.avatar, top.artist.name, "Artist", true)
        is TopResult.OfAlbum -> Quad(top.album.artwork, top.album.title, "${top.album.typeLabel} · ${top.album.artistLine}", false)
        is TopResult.OfTrack -> Quad(top.track.artwork, top.track.title, "Song · ${top.track.artistLine}", false)
    }
    val onClick = {
        commit()
        when (top) {
            is TopResult.OfArtist -> mono.open(top.artist)
            is TopResult.OfAlbum -> mono.open(top.album)
            is TopResult.OfTrack -> mono.player.play(listOf(top.track), from = "Search")
        }
    }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp)) {
        Text("Top result", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mono.Raised).clickable(onClick = onClick).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(art, Modifier.size(88.dp), radius = 6.dp, circle = circle)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(sub, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(44.dp).clip(CircleShape).background(Mono.Text), contentAlignment = Alignment.Center) {
                Icon(if (top is TopResult.OfTrack) Icons.Rounded.PlayArrow else Icons.Rounded.ArrowOutward, null, tint = Mono.Black)
            }
        }
    }
}

private data class Quad(val a: String?, val b: String, val c: String, val d: Boolean)

private fun playlistSubtitle(p: CatalogPlaylist) = p.trackCount?.takeIf { it > 0 }?.let { "Playlist · $it tracks" } ?: "Playlist"

@Composable
private fun Suggestions(term: String, tracks: List<Track>, modifier: Modifier, pick: (String) -> Unit, play: (Track) -> Unit) {
    LazyColumn(modifier.fillMaxSize().background(Mono.Black)) {
        item {
            Row(
                Modifier.fillMaxWidth().clickable { pick(term) }.padding(horizontal = 20.dp).height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = Mono.Muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(16.dp))
                Text(term, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        items(tracks, key = { "s" + it.id }) { t ->
            ListRow(t.artwork, t.title, "Song · ${t.artistLine}", explicit = t.explicit) { play(t) }
        }
    }
}

private sealed interface SearchLink {
    val id: String

    data class Album(override val id: String) : SearchLink
    data class Artist(override val id: String) : SearchLink
    data class Song(override val id: String) : SearchLink
    data class Playlist(override val id: String) : SearchLink
    data class CatalogPlaylist(override val id: String) : SearchLink

    companion object {
        private val hosts = setOf("monochrome.st", "monochrome.tf", "samidy.com")
        private val prefixes = setOf("t", "tracks", "mono", "monochrome")

        fun parse(text: String): SearchLink? {
            if (text.isEmpty() || text.contains(' ')) return null
            val uri = runCatching { java.net.URI(if (text.startsWith("http")) text else "https://$text") }.getOrNull() ?: return null
            val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
            if (host !in hosts) return null
            var parts = (uri.rawPath ?: "").split('/').filter { it.isNotEmpty() }
            if (parts.isEmpty()) parts = (uri.rawFragment ?: "").split('/').filter { it.isNotEmpty() }
            if (parts.size < 2) return null
            var rest = parts.drop(1)
            while (rest.size > 1 && rest[0].lowercase() in prefixes) rest = rest.drop(1)
            val id = runCatching { java.net.URLDecoder.decode(rest[0], "UTF-8") }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
            return when (parts[0].lowercase()) {
                "album" -> Album(id)
                "artist" -> Artist(id)
                "track", "song" -> Song(id)
                "userplaylist" -> Playlist(id)
                "playlist" -> CatalogPlaylist(id)
                else -> null
            }
        }
    }
}
