import MonochromeCore
import SwiftUI

private struct FxTitle: View {
    let title: String

    var body: some View {
        Text(title.uppercased())
            .mono(.labelSmall)
            .tracking(0.8)
            .foregroundStyle(Mono.muted)
            .padding(.horizontal, 20)
            .padding(.top, 24)
            .padding(.bottom, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct FxDivider: View {
    var body: some View {
        Rectangle().fill(Mono.line).frame(height: 1).padding(.top, 12)
    }
}

private struct FxToggleRow: View {
    let title: String
    let subtitle: String
    let isOn: Bool
    let set: (Bool) -> Void

    var body: some View {
        Button { set(!isOn) } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).mono(.titleMedium).foregroundStyle(Mono.text)
                    Text(subtitle).mono(.bodyMedium).foregroundStyle(Mono.muted).fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Toggle("", isOn: Binding(get: { isOn }, set: set)).labelsHidden().toggleStyle(MonoToggleStyle())
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 10)
            .contentShape(Rectangle())
        }
        .buttonStyle(RowPressStyle())
    }
}

private struct FxSlider: View {
    let title: String
    let value: Double
    let range: ClosedRange<Double>
    var step: Double = 0.1
    let label: String
    let set: (Double) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(title).mono(.titleSmall).foregroundStyle(Mono.text)
                Spacer()
                Text(label).mono(.labelMedium).monospacedDigit().foregroundStyle(Mono.muted)
            }
            Slider(value: Binding(get: { value }, set: set), in: range, step: step).tint(Mono.text)
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 6)
    }
}

private struct FxMenu<T: Hashable>: View {
    let title: String
    let options: [(T, String)]
    let selected: T
    let set: (T) -> Void

    var body: some View {
        Menu {
            ForEach(options, id: \.0) { o in
                Button { set(o.0) } label: {
                    if o.0 == selected { Label(o.1, systemImage: "checkmark") } else { Text(o.1) }
                }
            }
        } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text(title.uppercased()).mono(.labelSmall).foregroundStyle(Mono.faint)
                HStack(spacing: 4) {
                    Text(options.first { $0.0 == selected }?.1 ?? "").mono(.labelLarge).foregroundStyle(Mono.text).lineLimit(1)
                    Image(systemName: "chevron.up.chevron.down").font(.system(size: 10, weight: .semibold)).foregroundStyle(Mono.muted)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Mono.raised, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
    }
}

private struct FxChip: View {
    let title: String
    let on: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .mono(.labelLarge)
                .foregroundStyle(on ? Color.black : Mono.text)
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(on ? Mono.text : Mono.elevated, in: Capsule())
        }
        .buttonStyle(PressStyle())
    }
}

private func formatHz(_ f: Double) -> String {
    f >= 1000 ? String(format: f >= 10000 ? "%.0fk" : "%.1fk", f / 1000).replacingOccurrences(of: ".0k", with: "k") : String(format: "%.0f", f)
}

private func formatDb(_ v: Double) -> String {
    String(format: "%@%.1f dB", v > 0 ? "+" : "", v)
}

private struct EqGraph: View {
    let eq: [FreqPoint]
    var measurement: [FreqPoint] = []
    var target: [FreqPoint] = []
    var corrected: [FreqPoint] = []
    var enabled = true

