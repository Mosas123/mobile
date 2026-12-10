package st.monochrome.app.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import st.monochrome.app.playback.AudioEffects
import st.monochrome.app.ui.components.MonoTextField
import st.monochrome.app.ui.components.monoSwitchColors
import st.monochrome.app.ui.theme.Mono
import st.monochrome.core.CrossfeedLevel
import st.monochrome.core.DspSettings
import st.monochrome.core.EqBand
import st.monochrome.core.FilterKind
import st.monochrome.core.FreqPoint
import st.monochrome.core.HeadphoneEntry

@Composable
fun AudioEffectsRow() {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Audio effects", style = MaterialTheme.typography.titleMedium)
            Text("Equalizer, AutoEQ, mono and spatial audio", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
        }
    }
    if (open) {
        Dialog(
            onDismissRequest = { open = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            AudioEffectsScreen(onBack = { open = false })
        }
    }
}

@Composable
private fun FxGroup(title: String) {
    Text(
        title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = Mono.Muted,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp),
    )
}

@Composable
private fun FxDivider() {
    HorizontalDivider(color = Mono.Line, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun FxSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
        }
        Switch(checked = checked, onCheckedChange = onChange, colors = monoSwitchColors())
    }
}

@Composable
private fun sliderColors() = SliderDefaults.colors(thumbColor = Mono.Text, activeTrackColor = Mono.Text, inactiveTrackColor = Mono.Line)

@Composable
private fun FxSlider(title: String, value: Double, range: ClosedFloatingPointRange<Float>, label: String, onChange: (Double) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
        Row {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(label, style = MaterialTheme.typography.labelMedium, color = Mono.Muted)
        }
        Slider(value = value.toFloat(), onValueChange = { onChange(it.toDouble()) }, valueRange = range, colors = sliderColors())
    }
}

@Composable
private fun Chip(title: String, on: Boolean, onClick: () -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = if (on) Color.Black else Mono.Text,
        modifier = Modifier.background(if (on) Mono.Text else Mono.Elevated, CircleShape).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun <T> FxMenu(title: String, options: List<Pair<T, String>>, selected: T, modifier: Modifier, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(
            Modifier.fillMaxWidth().background(Mono.Raised, RoundedCornerShape(10.dp)).clickable { expanded = true }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = Mono.Faint)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(options.firstOrNull { it.first == selected }?.second ?: "", style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                Icon(Icons.Rounded.UnfoldMore, null, tint = Mono.Muted, modifier = Modifier.size(14.dp))
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = Mono.Raised) {
            options.forEach { (v, label) ->
                DropdownMenuItem(
                    text = { Text(label, color = Mono.Text) },
                    trailingIcon = { if (v == selected) Icon(Icons.Rounded.Check, null, tint = Mono.Text) },
                    onClick = { expanded = false; onSelect(v) },
                )
            }
        }
    }
}

private fun formatHz(f: Double): String =
    if (f >= 1000) (if (f >= 10000) "%.0fk" else "%.1fk").format(f / 1000).replace(".0k", "k") else "%.0f".format(f)

private fun formatDb(v: Double): String = (if (v > 0) "+" else "") + "%.1f dB".format(v)

@Composable
private fun EqGraph(eq: List<FreqPoint>, measurement: List<FreqPoint>, target: List<FreqPoint>, corrected: List<FreqPoint>, enabled: Boolean) {
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = Mono.Faint, fontSize = 9.sp)
    Canvas(Modifier.fillMaxWidth().height(180.dp).background(Mono.Surface, RoundedCornerShape(12.dp))) {
        val all = eq + measurement + target + corrected
        val range = ceil(all.maxOfOrNull { abs(it.gain) } ?: 0.0).coerceIn(12.0, 36.0)
        fun x(f: Double) = (log10(f / 20) / 3).toFloat() * size.width
        fun y(d: Double) = (0.5 - d.coerceIn(-range, range) / (2 * range)).toFloat() * size.height
        listOf(50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0).forEach {
            drawLine(Mono.Line, Offset(x(it), 0f), Offset(x(it), size.height), 1f)
        }
        listOf(-range, -range / 2, range / 2, range).forEach { drawLine(Mono.Line, Offset(0f, y(it)), Offset(size.width, y(it)), 1f) }
        drawLine(Mono.Faint, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1f)
        listOf(100.0 to "100", 1000.0 to "1k", 10000.0 to "10k").forEach { (f, t) ->
            drawText(measurer, t, Offset(x(f) + 6f, size.height - 34f), labelStyle)
        }
        drawText(measurer, "+${range.toInt()}", Offset(8f, 6f), labelStyle)
        drawText(measurer, "-${range.toInt()}", Offset(8f, size.height - 34f), labelStyle)
        fun path(pts: List<FreqPoint>) = Path().apply {
            pts.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.freq), y(p.gain)) else lineTo(x(p.freq), y(p.gain)) }
        }
        if (target.isNotEmpty()) drawPath(path(target), Mono.Muted, style = Stroke(3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f))))
        if (measurement.isNotEmpty()) drawPath(path(measurement), Mono.Faint, style = Stroke(3f))
        if (corrected.isNotEmpty()) drawPath(path(corrected), Mono.DefaultAccent.copy(alpha = 0.8f), style = Stroke(3.5f))
        drawPath(path(eq), if (enabled) Mono.Text else Mono.Faint, style = Stroke(5f))
    }
}

