package st.monochrome.app.data

import android.net.Uri
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import st.monochrome.core.Account as CoreAccount

class Account internal constructor(
    private val core: CoreAccount,
    val user: StateFlow<AccountUser?>,
    val profile: StateFlow<Profile?>,
    val messages: SharedFlow<String>,
    val events: SharedFlow<AuthEvent>,
) {
    val signedIn: Boolean get() = core.signedIn()

    fun setProfile(p: Profile?) = core.setProfile(p)

    suspend fun signIn(email: String, password: String) = core.signIn(email, password)

    suspend fun signUp(email: String, password: String): Boolean = core.signUp(email, password)

    suspend fun requestPasswordReset(email: String) = core.requestPasswordReset(email)

    suspend fun socialSignInUrl(provider: String): String = core.socialSignInUrl(provider)

    fun handleCallback(uri: Uri): Boolean = core.handleCallback(uri.toString())

    suspend fun refresh() = core.refresh()

    suspend fun signOut() = core.signOut()

    suspend fun updateProfile(fields: Map<String, String>) = core.updateProfile(fields)

    suspend fun isUsernameTaken(username: String): Boolean = core.isUsernameTaken(username)
}
