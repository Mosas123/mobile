package st.monochrome.app.ui.album

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import st.monochrome.app.data.Album
import st.monochrome.app.data.Artist
import st.monochrome.app.ui.MonoActions
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.AlbumRow
import st.monochrome.app.ui.components.ArtistRow
import st.monochrome.app.ui.components.SectionHeader

internal data class AlbumMore(
    val moreAlbums: List<Album> = emptyList(),
    val epsSingles: List<Album> = emptyList(),
    val originalYear: String? = null,
    val similarArtists: List<Artist> = emptyList(),
    val similarAlbums: List<Album> = emptyList(),
)

@Composable
internal fun rememberAlbumMore(album: Album): AlbumMore {
    val pages = LocalMono.current.container.pages
    var more by remember(album.id) { mutableStateOf(AlbumMore()) }
    LaunchedEffect(album.id) {
        val artist = album.artists.firstOrNull() ?: return@LaunchedEffect
        val e = runCatching { pages.albumExtras(album) }.getOrNull() ?: return@LaunchedEffect
        more = more.copy(moreAlbums = e.moreAlbums, epsSingles = e.epsSingles, originalYear = e.originalYear)
        coroutineScope {
            val a = async { runCatching { pages.similarArtists(artist) }.getOrDefault(emptyList()) }
            val b = async { runCatching { pages.similarAlbums(artist, album.id) }.getOrDefault(emptyList()) }
            more = more.copy(similarArtists = a.await(), similarAlbums = b.await().filter { it.id != album.id })
        }
    }
    return more
}

internal fun LazyListScope.albumMoreSections(album: Album, more: AlbumMore, mono: MonoActions) {
    val name = album.artists.firstOrNull()?.name ?: ""
    if (more.moreAlbums.isNotEmpty()) {
        item(key = "moreHeader") { SectionHeader("More from $name") }
        item(key = "more") { AlbumRow(more.moreAlbums, { mono.open(it) }, showArtist = false) }
    }
    if (more.epsSingles.isNotEmpty()) {
        item(key = "epsHeader") { SectionHeader("EPs & Singles from $name") }
        item(key = "eps") { AlbumRow(more.epsSingles, { mono.open(it) }, showArtist = false) }
    }
    if (more.similarArtists.isNotEmpty()) {
        item(key = "simArtistsHeader") { SectionHeader("Similar artists") }
        item(key = "simArtists") { ArtistRow(more.similarArtists, { mono.open(it) }) }
    }
    if (more.similarAlbums.isNotEmpty()) {
        item(key = "simAlbumsHeader") { SectionHeader("Similar albums") }
        item(key = "simAlbums") { AlbumRow(more.similarAlbums, { mono.open(it) }) }
    }
}
