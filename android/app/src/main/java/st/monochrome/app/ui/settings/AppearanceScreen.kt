package st.monochrome.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.monoSwitchColors
import st.monochrome.app.ui.theme.Appearance
import st.monochrome.app.ui.theme.Mono
import st.monochrome.app.ui.theme.color
import st.monochrome.core.ThemeOption
import kotlin.math.roundToInt

@Composable
fun AppearanceScreen(contentPadding: PaddingValues) {
    val mono = LocalMono.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding)) {
        Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = mono.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Mono.Text) }
            Text("Appearance", style = MaterialTheme.typography.titleLarge)
        }
        Heading("Theme")
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Appearance.themes.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { t -> ThemeTile(t, t.id == Appearance.theme, Modifier.weight(1f)) { Appearance.updateTheme(t.id) } }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Line()
        Heading("Colors")
        Toggle("Dynamic colors", "Tint screens with colors from the album art", Appearance.dynamicColors, Appearance::updateDynamicColors)
        Line()
        Heading("Text")
        val percent = (Appearance.fontScale * 100).roundToInt()
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Font size", style = MaterialTheme.typography.titleMedium)
                Text("$percent%", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            }
            if (percent != 100) TextButton(onClick = { Appearance.updateFontScale(1f) }) { Text("Reset", color = Mono.Muted) }
        }
        Slider(
            value = Appearance.fontScale,
            onValueChange = { Appearance.updateFontScale((it * 20).roundToInt() / 20f) },
            valueRange = Appearance.FONT_SCALES,
            steps = 8,
            colors = SliderDefaults.colors(thumbColor = Mono.Text, activeTrackColor = Mono.Text, inactiveTrackColor = Mono.Line, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Line()
        Heading("Player")
        Toggle("Square album cover", "Use square corners for artwork in the full player", Appearance.squareCover, Appearance::updateSquareCover)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ThemeTile(theme: ThemeOption, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val swatch = theme.swatch.map { it.color() }
    val bg = swatch.getOrElse(0) { Color.Black }
    val fg = swatch.getOrElse(1) { Color.White }
    val highlight = swatch.getOrElse(2) { fg }
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.clip(shape).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.3f).clip(shape)
                .border(if (selected) 2.dp else 1.dp, if (selected) Mono.Text else Mono.Line, shape),
        ) {
            if (theme.id == "system") {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxSize().background(Color.Black))
                    Box(Modifier.weight(1f).fillMaxSize().background(Color.White))
                }
            } else {
                Column(Modifier.fillMaxSize().background(bg).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(highlight))
                    Box(Modifier.fillMaxWidth(0.8f).height(5.dp).clip(CircleShape).background(fg))
                    Box(Modifier.fillMaxWidth(0.5f).height(5.dp).clip(CircleShape).background(fg.copy(alpha = 0.5f)))
                }
            }
        }
        Text(
            theme.name,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) Mono.Text else Mono.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(vertical = 6.dp),
        )
    }
}

@Composable
private fun Toggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, colors = monoSwitchColors())
    }
}

@Composable
private fun Heading(title: String) {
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
