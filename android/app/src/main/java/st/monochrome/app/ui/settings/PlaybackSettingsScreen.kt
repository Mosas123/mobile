package st.monochrome.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import st.monochrome.app.playback.PlaybackSettings
import st.monochrome.app.playback.ReplayGainMode
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.monoSwitchColors
import st.monochrome.app.ui.theme.Mono

@Composable
fun PlaybackSettingsScreen(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    val settings = PlaybackSettings.get(LocalContext.current)
    val c by settings.state.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding)) {
        Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = mono.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Mono.Text) }
            Text("Playback", style = MaterialTheme.typography.titleLarge)
        }
        Title("Speed")
        Option("Playback Speed", "Currently ${PlaybackSettings.speedLabel(c.speed)}") {
            if (c.speed != 1f) TextButton(onClick = { settings.update { it.copy(speed = 1f) } }) { Text("Reset", color = Mono.Text) }
        }
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("0.25x", style = MaterialTheme.typography.bodySmall, color = Mono.Faint)
            Slider(
                value = c.speed,
                onValueChange = { v -> settings.update { it.copy(speed = Math.round(v * 100) / 100f) } },
                valueRange = PlaybackSettings.MIN_SPEED..PlaybackSettings.MAX_SPEED,
                colors = SliderDefaults.colors(thumbColor = Mono.Text, activeTrackColor = Mono.Text, inactiveTrackColor = Mono.Line),
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            Text("4x", style = MaterialTheme.typography.bodySmall, color = Mono.Faint)
        }
        Option("Preserve Pitch", "Keep the original pitch when changing speed", onClick = { settings.update { it.copy(preservePitch = !it.preservePitch) } }) {
            Switch(c.preservePitch, { on -> settings.update { it.copy(preservePitch = on) } }, colors = monoSwitchColors())
        }
        Line()
        Title("Transitions")
        Option("Gapless Playback", "Start the next track with no silence in between", onClick = { settings.update { it.copy(gapless = !it.gapless) } }) {
            Switch(c.gapless, { on -> settings.update { it.copy(gapless = on) } }, colors = monoSwitchColors())
        }
        Option("Crossfade", "Overlap the end and start of tracks", onClick = { settings.update { it.copy(crossfade = !it.crossfade) } }) {
            Switch(c.crossfade, { on -> settings.update { it.copy(crossfade = on) } }, colors = monoSwitchColors())
        }
        Option("Crossfade Duration", "How long tracks overlap", enabled = c.crossfade) {
            Choice(seconds(c.crossfadeSeconds), PlaybackSettings.CROSSFADE_OPTIONS, ::seconds, enabled = c.crossfade) { n ->
                settings.update { it.copy(crossfadeSeconds = n) }
            }
        }
        Line()
        Title("Volume")
        Option("ReplayGain Mode", "Normalize volume across tracks") {
            Choice(c.replayGain.label, ReplayGainMode.entries, { it.label }) { m -> settings.update { it.copy(replayGain = m) } }
        }
        Option("ReplayGain Pre-Amp", "Extra gain in dB", enabled = c.replayGain != ReplayGainMode.Off) {
            val on = c.replayGain != ReplayGainMode.Off
            IconButton(enabled = on, onClick = { settings.update { it.copy(preamp = (it.preamp - 0.5f).coerceAtLeast(-15f)) } }) {
                Icon(Icons.Rounded.Remove, "Decrease", tint = Mono.Text)
            }
            Text(
                "%+.1f dB".format(c.preamp),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 64.dp),
            )
            IconButton(enabled = on, onClick = { settings.update { it.copy(preamp = (it.preamp + 0.5f).coerceAtMost(15f)) } }) {
                Icon(Icons.Rounded.Add, "Increase", tint = Mono.Text)
            }
        }
        Text(
            "ReplayGain is applied when the stream provides loudness data.",
            style = MaterialTheme.typography.bodySmall,
            color = Mono.Faint,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        Spacer(Modifier.height(24.dp))
    }
}

private fun seconds(n: Int) = if (n == 1) "1 second" else "$n seconds"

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
private fun Option(
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .alpha(if (enabled) 1f else 0.4f),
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
private fun <T> Choice(label: String, options: List<T>, name: (T) -> String, enabled: Boolean = true, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, enabled = enabled) {
            Text(label, color = Mono.Text)
            Icon(Icons.Rounded.UnfoldMore, null, tint = Mono.Muted, modifier = Modifier.padding(start = 4.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Mono.Raised) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(name(o), color = Mono.Text) }, onClick = {
                    open = false
                    onPick(o)
                })
            }
        }
    }
}
