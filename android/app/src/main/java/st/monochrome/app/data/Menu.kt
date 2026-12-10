package st.monochrome.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import st.monochrome.core.BlockedContent
import st.monochrome.core.LinkTarget
import st.monochrome.core.MonoCore
import st.monochrome.core.PinnedItem
import st.monochrome.core.TrackPage
import st.monochrome.core.parseLink
import st.monochrome.core.shareUrl

data class PlaylistSlot(val id: String, val index: Int)

class Blocked(val content: BlockedContent) {
    val trackIds: Set<String> = content.tracks.mapTo(HashSet()) { it.id }
    val albumIds: Set<String> = content.albums.mapTo(HashSet()) { it.id }
    val artistIds: Set<String> = content.artists.mapTo(HashSet()) { it.id }
    val isEmpty: Boolean get() = trackIds.isEmpty() && albumIds.isEmpty() && artistIds.isEmpty()

    fun hides(t: Track): Boolean = !isEmpty && (
        t.id in trackIds || t.albumId?.let { it in albumIds } == true ||
            t.artists.any { it.id.isNotEmpty() && it.id in artistIds }
        )
}

class Menu internal constructor(private val core: MonoCore) {
    private val blocking = core.blocking()
    private val pinStore = core.pins()
    private val _blocked = MutableStateFlow(Blocked(blocking.state()))
    private val _pins = MutableStateFlow(pinStore.list())
    val blocked: StateFlow<Blocked> = _blocked.asStateFlow()
    val pins: StateFlow<List<PinnedItem>> = _pins.asStateFlow()
    val links = MutableStateFlow<LinkTarget?>(null)
    var slot: PlaylistSlot? = null

    private fun refresh() {
        _blocked.value = Blocked(blocking.state())
    }

    fun hides(t: Track): Boolean = _blocked.value.hides(t)

    fun toggleBlock(t: Track): String {
        val was = t.id in _blocked.value.trackIds
        if (was) blocking.unblockTrack(t.id) else blocking.blockTrack(t)
        refresh()
        return if (was) "Unblocked track: ${t.title}" else "Blocked track: ${t.title}"
    }

    fun toggleBlock(a: Album): String {
        val was = a.id in _blocked.value.albumIds
        if (was) blocking.unblockAlbum(a.id) else blocking.blockAlbum(a)
        refresh()
        return if (was) "Unblocked album: ${a.title}" else "Blocked album: ${a.title}"
    }

    fun toggleBlock(a: ArtistRef): String {
        val was = a.id in _blocked.value.artistIds
        if (was) blocking.unblockArtist(a.id) else blocking.blockArtist(a)
        refresh()
        return if (was) "Unblocked artist: ${a.name}" else "Blocked artist: ${a.name}"
    }

    fun unblockTrack(id: String) {
        blocking.unblockTrack(id)
        refresh()
    }

    fun unblockAlbum(id: String) {
        blocking.unblockAlbum(id)
        refresh()
    }

    fun unblockArtist(id: String) {
        blocking.unblockArtist(id)
        refresh()
    }

    fun unblockAll() {
        blocking.clearAll()
        refresh()
    }

    fun isPinned(kind: String, id: String): Boolean = _pins.value.any { it.kind == kind && it.id == id }

    fun togglePin(kind: String, id: String, name: String, cover: String?): Boolean {
        val on = pinStore.toggle(PinnedItem(id, kind, name, cover, "", 0))
        _pins.value = pinStore.list()
        return on
    }

    suspend fun trackPage(id: String): TrackPage = core.trackPage(id)

    fun open(text: String): Boolean {
        val target = parseLink(text) ?: return false
        links.value = target
        return true
    }

    companion object {
        fun link(kind: String, id: String): String = shareUrl(kind, id)
    }
}
