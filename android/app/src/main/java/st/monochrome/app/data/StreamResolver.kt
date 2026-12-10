package st.monochrome.app.data

import kotlinx.coroutines.runBlocking
import st.monochrome.core.CoreException
import st.monochrome.core.Streams
import java.io.IOException

class SessionRequiredException : IOException("Playback check required")

class StreamResolver internal constructor(private val core: Streams) {
    fun clear() = core.clearCache()

    fun probed(info: StreamInfo): StreamProbe? = core.probed(info)

    fun saved(trackId: String, quality: String): StreamProbe? = core.saved(trackId, quality)

    fun save(trackId: String, quality: String, p: StreamProbe) = core.save(trackId, quality, p)

    fun probe(info: StreamInfo): StreamProbe? = runBlocking { core.probe(info) }

    fun info(trackId: String): StreamInfo? = core.info(trackId)

    fun info(trackId: String, quality: String): StreamInfo? = core.infoFor(trackId, quality)

    fun resolve(trackId: String, quality: String): StreamInfo = runBlocking {
        try {
            core.resolve(trackId, quality)
        } catch (e: CoreException.SessionRequired) {
            throw SessionRequiredException()
        } catch (e: CoreException) {
            throw IOException(e.message, e)
        }
    }

    fun forget(trackId: String) = core.forget(trackId)

    fun report(trackId: String, ok: Boolean) = core.report(trackId, ok)
}
