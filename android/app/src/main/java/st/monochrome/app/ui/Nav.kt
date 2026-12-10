package st.monochrome.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.serialization.Serializable
import st.monochrome.app.AppContainer
import st.monochrome.app.data.Album
import st.monochrome.app.data.Artist
import st.monochrome.app.data.Track
import st.monochrome.app.playback.PlayerConnection

@Serializable object HomeRoute
@Serializable data class SearchRoute(val query: String? = null)
@Serializable object LibraryRoute
@Serializable data class AlbumRoute(val id: String)
@Serializable data class ArtistRoute(val id: String)
@Serializable data class CollectionRoute(val kind: String)
@Serializable object SettingsRoute
@Serializable object LoginRoute
@Serializable object AccountRoute
@Serializable data class PlaylistRoute(val id: String)

class MonoActions(
    val container: AppContainer,
    val player: PlayerConnection,
    val openAlbum: (String) -> Unit,
    val openArtist: (String) -> Unit,
    val openCollection: (String) -> Unit,
    val openSearch: (String?) -> Unit,
    val openSettings: () -> Unit,
    val back: () -> Unit,
    val showTrackMenu: (Track) -> Unit,
    val toast: (String) -> Unit,
    val openPlaylist: (String) -> Unit = {},
    val openLogin: () -> Unit = {},
    val openAccount: () -> Unit = {},
    val addToPlaylist: (List<Track>) -> Unit = {},
    val download: (List<Track>) -> Unit = {},
) {
    val library get() = container.library
    val playlists get() = container.playlists
    val downloads get() = container.downloads

    fun open(album: Album) = openAlbum(album.id)
    fun open(artist: Artist) = openArtist(artist.id)

    fun openArtistOf(track: Track) {
        track.artists.firstOrNull { it.id.isNotEmpty() }?.let { openArtist(it.id) }
    }

    fun openAlbumOf(track: Track) {
        track.albumId?.let(openAlbum)
    }
}

val LocalMono = staticCompositionLocalOf<MonoActions> { error("MonoActions not provided") }
