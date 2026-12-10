package st.monochrome.app.data

import st.monochrome.core.LyricsApi as CoreLyrics

class LyricsApi internal constructor(private val core: CoreLyrics) {
    fun peek(track: Track): Lyrics? = core.peek(track)

    suspend fun get(track: Track): Lyrics = core.get(track)
}
