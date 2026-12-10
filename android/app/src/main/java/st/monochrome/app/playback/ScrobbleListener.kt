package st.monochrome.app.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import st.monochrome.app.data.ScrobbleHook

class ScrobbleListener(private val player: Player) : Player.Listener {
    private var repeats = 0

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        repeats = if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) repeats + 1 else 0
        report()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) = report()

    private fun report() {
        val item = player.currentMediaItem
        ScrobbleHook.playback(item?.track, "${item?.uid}:$repeats", player.isPlaying)
    }
}
