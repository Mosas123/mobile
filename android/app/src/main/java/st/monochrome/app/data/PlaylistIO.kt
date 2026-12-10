package st.monochrome.app.data

import st.monochrome.core.ImportProgressListener
import st.monochrome.core.MonoCore
import st.monochrome.core.detectImportFormat
import st.monochrome.core.exportFileName
import st.monochrome.core.filterTracks
import st.monochrome.core.missingTracksCsv
import st.monochrome.core.missingTracksFileName
import st.monochrome.core.missingTracksText
import st.monochrome.core.parsePlaylist
import st.monochrome.core.playlistTrackOrder

typealias ImportFormat = st.monochrome.core.ImportFormat
typealias ImportEntry = st.monochrome.core.ImportEntry
typealias ParsedPlaylist = st.monochrome.core.ParsedPlaylist
typealias ImportResult = st.monochrome.core.ImportResult
typealias PlaylistSort = st.monochrome.core.PlaylistSort

class PlaylistIO internal constructor(private val core: MonoCore) {
    fun sort(id: String): PlaylistSort = core.playlistSort(id)

    fun setSort(id: String, sort: PlaylistSort) = core.setPlaylistSort(id, sort)

    suspend fun import(playlist: ParsedPlaylist, strictAlbum: Boolean, onProgress: (Int, Int, String, String) -> Unit): ImportResult =
        core.importPlaylist(playlist, strictAlbum, object : ImportProgressListener {
            override fun onProgress(current: UInt, total: UInt, title: String, artist: String) =
                onProgress(current.toInt(), total.toInt(), title, artist)
        })

    suspend fun export(playlist: UserPlaylist, json: Boolean): String =
        if (json) core.exportPlaylistJson(playlist) else core.exportPlaylistCsv(playlist)

    companion object {
        fun format(fileName: String): ImportFormat? = detectImportFormat(fileName)

        fun parse(format: ImportFormat, text: String): ParsedPlaylist = parsePlaylist(format, text)

        fun order(tracks: List<SavedTrack>, sort: PlaylistSort, query: String): List<Int> =
            playlistTrackOrder(tracks, sort, query).map { it.toInt() }

        fun filter(tracks: List<Track>, query: String): List<Int> = filterTracks(tracks, query).map { it.toInt() }

        fun missingText(name: String, entries: List<ImportEntry>): String = missingTracksText(name, entries)

        fun missingCsv(entries: List<ImportEntry>): String = missingTracksCsv(entries)

        fun missingFileName(name: String): String = missingTracksFileName(name)

        fun fileName(name: String, ext: String): String = exportFileName(name, ext)
    }
}

val ImportFormat.label: String get() = when (this) {
    ImportFormat.CSV -> "CSV"
    ImportFormat.JSPF -> "JSPF"
    ImportFormat.XSPF -> "XSPF"
    ImportFormat.XML -> "XML"
    ImportFormat.M3U -> "M3U"
}

val PlaylistSort.label: String get() = when (this) {
    PlaylistSort.CUSTOM -> "Playlist Order"
    PlaylistSort.ADDED_NEWEST -> "Date Added (Newest)"
    PlaylistSort.ADDED_OLDEST -> "Date Added (Oldest)"
    PlaylistSort.TITLE -> "Title (A-Z)"
    PlaylistSort.ARTIST -> "Artist (A-Z)"
    PlaylistSort.ALBUM -> "Album (A-Z)"
}
