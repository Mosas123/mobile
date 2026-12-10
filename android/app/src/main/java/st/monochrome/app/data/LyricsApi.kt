package st.monochrome.app.data

import st.monochrome.core.LyricsExport
import st.monochrome.core.LyricsFormat
import st.monochrome.core.LyricsApi as CoreLyrics

class LyricsApi internal constructor(private val core: CoreLyrics) {
    fun peek(track: Track): Lyrics? = core.peek(track)

    suspend fun get(track: Track): Lyrics = core.get(track)

    suspend fun translate(track: Track): Lyrics = core.translate(track)

    suspend fun romanize(track: Track): Lyrics = core.romanize(track)

    fun offset(trackId: String): Long = core.offset(trackId)

    fun setOffset(trackId: String, ms: Long) = core.setOffset(trackId, ms)

    fun export(track: Track, lrc: Boolean): LyricsExport? = core.export(track, if (lrc) LyricsFormat.LRC else LyricsFormat.PLAIN)
}
