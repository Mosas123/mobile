package st.monochrome.app.ui.track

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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import st.monochrome.app.data.AlbumPage
import st.monochrome.app.data.Menu
import st.monochrome.app.data.Track
import st.monochrome.app.data.likedIds
import st.monochrome.app.data.year
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.Artwork
import st.monochrome.app.ui.components.DetailScaffold
import st.monochrome.app.ui.components.DownloadButton
import st.monochrome.app.ui.components.Loadable
import st.monochrome.app.ui.components.LoadingState
import st.monochrome.app.ui.components.MessageState
import st.monochrome.app.ui.components.SectionHeader
import st.monochrome.app.ui.components.TrackRow
import st.monochrome.app.ui.components.shareLink
import st.monochrome.app.ui.player.LyricsPanel
import st.monochrome.app.ui.theme.LocalAccent
import st.monochrome.app.ui.theme.Mono
import st.monochrome.app.ui.theme.rememberAccent

@Composable
fun TrackScreen(id: String, contentPadding: PaddingValues) {
    val mono = LocalMono.current
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<Loadable<Pair<Track, AlbumPage?>>>(Loadable.Loading) }
    LaunchedEffect(id, attempt) {
        if (state is Loadable.Ready) return@LaunchedEffect
        state = Loadable.Loading
        state = runCatching { mono.container.menu.trackPage(id) }
            .map { Loadable.Ready(it.track to it.album) }
            .getOrElse { Loadable.Failed("Couldn't load this track") }
    }
    when (val s = state) {
        Loadable.Loading -> Pending { LoadingState() }
        is Loadable.Failed -> Pending {
            MessageState(s.message, "Check your connection and try again.", action = "Retry", onAction = { attempt++ })
        }
        is Loadable.Ready -> TrackContent(s.value.first, s.value.second, contentPadding)
    }
}

@Composable
private fun Pending(content: @Composable () -> Unit) {
    val mono = LocalMono.current
    Box(Modifier.fillMaxSize().background(Mono.Black).statusBarsPadding(), contentAlignment = Alignment.Center) {
        content()
        IconButton(onClick = mono.back, modifier = Modifier.align(Alignment.TopStart).padding(4.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Mono.Text)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackContent(track: Track, album: AlbumPage?, contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val context = LocalContext.current
    val accent by rememberAccent(track.artwork)
    val lib by mono.library.state.collectAsStateWithLifecycle()
    val player by mono.player.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val liked = track.id in lib.likedIds
    val current = player.current?.id == track.id
    val more = remember(album) { album?.tracks?.filter { it.id != track.id }.orEmpty() }
    var similar by remember { mutableStateOf<List<Track>>(emptyList()) }
    var lyrics by remember { mutableStateOf(false) }

    LaunchedEffect(track.id) {
        similar = runCatching {
            mono.container.recommendations.similarTo(listOf(track), setOf(track.id), limit = 12)
        }.getOrDefault(emptyList())
    }

    CompositionLocalProvider(LocalAccent provides accent) {
        DetailScaffold(track.title, listState, accent, threshold = 600) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
                item {
                    Box(Modifier.fillMaxWidth()) {
                        if (Build.VERSION.SDK_INT >= 31) AsyncImage(
                            model = track.artwork,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize().blur(60.dp),
                        )
                        Box(
                            Modifier.matchParentSize().background(
                                Brush.verticalGradient(listOf(accent.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.7f), Color.Black)),
                            ),
                        )
                        Column(
                            Modifier.fillMaxWidth().statusBarsPadding().padding(top = 64.dp, start = 24.dp, end = 24.dp, bottom = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Artwork(
                                track.artwork,
                                Modifier.fillMaxWidth(0.68f).aspectRatio(1f).shadow(24.dp, spotColor = accent, ambientColor = accent, shape = RoundedCornerShape(8.dp)),
                                radius = 8.dp,
                            )
                            Spacer(Modifier.height(24.dp))
                            Text(track.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.Center) {
                                track.artists.forEachIndexed { i, a ->
                                    Text(
                                        a.name + if (i < track.artists.lastIndex) ", " else "",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = accent,
                                        modifier = Modifier.clickable(enabled = a.id.isNotEmpty()) { mono.openArtist(a.id) },
                                    )
                                }
                            }
                            val albumId = track.albumId
                            val albumTitle = track.albumTitle ?: album?.album?.title
                            if (albumId != null && albumTitle != null) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    listOfNotNull(albumTitle, album?.album?.year).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Mono.Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable { mono.openAlbum(albumId) },
                                )
                            }
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = {
                            mono.library.toggleLike(track)
                            mono.toast(if (liked) "Removed from Liked Songs" else "Added to Liked Songs")
                        }) {
                            Icon(
                                if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                if (liked) "Remove from Liked Songs" else "Add to Liked Songs",
                                tint = if (liked) accent else Mono.Muted,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        if (track.playable) DownloadButton(listOf(track), track.title)
                        IconButton(onClick = { shareLink(context, Menu.link("track", track.id)) }) {
                            Icon(Icons.Rounded.Share, "Share", tint = Mono.Muted, modifier = Modifier.size(24.dp))
                        }
                        IconButton(onClick = { lyrics = true }) {
                            Icon(Icons.Rounded.Lyrics, "Lyrics", tint = Mono.Muted, modifier = Modifier.size(24.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        Box(
                            Modifier.size(56.dp).clip(CircleShape).background(accent).clickable {
                                if (current) mono.player.toggle() else mono.player.play(listOf(track) + similar, from = track.title)
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (current && player.playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                "Play",
                                tint = Color.Black,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                }
                if (more.isNotEmpty()) {
                    item { SectionHeader("More from album") }
                    itemsIndexed(more.take(8), key = { _, t -> "a" + t.id }) { i, t ->
                        TrackRow(t, onClick = { mono.player.play(more, i, from = album?.album?.title) })
                    }
                }
                if (similar.isNotEmpty()) {
                    item { SectionHeader("Similar tracks") }
                    itemsIndexed(similar, key = { _, t -> "s" + t.id }) { i, t ->
                        TrackRow(t, onClick = { mono.player.play(similar, i, from = track.title) })
                    }
                }
                item { Spacer(Modifier.width(1.dp).height(24.dp)) }
            }
        }
    }

    if (lyrics) {
        ModalBottomSheet(
            onDismissRequest = { lyrics = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Mono.Raised,
        ) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.85f)) { LyricsPanel(track) }
        }
    }
}
