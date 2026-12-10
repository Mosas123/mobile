package st.monochrome.app.ui.album

import android.os.Build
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import st.monochrome.app.data.AlbumPage
import st.monochrome.app.data.CatalogApi
import st.monochrome.app.data.albumIds
import st.monochrome.app.data.artistLine
import st.monochrome.app.data.offlineAlbum
import st.monochrome.app.data.totalDurationMs
import st.monochrome.app.data.typeLabel
import st.monochrome.app.data.year
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.Artwork
import st.monochrome.app.ui.components.DetailScaffold
import st.monochrome.app.ui.components.DownloadButton
import st.monochrome.app.ui.components.EntityMenuButton
import st.monochrome.app.ui.components.EntityTarget
import st.monochrome.app.ui.components.Leading
import st.monochrome.app.ui.components.Loadable
import st.monochrome.app.ui.components.LoadingState
import st.monochrome.app.ui.components.MessageState
import st.monochrome.app.ui.components.TrackRow
import st.monochrome.app.ui.mix.RadioMixButtons
import st.monochrome.app.ui.components.formatLongDuration
import st.monochrome.app.ui.theme.LocalAccent
import st.monochrome.app.ui.theme.Mono
import st.monochrome.app.ui.theme.contrasting
import st.monochrome.app.ui.theme.rememberAccent

class AlbumViewModel(private val api: CatalogApi, private val id: String, private val offline: () -> AlbumPage?) : ViewModel() {
    private val _state = MutableStateFlow<Loadable<AlbumPage>>(Loadable.Loading)
    val state = _state.asStateFlow()

    init { load() }

    fun load() {
        _state.value = Loadable.Loading
        viewModelScope.launch {
            _state.value = runCatching { Loadable.Ready(api.album(id)) }
                .getOrElse { offline()?.let { Loadable.Ready(it) } ?: Loadable.Failed("Couldn't load this album") }
        }
    }
}

@Composable
fun AlbumScreen(id: String, contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val vm: AlbumViewModel = viewModel(key = "album-$id") { AlbumViewModel(mono.container.catalog, id) { mono.downloads.state.value.offlineAlbum(id) } }
    val state by vm.state.collectAsStateWithLifecycle()
    when (val s = state) {
        Loadable.Loading -> LoadingState()
        is Loadable.Failed -> Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
            MessageState(s.message, "Check your connection and try again.", action = "Retry", onAction = vm::load)
        }
        is Loadable.Ready -> AlbumContent(s.value, contentPadding)
    }
}

@Composable
private fun AlbumContent(page: AlbumPage, contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val album = page.album
    val accent by rememberAccent(album.artwork)
    val lib by mono.library.state.collectAsStateWithLifecycle()
    val player by mono.player.state.collectAsStateWithLifecycle()
    val saved = album.id in lib.albumIds
    val listState = rememberLazyListState()
    val playingHere = player.current?.albumId == album.id && page.tracks.any { it.id == player.current?.id }
    val multiDisc = page.tracks.mapNotNull { it.discNumber }.distinct().size > 1
    val more = rememberAlbumMore(album)

    LaunchedEffect(album.id) {
        mono.library.recordRecent("album", album.id, album.title, album.artistLine, album.artwork)
    }

    CompositionLocalProvider(LocalAccent provides accent) {
        DetailScaffold(album.title, listState, accent, threshold = 700) {
            EntityMenuButton(EntityTarget.OfAlbum(album))
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
                item {
                    Box(Modifier.fillMaxWidth()) {
                        if (Build.VERSION.SDK_INT >= 31) AsyncImage(
                            model = album.artwork,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize().blur(60.dp),
                        )
                        Box(
                            Modifier.matchParentSize().background(
                                Brush.verticalGradient(listOf(accent.copy(alpha = 0.55f), Mono.Black.copy(alpha = 0.7f), Mono.Black)),
                            ),
                        )
                        Column(
                            Modifier.fillMaxWidth().statusBarsPadding().padding(top = 64.dp, start = 24.dp, end = 24.dp, bottom = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Artwork(
                                album.artwork,
                                Modifier.fillMaxWidth(0.68f).aspectRatio(1f).shadow(24.dp, spotColor = accent, ambientColor = accent, shape = RoundedCornerShape(8.dp)),
                                radius = 8.dp,
                            )
                            Spacer(Modifier.height(24.dp))
                            Text(album.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.Center) {
                                album.artists.forEachIndexed { i, a ->
                                    Text(
                                        a.name + if (i < album.artists.lastIndex) ", " else "",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = accent,
                                        modifier = Modifier.clickable(enabled = a.id.isNotEmpty()) { mono.openArtist(a.id) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                listOfNotNull(
                                    album.typeLabel,
                                    album.year,
                                    "${page.tracks.size} ${if (page.tracks.size == 1) "song" else "songs"}",
                                    formatLongDuration(page.totalDurationMs).takeIf { page.totalDurationMs > 0 },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Mono.Muted,
                            )
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = {
                            mono.library.toggleAlbum(album)
                            mono.toast(if (saved) "Removed from Library" else "Saved to Library")
                        }) {
                            Icon(
                                if (saved) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                                if (saved) "Remove from library" else "Save to library",
                                tint = if (saved) accent else Mono.Muted,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        DownloadButton(page.tracks, page.album.title)
                        RadioMixButtons("album", album.title, id = album.id, mixArtist = album.artists.firstOrNull { it.id.isNotEmpty() }?.id)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { mono.player.play(page.tracks, shuffle = true, from = page.album.title) }) {
                            Icon(Icons.Rounded.Shuffle, "Shuffle", tint = Mono.Muted, modifier = Modifier.size(26.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.size(56.dp).clip(CircleShape).background(accent).clickable {
                                if (playingHere) mono.player.toggle() else mono.player.play(page.tracks, from = page.album.title)
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (playingHere && player.playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                "Play",
                                tint = accent.contrasting(),
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                }
                itemsIndexed(page.tracks, key = { _, t -> t.id }) { i, t ->
                    if (multiDisc && (i == 0 || page.tracks[i - 1].discNumber != t.discNumber)) {
                        Text(
                            "Disc ${t.discNumber}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Mono.Muted,
                            modifier = Modifier.padding(start = 20.dp, top = if (i == 0) 4.dp else 20.dp, bottom = 6.dp),
                        )
                    }
                    val sameArtist = t.artistLine == album.artistLine
                    TrackRow(
                        t,
                        onClick = { mono.player.play(page.tracks, i, from = page.album.title) },
                        leading = Leading.Number,
                        index = i,
                        showArtist = !sameArtist,
                        showDuration = sameArtist,
                    )
                }
                item {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 24.dp)) {
                        album.releaseDate?.let { d ->
                            val pretty = runCatching {
                                LocalDate.parse(d.take(10)).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault()))
                            }.getOrNull()
                            if (pretty != null) Text(pretty, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
                        }
                        more.originalYear?.let {
                            Text("Originally released $it", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
                        }
                        page.copyright?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(it, style = MaterialTheme.typography.bodySmall, color = Mono.Faint)
                        }
                    }
                }
                albumMoreSections(album, more, mono)
                item(key = "end") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}
