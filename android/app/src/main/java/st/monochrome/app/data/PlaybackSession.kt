package st.monochrome.app.data

import kotlinx.coroutines.flow.StateFlow
import st.monochrome.core.Session

class PlaybackSession internal constructor(private val core: Session, val challenge: StateFlow<Challenge>) {
    enum class Challenge { None, Running, Interactive, Failed }

    val current: String get() = core.current()

    fun isFresh() = core.isFresh()

    fun invalidate() = core.invalidate()

    suspend fun ensure(quiet: Boolean = false): String = core.ensure(quiet)

    fun onChallengeState(interactive: Boolean) = core.onChallengeState(interactive)

    fun onToken(token: String) = core.onToken(token)

    fun onChallengeError() = core.onChallengeError()

    fun dismissFailure() = core.dismissFailure()

    fun retry() = core.retry()

    companion object {
        const val CHALLENGE_URL = "https://monochrome.st/challenge"
    }
}
