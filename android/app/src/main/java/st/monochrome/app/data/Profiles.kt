package st.monochrome.app.data

import st.monochrome.core.FavoriteAlbum
import st.monochrome.core.LastfmKind
import st.monochrome.core.LastfmStats
import st.monochrome.core.LastfmTarget
import st.monochrome.core.MonoCore
import st.monochrome.core.ProfileStatus
import st.monochrome.core.PublicProfile
import st.monochrome.core.albumStatus
import st.monochrome.core.favoriteAlbum
import st.monochrome.core.parseProfileStatus
import st.monochrome.core.trackStatus
import st.monochrome.core.Account as CoreAccount

class Profiles internal constructor(private val account: CoreAccount, private val core: MonoCore) {
    suspend fun save(profile: Profile) = account.saveProfile(profile)

    suspend fun load(username: String): PublicProfile? = account.publicProfile(username)

    suspend fun lastfmStats(username: String): LastfmStats = core.lastfmStats(username)

    suspend fun lastfmTarget(kind: LastfmKind, name: String, artist: String?): LastfmTarget = core.lastfmTarget(kind, name, artist)

    companion object {
        fun status(raw: String?): ProfileStatus? = raw?.let(::parseProfileStatus)

        fun status(track: Track): String = trackStatus(track)

        fun status(album: Album): String = albumStatus(album)

        fun favorite(album: Album): FavoriteAlbum = favoriteAlbum(album)
    }
}
