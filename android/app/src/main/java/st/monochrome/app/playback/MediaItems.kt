package st.monochrome.app.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import st.monochrome.app.data.StreamQuality
import st.monochrome.app.data.Track
import st.monochrome.app.data.artistLine
import st.monochrome.app.data.param
import st.monochrome.core.decodeTrack
import st.monochrome.core.encodeTrack

private const val KEY_TRACK = "mono.track"
private const val KEY_SOURCE = "mono.source"
private const val KEY_FROM = "mono.from"
private const val KEY_UID = "mono.uid"

enum class QueueSource { Context, Queue, Auto }

const val SCHEME = "mono"

fun Track.toMediaItem(quality: StreamQuality, source: QueueSource = QueueSource.Context, from: String? = null): MediaItem {
    val extras = Bundle().apply {
        putString(KEY_TRACK, encodeTrack(this@toMediaItem))
        putString(KEY_SOURCE, source.name)
        from?.let { putString(KEY_FROM, it) }
        putString(KEY_UID, java.util.UUID.randomUUID().toString())
    }
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artistLine)
        .setAlbumTitle(albumTitle)
        .setArtworkUri(artwork?.let(Uri::parse))
        .setDurationMs(durationMs.takeIf { it > 0 })
        .setTrackNumber(trackNumber)
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setExtras(extras)
        .build()
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(Uri.Builder().scheme(SCHEME).authority("track").appendPath(id).appendQueryParameter("q", quality.param).build())
        .setMediaMetadata(metadata)
        .build()
}

fun MediaItem.withQuality(quality: StreamQuality): MediaItem =
    if (localConfiguration?.uri?.getQueryParameter("q") == quality.param) this
    else buildUpon().setUri(Uri.Builder().scheme(SCHEME).authority("track").appendPath(mediaId).appendQueryParameter("q", quality.param).build()).build()

val MediaItem.track: Track?
    get() = mediaMetadata.extras?.getString(KEY_TRACK)?.let(::decodeTrack)

val MediaItem.source: QueueSource
    get() = mediaMetadata.extras?.getString(KEY_SOURCE)?.let { runCatching { QueueSource.valueOf(it) }.getOrNull() } ?: QueueSource.Context

val MediaItem.from: String?
    get() = mediaMetadata.extras?.getString(KEY_FROM)

val MediaItem.uid: String
    get() = mediaMetadata.extras?.getString(KEY_UID) ?: mediaId