    var body: some View {
        Canvas { ctx, size in
            let all = eq + measurement + target + corrected
            let peak = max(12, (all.map { abs($0.gain) }.max() ?? 0).rounded(.up))
            let range = min(peak, 36)
            let x: (Double) -> CGFloat = { CGFloat(log10($0 / 20) / 3) * size.width }
            let y: (Double) -> CGFloat = { CGFloat(0.5 - max(-range, min(range, $0)) / (2 * range)) * size.height }
            var grid = Path()
            for f in [50.0, 100, 200, 500, 1000, 2000, 5000, 10000] {
                grid.move(to: CGPoint(x: x(f), y: 0))
                grid.addLine(to: CGPoint(x: x(f), y: size.height))
            }
            for d in stride(from: -range, through: range, by: range / 2) where d != 0 {
                grid.move(to: CGPoint(x: 0, y: y(d)))
                grid.addLine(to: CGPoint(x: size.width, y: y(d)))
            }
            ctx.stroke(grid, with: .color(Mono.line), lineWidth: 1)
            var zero = Path()
            zero.move(to: CGPoint(x: 0, y: y(0)))
            zero.addLine(to: CGPoint(x: size.width, y: y(0)))
            ctx.stroke(zero, with: .color(Mono.faint), lineWidth: 1)
            for (f, t) in [(100.0, "100"), (1000, "1k"), (10000, "10k")] {
                ctx.draw(Text(t).font(.system(size: 9, weight: .medium)).foregroundStyle(Mono.faint), at: CGPoint(x: x(f) + 3, y: size.height - 6), anchor: .leading)
            }
            ctx.draw(Text("+\(Int(range))").font(.system(size: 9, weight: .medium)).foregroundStyle(Mono.faint), at: CGPoint(x: 4, y: 7), anchor: .leading)
            ctx.draw(Text("-\(Int(range))").font(.system(size: 9, weight: .medium)).foregroundStyle(Mono.faint), at: CGPoint(x: 4, y: size.height - 18), anchor: .leading)
            func line(_ pts: [FreqPoint]) -> Path {
                var p = Path()
                for (i, pt) in pts.enumerated() {
                    let c = CGPoint(x: x(pt.freq), y: y(pt.gain))
                    if i == 0 { p.move(to: c) } else { p.addLine(to: c) }
                }
                return p
            }
            if !target.isEmpty { ctx.stroke(line(target), with: .color(Mono.muted), style: StrokeStyle(lineWidth: 1.2, dash: [4, 3])) }
            if !measurement.isEmpty { ctx.stroke(line(measurement), with: .color(Mono.faint), lineWidth: 1.2) }
            if !corrected.isEmpty { ctx.stroke(line(corrected), with: .color(Mono.defaultAccent.opacity(0.8)), lineWidth: 1.4) }
            ctx.stroke(line(eq), with: .color(enabled ? Mono.text : Mono.faint), lineWidth: 2)
        }
        .frame(height: 180)
        .background(Mono.surface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

private struct BandEditor: View {
    let index: Int
    let band: EqBand
    let set: (EqBand) -> Void
    let remove: (() -> Void)?
    @State private var open = false

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 10) {
                Button { open.toggle() } label: {
                    VStack(alignment: .leading, spacing: 1) {
                        Text("\(formatHz(band.freq)) Hz").mono(.titleSmall).monospacedDigit().foregroundStyle(band.enabled ? Mono.text : Mono.faint)
                        Text("\(kindLabel(band.kind)) · Q \(String(format: "%.2f", band.q))").mono(.bodySmall).foregroundStyle(Mono.faint)
                    }
                    .frame(width: 78, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                Slider(value: Binding(get: { band.gain }, set: { var b = band; b.gain = ($0 * 10).rounded() / 10; set(b) }), in: -30...30).tint(Mono.text)
                Text(String(format: "%+.1f", band.gain)).mono(.labelMedium).monospacedDigit().foregroundStyle(Mono.muted).frame(width: 40, alignment: .trailing)
            }
            if open {
                VStack(spacing: 8) {
                    HStack(spacing: 6) {
                        ForEach([FilterKind.peaking, .lowshelf, .highshelf], id: \.self) { k in
                            FxChip(title: kindName(k), on: band.kind == k) { var b = band; b.kind = k; set(b) }
                        }
                        Spacer()
                    }
                    HStack {
                        Text("Frequency").mono(.bodySmall).foregroundStyle(Mono.muted).frame(width: 70, alignment: .leading)
                        Slider(value: Binding(get: { log10(band.freq) }, set: { var b = band; b.freq = pow(10, $0).rounded(); set(b) }), in: log10(20)...log10(20000)).tint(Mono.text)
                    }
                    HStack {
                        Text("Q").mono(.bodySmall).foregroundStyle(Mono.muted).frame(width: 70, alignment: .leading)
                        Slider(value: Binding(get: { band.q }, set: { var b = band; b.q = ($0 * 100).rounded() / 100; set(b) }), in: 0.1...10).tint(Mono.text)
                    }
                    HStack {
                        Button(band.enabled ? "Disable band" : "Enable band") { var b = band; b.enabled.toggle(); set(b) }
                            .font(.system(size: 14, weight: .semibold)).foregroundStyle(Mono.text)
                        Spacer()
                        if let remove {
                            Button("Remove", action: remove).font(.system(size: 14, weight: .semibold)).foregroundStyle(Mono.error)
                        }
                    }
                }
                .padding(.top, 6)
                .padding(.bottom, 4)
            }
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 4)
    }

    private func kindLabel(_ k: FilterKind) -> String {
        switch k {
        case .peaking: "PK"
        case .lowshelf: "LS"
        case .highshelf: "HS"
        }
    }

    private func kindName(_ k: FilterKind) -> String {
        switch k {
        case .peaking: "Peaking"
        case .lowshelf: "Low shelf"
        case .highshelf: "High shelf"
        }
    }
}

struct AudioEffectsScreen: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(Router.self) private var router
    private let fx = AudioEffects.shared
    @State private var query = ""
    @State private var kind = "all"
    @State private var results: [HeadphoneEntry] = []
    @State private var status: String?
    @State private var busy = false
    @State private var naming = false
    @State private var profileName = ""

    var body: some View {
        let s = fx.settings
        let eq = fx.engine.response(bands: s.bands, points: AudioEffects.points)
        let hasMeasurement = s.headphone != nil && !fx.curves.measurement.isEmpty
        let corrected = hasMeasurement ? zip(fx.curves.measurement, eq).map { FreqPoint(freq: $0.freq, gain: $0.gain + (s.eqEnabled ? $1.gain : 0)) } : []
        ScrollView {
            VStack(spacing: 0) {
                HStack(spacing: 4) {
                    IconButton(icon: "chevron.left", size: 18, frame: 44) { dismiss() }
                    Text("Audio effects").mono(.titleLarge).foregroundStyle(Mono.text)
                    Spacer()
                }
                .padding(.horizontal, 4)
                .padding(.vertical, 4)
                FxTitle(title: "Equalizer")
                FxToggleRow(title: "Equalizer", subtitle: "Graphic and parametric EQ with presets and AutoEQ", isOn: s.eqEnabled) { v in fx.edit { $0.eqEnabled = v } }
                EqGraph(eq: eq, measurement: hasMeasurement ? fx.curves.measurement : [], target: hasMeasurement ? fx.curves.target : [], corrected: corrected, enabled: s.eqEnabled)
                    .padding(.horizontal, 20)
                    .padding(.vertical, 8)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(fx.presets, id: \.id) { p in
                            FxChip(title: p.name, on: s.preset == p.id) { fx.perform { $0.applyPreset(id: p.id) } }
                        }
                    }
                    .padding(.horizontal, 20)
                }
                .padding(.vertical, 6)
                FxToggleRow(title: "Auto preamp", subtitle: "Lower the volume to leave headroom for boosts", isOn: s.autoPreamp) { v in fx.edit { $0.autoPreamp = v } }
                FxSlider(title: "Preamp", value: s.preamp, range: -20...20, label: formatDb(s.preamp)) { v in fx.edit { $0.preamp = (v * 10).rounded() / 10; $0.autoPreamp = false } }
                HStack(spacing: 12) {
                    Text("Bands").mono(.titleMedium).foregroundStyle(Mono.text)
                    Spacer()
                    IconButton(icon: "minus", size: 14, frame: 36) { fx.perform { $0.setBandCount(count: UInt32(max(3, s.bands.count - 1))) } }
                    Text("\(s.bands.count)").mono(.titleSmall).monospacedDigit().foregroundStyle(Mono.text).frame(minWidth: 24)
                    IconButton(icon: "plus", size: 14, frame: 36) { fx.perform { $0.setBandCount(count: UInt32(min(32, s.bands.count + 1))) } }
                }
                .padding(.horizontal, 20)
                .padding(.top, 8)
                ForEach(Array(s.bands.enumerated()), id: \.offset) { i, b in
                    BandEditor(index: i, band: b, set: { nb in fx.edit { if i < $0.bands.count { $0.bands[i] = nb; $0.preset = nil } } },
                               remove: s.bands.count > 3 ? { fx.edit { if i < $0.bands.count { $0.bands.remove(at: i); $0.preset = nil } } } : nil)
                }
                HStack {
                    if s.bands.count < 32 {
                        Button("Add band") {
                            fx.edit { $0.bands.append(EqBand(freq: 1000, gain: 0, q: 1, kind: .peaking, enabled: true)); $0.bands.sort { $0.freq < $1.freq }; $0.preset = nil }
                        }
                        .font(.system(size: 14, weight: .semibold)).foregroundStyle(Mono.text)
                    }
                    Spacer()
                    Button("Reset") { fx.perform { $0.reset() } }.font(.system(size: 14, weight: .semibold)).foregroundStyle(Mono.muted)
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 10)
                FxDivider()
                FxTitle(title: "Saved profiles")
                ForEach(fx.profiles, id: \.id) { p in
                    HStack {
                        Button { fx.perform { $0.applyProfile(id: p.id) } } label: {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(p.name).mono(.titleMedium).foregroundStyle(s.preset == p.id ? Mono.text : Mono.text.opacity(0.85))
                                Text("\(p.bands.count) bands · \(formatDb(p.preamp)) preamp").mono(.bodySmall).foregroundStyle(Mono.muted)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        IconButton(icon: "trash", size: 15, color: Mono.muted, frame: 40) { fx.setProfiles(fx.engine.deleteProfile(id: p.id)) }
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 4)
                }
                Button("Save current as profile") { profileName = ""; naming = true }
                    .font(.system(size: 14, weight: .semibold)).foregroundStyle(Mono.text)
                    .padding(.horizontal, 20).padding(.vertical, 8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                FxDivider()
                autoEq(s)
                FxDivider()
                FxTitle(title: "Channels")
                FxToggleRow(title: "Mono audio", subtitle: "Combine left and right channels", isOn: s.mono) { v in fx.edit { $0.mono = v } }
                FxDivider()
                FxTitle(title: "Spatial")
                FxToggleRow(title: "Spatial DSP", subtitle: "Crossfeed and stereo width for headphones", isOn: s.spatialEnabled) { v in fx.edit { $0.spatialEnabled = v } }
                if s.spatialEnabled {
                    FxToggleRow(title: "Crossfeed", subtitle: "Simulate speaker presentation on headphones", isOn: s.crossfeedEnabled) { v in fx.edit { $0.crossfeedEnabled = v } }
                    if s.crossfeedEnabled {
                        HStack(spacing: 8) {
                            ForEach([(CrossfeedLevel.low, "Low"), (.medium, "Medium"), (.high, "High")], id: \.0) { l in
                                FxChip(title: l.1, on: s.crossfeedLevel == l.0) { fx.edit { $0.crossfeedLevel = l.0 } }
                            }
                            Spacer()
                        }
                        .padding(.horizontal, 20)
                        .padding(.vertical, 6)
                    }
                    FxToggleRow(title: "Stereo width", subtitle: "Adjust spatial width (0 = mono, 1 = neutral, 2 = wide)", isOn: s.widthEnabled) { v in fx.edit { $0.widthEnabled = v } }
                    if s.widthEnabled {
                        FxSlider(title: "Width amount", value: s.width, range: 0...2, step: 0.05, label: String(format: "%.2f", s.width)) { v in fx.edit { $0.width = v } }
                    }
                }
                Color.clear.frame(height: 24)
            }
        }
        .background(Mono.black)
        .hideNavBar()
        .onDisappear { fx.flush() }
        .task(id: "\(query)|\(kind)") {
            if !query.isEmpty { try? await Task.sleep(for: .milliseconds(300)) }
            guard !Task.isCancelled else { return }
            let list = query.trimmingCharacters(in: .whitespaces).isEmpty && kind == "all"
                ? fx.engine.popularHeadphones()
                : await fx.engine.searchHeadphones(query: query, kind: kind == "all" ? nil : kind, limit: 100)
            if !Task.isCancelled { results = list }
        }
        .alert("Save profile", isPresented: $naming) {
            TextField("Profile name", text: $profileName)
            Button("Cancel", role: .cancel) {}
            Button("Save") {
                fx.flush()
                fx.setProfiles(fx.engine.saveProfile(name: profileName))
                router.showToast("Profile saved")
            }
        }
    }

    @ViewBuilder
    private func autoEq(_ s: DspSettings) -> some View {
        FxTitle(title: "AutoEQ")
        Text("Correct your headphones' frequency response to a target curve using AutoEq measurements.")
            .mono(.bodyMedium).foregroundStyle(Mono.muted)
            .padding(.horizontal, 20).padding(.bottom, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
        if let h = s.headphone {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(h.name).mono(.titleSmall).foregroundStyle(Mono.text)
                    Text(status ?? (h.kind == "in-ear" ? "In-ear" : "Over-ear")).mono(.bodySmall).foregroundStyle(Mono.muted)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Button("Re-apply") { run(h) }.font(.system(size: 14, weight: .semibold)).foregroundStyle(Mono.text).disabled(busy)
            }
            .padding(.horizontal, 20).padding(.bottom, 8)
        } else if let status {
            Text(status).mono(.bodySmall).foregroundStyle(Mono.muted).padding(.horizontal, 20).frame(maxWidth: .infinity, alignment: .leading)
        }
        LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
            FxMenu(title: "Target", options: fx.targets.map { ($0.id, $0.label) }, selected: s.autoeqTarget) { v in fx.edit { $0.autoeqTarget = v } }
            FxMenu(title: "Filter bands", options: [5, 10, 15, 20, 32].map { (UInt32($0), "\($0)") }, selected: s.autoeqBands) { v in fx.edit { $0.autoeqBands = v } }
            FxMenu(title: "Max Hz", options: [6000, 8000, 10000, 16000, 20000, 22000].map { (UInt32($0), "\($0 / 1000)k") }, selected: s.autoeqMaxFreq) { v in fx.edit { $0.autoeqMaxFreq = v } }
            FxMenu(title: "Sample rate", options: [(UInt32(44100), "44.1k"), (48000, "48k"), (96000, "96k")], selected: s.autoeqSampleRate) { v in fx.edit { $0.autoeqSampleRate = v } }
        }
        .padding(.horizontal, 20)
        .onChange(of: "\(s.autoeqTarget)|\(s.autoeqBands)|\(s.autoeqMaxFreq)|\(s.autoeqSampleRate)") { fx.flush() }
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").foregroundStyle(Mono.faint)
            TextField("", text: $query, prompt: Text("Search headphone model").foregroundStyle(Mono.faint))
                .font(.system(size: 16)).foregroundStyle(Mono.text).tint(Mono.text)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
        }
        .padding(.horizontal, 14)
        .frame(height: 46)
        .background(Mono.elevated, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .padding(.horizontal, 20)
        .padding(.top, 12)
        HStack(spacing: 8) {
            ForEach([("all", "All"), ("over-ear", "Over-ear"), ("in-ear", "In-ear")], id: \.0) { k in
                FxChip(title: k.1, on: kind == k.0) { kind = k.0 }
            }
            Spacer()
            if busy { ProgressView().tint(Mono.muted) }
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 8)
        if query.isEmpty && kind == "all" {
            Text("POPULAR").mono(.labelSmall).foregroundStyle(Mono.faint).padding(.horizontal, 20).frame(maxWidth: .infinity, alignment: .leading)
        }
        ForEach(results.prefix(30), id: \.self) { e in
            Button { run(e) } label: {
                HStack {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(e.name).mono(.bodyLarge).foregroundStyle(Mono.text).lineLimit(1)
                        Text(e.kind == "in-ear" ? "In-ear" : "Over-ear").mono(.bodySmall).foregroundStyle(Mono.faint)
                    }
                    Spacer()
                    if s.headphone == e { Image(systemName: "checkmark").foregroundStyle(Mono.text) }
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 7)
                .contentShape(Rectangle())
            }
            .buttonStyle(RowPressStyle())
            .disabled(busy)
        }
    }

    private func run(_ entry: HeadphoneEntry) {
        busy = true
        status = "Loading \(entry.name)…"
        Task {
            fx.flush()
            do {
                let r = try await fx.engine.applyAutoeq(entry: entry)
                fx.apply(r.settings)
                status = r.applied > 0 ? "Applied \(r.applied) bands for \(entry.name)" : "No correction needed"
            } catch {
                status = "Couldn't load measurements for \(entry.name)"
            }
            busy = false
        }
    }
}
