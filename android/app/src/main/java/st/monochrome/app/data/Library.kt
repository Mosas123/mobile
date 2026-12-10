package st.monochrome.app.data

import kotlinx.coroutines.flow.StateFlow
import st.monochrome.core.playlistRef
import st.monochrome.core.LibraryStore as CoreLibrary

class Library internal constructor(private val core: CoreLibrary, val state: StateFlow<LibraryState>) {
    val quality: StreamQuality get() = state.value.quality

    fun toggleLike(track: Track) {
        ScrobbleHook.liked(track, track.id !in state.value.likedIds)
        core.toggleLike(track)
    }

    fun toggleAlbum(album: Album) = core.toggleAlbum(album)

    fun toggleArtist(artist: Artist) = core.toggleArtist(artist)

    fun recordPlay(track: Track) = core.recordPlay(track)

    fun recordSearch(q: String) = core.recordSearch(q)

    fun removeSearch(q: String) = core.removeSearch(q)

    fun clearSearches() = core.clearSearches()

    fun recordRecent(kind: String, id: String, title: String, subtitle: String = "", artwork: String? = null) =
        core.recordRecent(kind, id, title, subtitle, artwork)

    fun clearRecents() = core.clearRecents()

    fun clearHistory() = core.clearHistory()

    fun setQuality(q: StreamQuality) = core.setQuality(q)

    fun setAutoplay(on: Boolean) = core.setAutoplay(on)

    fun toggleSaved(item: ItemRef): Boolean = core.toggleSaved(item)

    fun toggleSaved(playlist: UserPlaylist, owner: String?): Boolean = core.toggleSaved(playlistRef(playlist, owner))
}
