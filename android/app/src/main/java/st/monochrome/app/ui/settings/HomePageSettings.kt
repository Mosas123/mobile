package st.monochrome.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import st.monochrome.app.data.HomePrefs
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.monoSwitchColors
import st.monochrome.app.ui.theme.Mono

@Composable
fun HomePageSettingsScreen(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding)) {
        Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = mono.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Mono.Text) }
            Text("Home page", style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(12.dp))
        HomeToggle(HomePrefs.SONGS, "Show Recommended Songs", "Display recommended songs section on home page")
        HomeToggle(HomePrefs.ALBUMS, "Show Recommended Albums", "Display recommended albums section on home page")
        HomeToggle(HomePrefs.ARTISTS, "Show Recommended Artists", "Display recommended artists section on home page")
        HomeToggle(HomePrefs.JUMP, "Show Jump Back In", "Display jump back in section on home page")
        HomeToggle(HomePrefs.PICKS, "Show Editor's Picks", "Display editor's picks section on home page")
        HomeToggle(HomePrefs.SHUFFLE, "Shuffle Editor's Picks", "Randomize the order of editor's picks")
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun HomeToggle(key: String, title: String, subtitle: String) {
    val prefs = LocalMono.current.container.homePrefs
    val on by prefs.flow(key).collectAsStateWithLifecycle()
    Row(
        Modifier.fillMaxWidth().clickable { prefs.set(key, !on) }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
        }
        Switch(checked = on, onCheckedChange = { prefs.set(key, it) }, colors = monoSwitchColors())
    }
}
