package st.monochrome.app.ui.settings

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import st.monochrome.app.data.ScrobbleHook
import st.monochrome.app.data.label
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.ConfirmDialog
import st.monochrome.app.ui.components.MonoTextField
import st.monochrome.app.ui.components.monoSwitchColors
import st.monochrome.app.ui.theme.Mono
import st.monochrome.core.ScrobbleAccount
import st.monochrome.core.ScrobbleService
import st.monochrome.core.ScrobbleState

private enum class ScrobbleDialog { LastFmLogin, LastFmKeys, ListenBrainz, Maloja }

@Composable
fun ScrobblingScreen(contentPadding: PaddingValues, onBack: () -> Unit) {
    val mono = LocalMono.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by ScrobbleHook.state.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf<ScrobbleService?>(null) }
    var dialog by remember { mutableStateOf<ScrobbleDialog?>(null) }
    var disconnecting by remember { mutableStateOf<ScrobbleService?>(null) }
    var threshold by remember { mutableFloatStateOf(75f) }

    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) {
        ScrobbleHook.refresh()
        ScrobbleHook.state.value?.let { threshold = it.threshold.toFloat() }
        ScrobbleHook.core.flush()
    }
    LaunchedEffect(Unit) { ScrobbleHook.messages.collect { mono.toast(it) } }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (busy == null) ScrobbleHook.resumePending()
    }

    fun change(block: () -> Unit) {
        block()
        ScrobbleHook.refresh()
    }

    fun connect(service: ScrobbleService) {
        busy = service
        scope.launch {
            try {
                val url = ScrobbleHook.core.beginAuth(service)
                val dark = CustomTabColorSchemeParams.Builder().setToolbarColor(android.graphics.Color.BLACK).build()
                CustomTabsIntent.Builder()
                    .setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK)
                    .setDefaultColorSchemeParams(dark)
                    .setShowTitle(true)
                    .build()
                    .launchUrl(context, Uri.parse(url))
            } catch (e: Exception) {
                mono.toast(e.message ?: "Couldn't connect to ${service.label}")
            } finally {
                busy = null
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding)) {
        Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Mono.Text) }
            Text("Scrobbling", style = MaterialTheme.typography.titleLarge)
        }
        val s = state ?: return@Column
        Title("General")
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Scrobble threshold", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("${threshold.toInt()}%", style = MaterialTheme.typography.titleSmall, color = Mono.Muted)
            }
            Text("How much of a track to play before scrobbling, up to 4 minutes", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            Slider(
                value = threshold,
                onValueChange = { threshold = it },
                onValueChangeFinished = { change { ScrobbleHook.core.setThreshold(threshold.toInt().toUInt()) } },
                valueRange = 10f..100f,
                steps = 17,
                colors = SliderDefaults.colors(thumbColor = Mono.Text, activeTrackColor = Mono.Text, inactiveTrackColor = Mono.Line),
            )
        }
        if (s.queued > 0u) {
            ScrobbleRow(
                "Waiting to send",
                if (s.queued == 1u) "1 item will be sent when you're online" else "${s.queued} items will be sent when you're online",
            ) {
                RowAction("Retry") { ScrobbleHook.core.flush() }
            }
        }
        listOf(ScrobbleService.SONOSPHERE, ScrobbleService.LAST_FM, ScrobbleService.LIBRE_FM).forEach { service ->
            val a = s.account(service) ?: return@forEach
            Line()
            Title(service.label)
            ScrobbleRow(
                if (a.connected) "Connected as ${a.username ?: service.label}" else "Not connected",
                if (a.connected) "Scrobbles go to your ${service.label} profile" else "Connect your ${service.label} account to scrobble tracks",
            ) {
                when {
                    busy == service -> CircularProgressIndicator(Modifier.padding(8.dp).size(20.dp), color = Mono.Muted, strokeWidth = 2.dp)
                    a.connected -> RowAction("Disconnect", danger = true) { disconnecting = service }
                    else -> RowAction("Connect") { if (busy == null) connect(service) }
                }
            }
            if (a.connected) {
                ToggleRow("Enable scrobbling", "Scrobble played tracks to ${service.label}", a.enabled) {
                    change { ScrobbleHook.core.setEnabled(service, it) }
                }
                ToggleRow("Love on like", "Love tracks on ${service.label} when you like them", a.loveOnLike) {
                    change { ScrobbleHook.core.setLoveOnLike(service, it) }
                }
            } else if (service == ScrobbleService.LAST_FM) {
                ScrobbleRow("Sign in with password", "Use your Last.fm username and password instead", onClick = { dialog = ScrobbleDialog.LastFmLogin })
            }
            if (service == ScrobbleService.LAST_FM) {
                ScrobbleRow(
                    "Custom API credentials",
                    if (s.lastfmCustom) "Using your own API key" else "Use your own Last.fm API key and secret",
                    onClick = { dialog = ScrobbleDialog.LastFmKeys },
                )
            }
        }
        Line()
        Title("ListenBrainz")
        s.account(ScrobbleService.LISTEN_BRAINZ)?.let { a ->
            ScrobbleRow(
                "User token",
                if (a.connected) a.username?.let { "Connected as $it" } ?: "Token saved" else "Found on your ListenBrainz profile page",
                onClick = { dialog = ScrobbleDialog.ListenBrainz },
            )
            if (a.connected) {
                ToggleRow("ListenBrainz scrobbling", "Submit listens to ListenBrainz", a.enabled) {
                    change { ScrobbleHook.core.setEnabled(ScrobbleService.LISTEN_BRAINZ, it) }
                }
                ToggleRow("Love on like", "Love tracks on ListenBrainz when you like them", a.loveOnLike) {
                    change { ScrobbleHook.core.setLoveOnLike(ScrobbleService.LISTEN_BRAINZ, it) }
                }
                ScrobbleRow("Disconnect", "Remove your ListenBrainz token from this device", onClick = { disconnecting = ScrobbleService.LISTEN_BRAINZ })
            }
        }
        Line()
        Title("Maloja")
        s.account(ScrobbleService.MALOJA)?.let { a ->
            ScrobbleRow(
                "Server",
                if (a.connected) s.malojaUrl.removePrefix("https://") else "Submit listens to a self-hosted Maloja server",
                onClick = { dialog = ScrobbleDialog.Maloja },
            )
            if (a.connected) {
                ToggleRow("Maloja scrobbling", "Submit listens to your Maloja server", a.enabled) {
                    change { ScrobbleHook.core.setEnabled(ScrobbleService.MALOJA, it) }
                }
                ScrobbleRow("Disconnect", "Remove your Maloja API key from this device", onClick = { disconnecting = ScrobbleService.MALOJA })
            }
        }
        Spacer(Modifier.height(24.dp))

        val close = { dialog = null; ScrobbleHook.refresh() }
        when (dialog) {
            ScrobbleDialog.LastFmLogin -> LastFmLoginDialog(close)
            ScrobbleDialog.LastFmKeys -> LastFmKeysDialog(s, close)
            ScrobbleDialog.ListenBrainz -> ListenBrainzDialog(s, close)
            ScrobbleDialog.Maloja -> MalojaDialog(s, close)
            null -> {}
        }
        disconnecting?.let { service ->
            ConfirmDialog(
                title = "Disconnect from ${service.label}?",
                body = "Unsent scrobbles for this service will be discarded.",
                confirm = "Disconnect",
                destructive = true,
                onConfirm = {
                    disconnecting = null
                    change { ScrobbleHook.core.disconnect(service) }
                },
                onDismiss = { disconnecting = null },
            )
        }
    }
}

