package st.monochrome.app.ui.account

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import st.monochrome.app.data.Profile
import st.monochrome.app.data.SyncShapes
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.Artwork
import st.monochrome.app.ui.components.ConfirmDialog
import st.monochrome.app.ui.components.MonoTextField
import st.monochrome.app.ui.theme.Mono

private enum class Dialog { None, Edit, SignOut, Clear }

@Composable
fun AccountScreen(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val account = mono.container.account
    val sync = mono.container.sync
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val user by account.user.collectAsStateWithLifecycle()
    val profile by account.profile.collectAsStateWithLifecycle()
    val status by sync.status.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf(Dialog.None) }
    var alsoLocal by remember { mutableStateOf(false) }

    val u = user ?: return
    val name = profile?.displayName ?: u.name ?: profile?.username ?: "Your account"

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding)) {
        Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = mono.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Mono.Text) }
            Text("Account", style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Artwork(profile?.avatarUrl ?: u.image, Modifier.size(112.dp), circle = true)
            Spacer(Modifier.height(16.dp))
            Text(name, style = MaterialTheme.typography.headlineMedium)
            profile?.username?.let { Text("@$it", style = MaterialTheme.typography.bodyLarge, color = Mono.Muted) }
            u.email?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Mono.Faint, modifier = Modifier.padding(top = 2.dp)) }
        }
        Section("Profile")
        Item("Edit profile", "Display name, username and avatar") { dialog = Dialog.Edit }
        profile?.username?.let { handle ->
            Item("View profile on the web", "monochrome.st/user/@$handle") {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://monochrome.st/user/@" + Uri.encode(handle))))
            }
        }
        Divider()
        Section("Sync")
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !status.syncing) { sync.syncNow() }.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Sync now", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        status.syncing -> "Syncing…"
                        status.error != null -> status.error!!
                        status.lastSynced > 0 -> "Last synced " + DateUtils.getRelativeTimeSpanString(
                            status.lastSynced, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                        )
                        else -> "Library, history and playlists sync automatically"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (status.error != null && !status.syncing) MaterialTheme.colorScheme.error else Mono.Muted,
                )
            }
            if (status.syncing) CircularProgressIndicator(color = Mono.Muted, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        }
        Item("Clear cloud data", "Remove your synced library, history and playlists from the server", danger = true) {
            alsoLocal = false
            dialog = Dialog.Clear
        }
        Divider()
        Section("Session")
        Item("Sign out", "Your library stays on this device") { dialog = Dialog.SignOut }
        Spacer(Modifier.height(24.dp))
    }

    when (dialog) {
        Dialog.Edit -> EditProfileDialog(profile, u.name, onDismiss = { dialog = Dialog.None })
        Dialog.SignOut -> ConfirmDialog(
            "Sign out?",
            "Your library and playlists stay on this device but stop syncing until you sign in again.",
            "Sign out",
            onConfirm = {
                dialog = Dialog.None
                scope.launch {
                    account.signOut()
                    mono.toast("Signed out")
                }
            },
            onDismiss = { dialog = Dialog.None },
        )
        Dialog.Clear -> ConfirmDialog(
            "Clear cloud data?",
            "This permanently removes your liked songs, albums, artists, history, playlists and folders from your Monochrome account, then signs you out. This can't be undone.",
            "Clear",
            destructive = true,
            onConfirm = {
                dialog = Dialog.None
                val local = alsoLocal
                scope.launch {
                    runCatching { sync.clearCloud(local) }
                        .onSuccess {
                            account.signOut()
                            mono.toast("Cloud data cleared")
                        }
                        .onFailure { mono.toast(it.message ?: "Couldn't clear cloud data") }
                }
            },
            onDismiss = { dialog = Dialog.None },
            extra = {
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp).clickable { alsoLocal = !alsoLocal },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = alsoLocal,
                        onCheckedChange = { alsoLocal = it },
                        colors = CheckboxDefaults.colors(checkedColor = Mono.Text, checkmarkColor = Mono.Black, uncheckedColor = Mono.Faint),
                    )
                    Text("Also clear this device", style = MaterialTheme.typography.bodyMedium, color = Mono.Text)
                }
            },
        )
        Dialog.None -> {}
    }
}

@Composable
private fun EditProfileDialog(profile: Profile?, fallbackName: String?, onDismiss: () -> Unit) {
    val mono = LocalMono.current
    val account = mono.container.account
    val scope = rememberCoroutineScope()
    var displayName by rememberSaveable { mutableStateOf(profile?.displayName ?: fallbackName ?: "") }
    var username by rememberSaveable { mutableStateOf(profile?.username ?: "") }
    var avatar by rememberSaveable { mutableStateOf(profile?.avatarUrl ?: "") }
    var usernameError by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val avatarInvalid = avatar.isNotBlank() && !SyncShapes.isUrl(avatar.trim())
    val canSave = !busy && username.isNotBlank() && !avatarInvalid

    fun save() {
        val newUsername = username.trim()
        busy = true
        error = null
        usernameError = null
        scope.launch {
            try {
                if (newUsername != profile?.username && account.isUsernameTaken(newUsername)) {
                    usernameError = "Username is already taken"
                    return@launch
                }
                account.updateProfile(
                    mapOf(
                        "username" to newUsername,
                        "display_name" to displayName.trim(),
                        "avatar_url" to avatar.trim(),
                    ),
                )
                mono.toast("Profile saved")
                onDismiss()
            } catch (e: Exception) {
                error = e.message ?: "Couldn't save profile"
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = Mono.Raised,
        titleContentColor = Mono.Text,
        title = { Text("Edit profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MonoTextField(
                    displayName, { displayName = it.take(64) }, "Display name",
                    Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
                MonoTextField(
                    username, { username = it.replace(" ", "").take(32); usernameError = null }, "Username",
                    Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                    isError = usernameError != null,
                    supportingText = usernameError ?: if (username.isBlank()) "Username cannot be empty" else null,
                )
                MonoTextField(
                    avatar, { avatar = it }, "Avatar image URL",
                    Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    isError = avatarInvalid,
                    supportingText = if (avatarInvalid) "Use an https:// image link" else null,
                )
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = canSave, onClick = ::save) {
                if (busy) CircularProgressIndicator(color = Mono.Muted, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                else Text("Save", color = if (canSave) Mono.Text else Mono.Faint)
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel", color = Mono.Muted) } },
    )
}

@Composable
private fun Section(title: String) {
    Text(
        title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = Mono.Muted,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp),
    )
}

@Composable
private fun Divider() {
    HorizontalDivider(color = Mono.Line, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun Item(title: String, subtitle: String, danger: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (danger) MaterialTheme.colorScheme.error else Mono.Text)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
        }
        Spacer(Modifier.width(8.dp))
    }
}