@Composable
private fun BandEditor(band: EqBand, onChange: (EqBand) -> Unit, onRemove: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(80.dp).clickable { open = !open }) {
                Text("${formatHz(band.freq)} Hz", style = MaterialTheme.typography.titleSmall, color = if (band.enabled) Mono.Text else Mono.Faint)
                Text("${kindLabel(band.kind)} · Q ${"%.2f".format(band.q)}", style = MaterialTheme.typography.bodySmall, color = Mono.Faint)
            }
            Slider(
                value = band.gain.toFloat(),
                onValueChange = { onChange(band.copy(gain = (it * 10).roundToInt() / 10.0)) },
                valueRange = -30f..30f,
                colors = sliderColors(),
                modifier = Modifier.weight(1f),
            )
            Text("%+.1f".format(band.gain), style = MaterialTheme.typography.labelMedium, color = Mono.Muted, modifier = Modifier.widthIn(min = 44.dp))
        }
        if (open) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(FilterKind.PEAKING to "Peaking", FilterKind.LOWSHELF to "Low shelf", FilterKind.HIGHSHELF to "High shelf").forEach { (k, n) ->
                    Chip(n, band.kind == k) { onChange(band.copy(kind = k)) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Frequency", style = MaterialTheme.typography.bodySmall, color = Mono.Muted, modifier = Modifier.width(80.dp))
                Slider(
                    value = log10(band.freq).toFloat(),
                    onValueChange = { onChange(band.copy(freq = 10.0.pow(it.toDouble()).roundToInt().toDouble())) },
                    valueRange = log10(20f)..log10(20000f),
                    colors = sliderColors(),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Q", style = MaterialTheme.typography.bodySmall, color = Mono.Muted, modifier = Modifier.width(80.dp))
                Slider(
                    value = band.q.toFloat(),
                    onValueChange = { onChange(band.copy(q = (it * 100).roundToInt() / 100.0)) },
                    valueRange = 0.1f..10f,
                    colors = sliderColors(),
                )
            }
            Row {
                TextButton(onClick = { onChange(band.copy(enabled = !band.enabled)) }) {
                    Text(if (band.enabled) "Disable band" else "Enable band", color = Mono.Text)
                }
                Spacer(Modifier.weight(1f))
                if (onRemove != null) TextButton(onClick = onRemove) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

private fun kindLabel(k: FilterKind) = when (k) {
    FilterKind.PEAKING -> "PK"
    FilterKind.LOWSHELF -> "LS"
    FilterKind.HIGHSHELF -> "HS"
}

@Composable
fun AudioEffectsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val fx = remember { AudioEffects.get(context) }
    val s by fx.settings.collectAsStateWithLifecycle()
    val profiles by fx.profiles.collectAsStateWithLifecycle()
    val curves by fx.curves.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    var profileName by remember { mutableStateOf("") }
    val eq = remember(s.bands) { fx.engine.response(s.bands, AudioEffects.POINTS) }
    val hasMeasurement = s.headphone != null && curves.measurement.isNotEmpty()
    val corrected = if (hasMeasurement) curves.measurement.zip(eq) { m, e -> FreqPoint(m.freq, m.gain + if (s.eqEnabled) e.gain else 0.0) } else emptyList()

    DisposableEffect(Unit) { onDispose { fx.flush() } }

    Column(Modifier.fillMaxSize().background(Mono.Black).verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Mono.Text) }
            Text("Audio effects", style = MaterialTheme.typography.titleLarge)
        }
        FxGroup("Equalizer")
        FxSwitch("Equalizer", "Graphic and parametric EQ with presets and AutoEQ", s.eqEnabled) { v -> fx.edit { it.copy(eqEnabled = v) } }
        Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            EqGraph(eq, if (hasMeasurement) curves.measurement else emptyList(), if (hasMeasurement) curves.target else emptyList(), corrected, s.eqEnabled)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fx.presets.forEach { p -> Chip(p.name, s.preset == p.id) { fx.perform { it.applyPreset(p.id) } } }
        }
        FxSwitch("Auto preamp", "Lower the volume to leave headroom for boosts", s.autoPreamp) { v -> fx.edit { it.copy(autoPreamp = v) } }
        FxSlider("Preamp", s.preamp, -20f..20f, formatDb(s.preamp)) { v -> fx.edit { it.copy(preamp = (v * 10).roundToInt() / 10.0, autoPreamp = false) } }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Bands", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { fx.perform { it.setBandCount((s.bands.size - 1).coerceAtLeast(3).toUInt()) } }) { Icon(Icons.Rounded.Remove, "Fewer bands", tint = Mono.Text) }
            Text("${s.bands.size}", style = MaterialTheme.typography.titleSmall)
            IconButton(onClick = { fx.perform { it.setBandCount((s.bands.size + 1).coerceAtMost(32).toUInt()) } }) { Icon(Icons.Rounded.Add, "More bands", tint = Mono.Text) }
        }
        s.bands.forEachIndexed { i, b ->
            BandEditor(
                b,
                onChange = { nb -> fx.edit { cur -> if (i < cur.bands.size) cur.copy(bands = cur.bands.toMutableList().also { it[i] = nb }, preset = null) else cur } },
                onRemove = if (s.bands.size > 3) ({ fx.edit { cur -> if (i < cur.bands.size) cur.copy(bands = cur.bands.filterIndexed { j, _ -> j != i }, preset = null) else cur } }) else null,
            )
        }
        Row(Modifier.padding(horizontal = 12.dp)) {
            if (s.bands.size < 32) {
                TextButton(onClick = {
                    fx.edit { cur -> cur.copy(bands = (cur.bands + EqBand(1000.0, 0.0, 1.0, FilterKind.PEAKING, true)).sortedBy { it.freq }, preset = null) }
                }) { Text("Add band", color = Mono.Text) }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { fx.perform { it.reset() } }) { Text("Reset", color = Mono.Muted) }
        }
        FxDivider()
        FxGroup("Saved profiles")
        profiles.forEach { p ->
            Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { fx.perform { it.applyProfile(p.id) } }.padding(vertical = 6.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                    Text("${p.bands.size} bands · ${formatDb(p.preamp)} preamp", style = MaterialTheme.typography.bodySmall, color = Mono.Muted)
                }
                IconButton(onClick = { fx.setProfiles(fx.engine.deleteProfile(p.id)) }) { Icon(Icons.Rounded.Delete, "Delete", tint = Mono.Muted) }
            }
        }
        TextButton(onClick = { profileName = ""; naming = true }, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Save current as profile", color = Mono.Text) }
        FxDivider()
        AutoEqSection(fx, s)
        FxDivider()
        FxGroup("Channels")
        FxSwitch("Mono audio", "Combine left and right channels", s.mono) { v -> fx.edit { it.copy(mono = v) } }
        FxDivider()
        FxGroup("Spatial")
        FxSwitch("Spatial DSP", "Crossfeed and stereo width for headphones", s.spatialEnabled) { v -> fx.edit { it.copy(spatialEnabled = v) } }
        if (s.spatialEnabled) {
            FxSwitch("Crossfeed", "Simulate speaker presentation on headphones", s.crossfeedEnabled) { v -> fx.edit { it.copy(crossfeedEnabled = v) } }
            if (s.crossfeedEnabled) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(CrossfeedLevel.LOW to "Low", CrossfeedLevel.MEDIUM to "Medium", CrossfeedLevel.HIGH to "High").forEach { (l, n) ->
                        Chip(n, s.crossfeedLevel == l) { fx.edit { it.copy(crossfeedLevel = l) } }
                    }
                }
            }
            FxSwitch("Stereo width", "Adjust spatial width (0 = mono, 1 = neutral, 2 = wide)", s.widthEnabled) { v -> fx.edit { it.copy(widthEnabled = v) } }
            if (s.widthEnabled) {
                FxSlider("Width amount", s.width, 0f..2f, "%.2f".format(s.width)) { v -> fx.edit { it.copy(width = (v * 20).roundToInt() / 20.0) } }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (naming) {
        AlertDialog(
            onDismissRequest = { naming = false },
            containerColor = Mono.Raised,
            titleContentColor = Mono.Text,
            title = { Text("Save profile") },
            text = { MonoTextField(profileName, { profileName = it }, "Profile name") },
            confirmButton = {
                TextButton(onClick = {
                    naming = false
                    fx.flush()
                    fx.setProfiles(fx.engine.saveProfile(profileName))
                }) { Text("Save", color = Mono.Text) }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel", color = Mono.Muted) } },
        )
    }
}

@Composable
private fun AutoEqSection(fx: AudioEffects, s: DspSettings) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("all") }
    var results by remember { mutableStateOf<List<HeadphoneEntry>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(query, kind) {
        if (query.isNotEmpty()) delay(300)
        results = if (query.isBlank() && kind == "all") fx.engine.popularHeadphones()
        else fx.engine.searchHeadphones(query, if (kind == "all") null else kind, 100u)
    }

    fun run(entry: HeadphoneEntry) {
        busy = true
        status = "Loading ${entry.name}…"
        scope.launch {
            fx.flush()
            status = try {
                val r = fx.engine.applyAutoeq(entry)
                fx.apply(r.settings)
                if (r.applied > 0u) "Applied ${r.applied} bands for ${entry.name}" else "No correction needed"
            } catch (e: Exception) {
                "Couldn't load measurements for ${entry.name}"
            }
            busy = false
        }
    }

    FxGroup("AutoEQ")
    Text(
        "Correct your headphones' frequency response to a target curve using AutoEq measurements.",
        style = MaterialTheme.typography.bodyMedium,
        color = Mono.Muted,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
    )
    val h = s.headphone
    if (h != null) {
        Row(Modifier.padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(h.name, style = MaterialTheme.typography.titleSmall)
                Text(status ?: if (h.kind == "in-ear") "In-ear" else "Over-ear", style = MaterialTheme.typography.bodySmall, color = Mono.Muted)
            }
            TextButton(onClick = { run(h) }, enabled = !busy) { Text("Re-apply", color = Mono.Text) }
        }
    } else {
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Mono.Muted, modifier = Modifier.padding(horizontal = 20.dp)) }
    }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FxMenu("Target", fx.targets.map { it.id to it.label }, s.autoeqTarget, Modifier.weight(1f)) { v -> fx.edit { it.copy(autoeqTarget = v) }; fx.flush() }
            FxMenu("Filter bands", listOf(5u, 10u, 15u, 20u, 32u).map { it to "$it" }, s.autoeqBands, Modifier.weight(1f)) { v -> fx.edit { it.copy(autoeqBands = v) }; fx.flush() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FxMenu("Max Hz", listOf(6000u, 8000u, 10000u, 16000u, 20000u, 22000u).map { it to "${it / 1000u}k" }, s.autoeqMaxFreq, Modifier.weight(1f)) { v -> fx.edit { it.copy(autoeqMaxFreq = v) }; fx.flush() }
            FxMenu("Sample rate", listOf(44100u to "44.1k", 48000u to "48k", 96000u to "96k"), s.autoeqSampleRate, Modifier.weight(1f)) { v -> fx.edit { it.copy(autoeqSampleRate = v) }; fx.flush() }
        }
    }
    Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, tint = Mono.Faint, modifier = Modifier.padding(end = 8.dp))
        MonoTextField(query, { query = it }, "Search headphone model", Modifier.weight(1f))
    }
    Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("all" to "All", "over-ear" to "Over-ear", "in-ear" to "In-ear").forEach { (k, n) -> Chip(n, kind == k) { kind = k } }
        Spacer(Modifier.weight(1f))
        if (busy) CircularProgressIndicator(color = Mono.Muted, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
    }
    if (query.isEmpty() && kind == "all") {
        Text("POPULAR", style = MaterialTheme.typography.labelSmall, color = Mono.Faint, modifier = Modifier.padding(horizontal = 20.dp))
    }
    results.take(30).forEach { e ->
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !busy) { run(e) }.padding(horizontal = 20.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                Text(if (e.kind == "in-ear") "In-ear" else "Over-ear", style = MaterialTheme.typography.bodySmall, color = Mono.Faint)
            }
            if (s.headphone == e) Icon(Icons.Rounded.Check, null, tint = Mono.Text)
        }
    }
}