private fun ScrobbleState.account(service: ScrobbleService): ScrobbleAccount? = accounts.firstOrNull { it.service == service }

@Composable
private fun Title(title: String) {
    Text(
        title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = Mono.Muted,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp),
    )
}

@Composable
private fun Line() {
    HorizontalDivider(color = Mono.Line, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun ScrobbleRow(title: String, subtitle: String, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
        }
        trailing()
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ScrobbleRow(title, subtitle, onClick = { onChange(!checked) }) {
        Switch(checked = checked, onCheckedChange = onChange, colors = monoSwitchColors())
    }
}

@Composable
private fun RowAction(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = if (danger) MaterialTheme.colorScheme.error else Mono.Text,
        modifier = Modifier.clickable(onClick = onClick).padding(8.dp),
    )
}

@Composable
private fun FormDialog(
    title: String,
    confirm: String,
    canConfirm: Boolean,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = Mono.Raised,
        titleContentColor = Mono.Text,
        textContentColor = Mono.Muted,
        title = { Text(title) },
        text = { Column { content() } },
        confirmButton = {
            TextButton(enabled = canConfirm && !busy, onClick = onConfirm) { Text(confirm, color = if (canConfirm && !busy) Mono.Text else Mono.Faint) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel", color = Mono.Muted) } },
    )
}

@Composable
private fun LastFmLoginDialog(onDone: () -> Unit) {
    val mono = LocalMono.current
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    FormDialog(
        title = "Last.fm",
        confirm = if (busy) "Signing in…" else "Login",
        canConfirm = username.isNotBlank() && password.isNotEmpty(),
        busy = busy,
        onConfirm = {
            busy = true
            error = null
            scope.launch {
                try {
                    val name = ScrobbleHook.core.loginLastfm(username, password)
                    mono.toast("Connected to Last.fm as $name")
                    onDone()
                } catch (e: Exception) {
                    error = e.message ?: "Couldn't sign in"
                } finally {
                    busy = false
                }
            }
        },
        onDismiss = onDone,
    ) {
        Text("Enter your Last.fm credentials. Your password is sent only to Last.fm.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(14.dp))
        MonoTextField(username, { username = it }, "Username", Modifier.fillMaxWidth(), enabled = !busy)
        MonoTextField(
            password,
            { password = it },
            "Password",
            Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
            isError = error != null,
            supportingText = error,
            enabled = !busy,
        )
    }
}

@Composable
private fun LastFmKeysDialog(state: ScrobbleState, onDone: () -> Unit) {
    var custom by remember { mutableStateOf(state.lastfmCustom) }
    var key by remember { mutableStateOf(state.lastfmApiKey) }
    var secret by remember { mutableStateOf(state.lastfmApiSecret) }
    FormDialog(
        title = "Custom API credentials",
        confirm = "Save",
        canConfirm = !custom || (key.isNotBlank() && secret.isNotBlank()),
        busy = false,
        onConfirm = {
            ScrobbleHook.core.setLastfmCredentials(custom, key, secret)
            onDone()
        },
        onDismiss = onDone,
    ) {
        Row(Modifier.fillMaxWidth().clickable { custom = !custom }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Use custom API credentials", style = MaterialTheme.typography.titleMedium, color = Mono.Text)
                Text("Use your own Last.fm API key and secret", style = MaterialTheme.typography.bodyMedium)
            }
            Switch(checked = custom, onCheckedChange = { custom = it }, colors = monoSwitchColors())
        }
        if (custom) {
            Spacer(Modifier.height(14.dp))
            MonoTextField(key, { key = it }, "API key", Modifier.fillMaxWidth())
            MonoTextField(
                secret,
                { secret = it },
                "API secret",
                Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(),
                supportingText = "Reconnect after saving",
            )
        }
    }
}

@Composable
private fun ListenBrainzDialog(state: ScrobbleState, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf(state.listenbrainzToken) }
    var url by remember { mutableStateOf(state.listenbrainzUrl) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    FormDialog(
        title = "ListenBrainz",
        confirm = if (busy) "Checking…" else "Save",
        canConfirm = true,
        busy = busy,
        onConfirm = {
            busy = true
            error = null
            scope.launch {
                try {
                    ScrobbleHook.core.setListenbrainz(token, url)
                    onDone()
                } catch (e: Exception) {
                    error = e.message ?: "Couldn't save token"
                } finally {
                    busy = false
                }
            }
        },
        onDismiss = onDone,
    ) {
        Text("Submit listens to ListenBrainz. Leave the token empty to disconnect.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(14.dp))
        MonoTextField(
            token,
            { token = it },
            "User token",
            Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            isError = error != null,
            supportingText = error ?: "Found on your ListenBrainz profile page",
            enabled = !busy,
        )
        MonoTextField(
            url,
            { url = it },
            "Custom API URL",
            Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            supportingText = "Optional; leave empty for the official server",
            enabled = !busy,
        )
    }
}

@Composable
private fun MalojaDialog(state: ScrobbleState, onDone: () -> Unit) {
    var url by remember { mutableStateOf(state.malojaUrl) }
    var key by remember { mutableStateOf(state.malojaKey) }
    FormDialog(
        title = "Maloja",
        confirm = "Save",
        canConfirm = true,
        busy = false,
        onConfirm = {
            ScrobbleHook.core.setMaloja(url, key)
            onDone()
        },
        onDismiss = onDone,
    ) {
        Text("Submit listens to a self-hosted Maloja server.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(14.dp))
        MonoTextField(
            url,
            { url = it },
            "Server URL",
            Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            supportingText = "Your Maloja instance URL",
        )
        MonoTextField(
            key,
            { key = it },
            "API key",
            Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            supportingText = "Found in your Maloja settings",
        )
    }
}
