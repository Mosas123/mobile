package st.monochrome.app.data

import st.monochrome.core.MonoCore

typealias SocialLink = st.monochrome.core.SocialLink
typealias ArtistExtras = st.monochrome.core.ArtistExtras
typealias AlbumExtras = st.monochrome.core.AlbumExtras
typealias CatalogPlaylist = st.monochrome.core.CatalogPlaylist
typealias FullSearch = st.monochrome.core.FullSearch
typealias ArtistTracksPage = st.monochrome.core.ArtistTracksPage
typealias EditorPick = st.monochrome.core.EditorPick
typealias Discography = st.monochrome.core.Discography

class Pages internal constructor(private val core: MonoCore) {
    suspend fun albumExtras(album: Album): AlbumExtras = core.albumExtras(album)

    suspend fun similarArtists(artist: ArtistRef, limit: Int = 12): List<Artist> = core.similarArtistsFor(artist, limit.toUInt())

    suspend fun similarAlbums(artist: ArtistRef, exclude: String?, limit: Int = 12): List<Album> = core.similarAlbumsFor(artist, exclude, limit.toUInt())

    suspend fun artistExtras(id: String, name: String): ArtistExtras = core.artistExtras(id, name)

    suspend fun artistTracks(id: String, name: String, count: Int): ArtistTracksPage = core.artistTracks(id, name, count.toUInt())

    suspend fun discography(artistId: String): Discography = core.discography(artistId)

    suspend fun releaseTracks(albums: List<Album>): List<Track> = core.releaseTracks(albums)

    suspend fun searchFull(query: String): FullSearch = core.searchFull(query)

    suspend fun searchTracks(query: String, limit: Int): List<Track> = core.searchTracks(query, limit.toUInt())

    suspend fun searchAlbums(query: String, limit: Int): List<Album> = core.searchAlbums(query, limit.toUInt())

    suspend fun searchArtists(query: String, limit: Int): List<Artist> = core.searchArtists(query, limit.toUInt())

    suspend fun track(id: String): Track = core.track(id)

    suspend fun editorsPicks(): List<EditorPick> = core.editorsPicks()

    suspend fun resolvePick(pick: EditorPick): String? = core.resolvePick(pick)
}
