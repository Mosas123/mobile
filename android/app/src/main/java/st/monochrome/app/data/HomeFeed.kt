package st.monochrome.app.data

import kotlinx.coroutines.flow.StateFlow
import st.monochrome.core.Home

data class Shelf<T>(
    val items: List<T> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val at: Long = 0,
)

data class ExploreFeed(
    val newAlbums: Shelf<Album> = Shelf(loading = true),
    val tracks: Shelf<Track> = Shelf(loading = true),
    val albums: Shelf<Album> = Shelf(loading = true),
) {
    internal constructor(e: st.monochrome.core.ExploreFeed) : this(
        e.newAlbums.let { Shelf(it.items, it.loading, it.failed, it.at) },
        e.tracks.let { Shelf(it.items, it.loading, it.failed, it.at) },
        e.albums.let { Shelf(it.items, it.loading, it.failed, it.at) },
    )
}

class HomeFeed internal constructor(private val core: Home, bridge: CoreBridge) {
    val songs: StateFlow<Shelf<Track>> = bridge.songs
    val albums: StateFlow<Shelf<Album>> = bridge.albums
    val artists: StateFlow<Shelf<Artist>> = bridge.artists
    val genres: StateFlow<List<Genre>> = bridge.genres
    val explore: StateFlow<Map<Int, ExploreFeed>> = bridge.explore

    fun ensure() = core.ensure()

    fun refreshSongs() = core.refreshSongs()

    fun refreshAlbums() = core.refreshAlbums()

    fun refreshArtists() = core.refreshArtists()

    fun ensureGenres() = core.ensureGenres()

    fun ensureExplore(genre: Int, force: Boolean = false) = core.ensureExplore(genre, force)
}
