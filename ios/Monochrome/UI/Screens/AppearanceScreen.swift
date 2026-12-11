import SwiftUI

struct AppearanceScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(PlayerEngine.self) private var player
    @Environment(\.dismiss) private var dismiss
    private let columns = [GridItem(.adaptive(minimum: 96), spacing: 12)]

    var body: some View {
        @Bindable var appearance = Appearance.shared
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                title("Theme")
                LazyVGrid(columns: columns, spacing: 14) {
                    ForEach(appearance.themes) { t in
                        ThemeTile(theme: t, selected: appearance.theme == t.id) {
                            withAnimation(.easeInOut(duration: 0.25)) { appearance.theme = t.id }
                            refreshAccent()
                        }
                    }
                }
                .padding(.horizontal, 20)
                divider()
                title("Colors")
                row("Dynamic colors", "Tint the player and pages with colors from the artwork", isOn: Binding(get: { appearance.dynamicColors }, set: { appearance.dynamicColors = $0; refreshAccent() }))
                accentPicker(appearance)
                divider()
                title("Text size")
                VStack(alignment: .leading, spacing: 12) {
                    HStack {
                        Text("Font size").mono(.titleMedium).foregroundStyle(Mono.text)
                        Spacer()
                        Text("\(Int((appearance.fontScale * 100).rounded()))%").mono(.labelLarge).foregroundStyle(Mono.muted).monospacedDigit()
                    }
                    HStack(spacing: 12) {
                        Text("A").font(.system(size: 13, weight: .semibold)).foregroundStyle(Mono.muted)
                        Slider(value: $appearance.fontScale, in: Appearance.fontScales, step: 0.05)
                            .tint(Mono.text)
                            .accessibilityLabel("Font size")
                        Text("A").font(.system(size: 22, weight: .semibold)).foregroundStyle(Mono.muted)
                    }
                    Text("Songs, albums and playlists will look like this.").mono(.bodyMedium).foregroundStyle(Mono.muted)
                    if appearance.fontScale != 1 {
                        Button("Reset to 100%") { appearance.fontScale = 1 }
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(Mono.text)
                    }
                }
                .padding(.horizontal, 20)
                divider()
                title("Player")
                row("Square album cover", "Show the cover without rounded corners in the full player", isOn: $appearance.squareCover)
                Color.clear.frame(height: 24)
            }
        }
        .background(Mono.black)
        .nativeNav("Appearance")
    }

    private func accentPicker(_ appearance: Appearance) -> some View {
        let custom = appearance.accent.hasPrefix("#")
        return VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Accent color").mono(.titleMedium).foregroundStyle(Mono.text)
                Text(appearance.dynamicColors ? "Used when there's no artwork. Turn off dynamic colors to use it everywhere." : "Used for the player, playing songs and highlights")
                    .mono(.bodyMedium).foregroundStyle(Mono.muted)
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 12) {
                    AccentSwatch(color: appearance.themeAccent, selected: appearance.accent.isEmpty, label: "Theme default", slashed: true) {
                        pick("")
                    }
                    ForEach(appearance.accents) { a in
                        AccentSwatch(color: a.color, selected: appearance.accent == a.id, label: a.name) { pick(a.id) }
                    }
                    ColorPicker("Custom accent color", selection: Binding(get: { Mono.defaultAccent }, set: { pick($0.hexString) }), supportsOpacity: false)
                        .labelsHidden()
                        .frame(width: 34, height: 34)
                        .overlay(Circle().strokeBorder(custom ? Mono.text : .clear, lineWidth: 2).padding(-4))
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 6)
            }
            .padding(.horizontal, -20)
        }
        .padding(.horizontal, 20)
        .padding(.top, 10)
    }

    private func pick(_ value: String) {
        withAnimation(.easeInOut(duration: 0.25)) { Appearance.shared.pickAccent(value) }
        refreshAccent()
    }

    private func refreshAccent() {
        let art = player.currentTrack?.artwork
        Task { await model.updateAccent(for: art) }
    }

    private func title(_ text: String) -> some View {
        Text(text.uppercased())
            .mono(.labelSmall)
            .tracking(0.8)
            .foregroundStyle(Mono.muted)
            .padding(.horizontal, 20)
            .padding(.top, 24)
            .padding(.bottom, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func divider() -> some View {
        Rectangle().fill(Mono.line).frame(height: 1).padding(.top, 20)
    }

    private func row(_ title: String, _ subtitle: String, isOn: Binding<Bool>) -> some View {
        Toggle(isOn: isOn) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).mono(.titleMedium).foregroundStyle(Mono.text)
                Text(subtitle).mono(.bodyMedium).foregroundStyle(Mono.muted)
            }
        }
        .toggleStyle(LabeledMonoToggle())
        .padding(.horizontal, 20)
        .padding(.vertical, 6)
    }
}

private struct AccentSwatch: View {
    let color: Color
    let selected: Bool
    let label: String
    var slashed = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Circle()
                .fill(color)
                .frame(width: 34, height: 34)
                .overlay {
                    if slashed {
                        Rectangle().fill(Mono.black.opacity(0.8)).frame(width: 2, height: 30).rotationEffect(.degrees(45))
                    }
                }
                .clipShape(Circle())
                .overlay(Circle().strokeBorder(Mono.line, lineWidth: 1))
                .padding(4)
                .overlay(Circle().strokeBorder(selected ? Mono.text : .clear, lineWidth: 2))
        }
        .buttonStyle(PressStyle(scale: 0.92))
        .accessibilityLabel(label)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

extension Color {
    var hexString: String {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(self).getRed(&r, green: &g, blue: &b, alpha: &a)
        let c = { (v: CGFloat) in Int((min(max(v, 0), 1) * 255).rounded()) }
        return String(format: "#%02x%02x%02x", c(r), c(g), c(b))
    }
}

private struct ThemeTile: View {
    let theme: ThemeChoice
    let selected: Bool
    let action: () -> Void

    var body: some View {
        let bg = theme.swatch.first ?? .black
        let fg = theme.swatch.count > 1 ? theme.swatch[1] : .white
        let hl = theme.swatch.last ?? fg
        Button(action: action) {
            VStack(spacing: 8) {
                ZStack {
                    if theme.id == "system" {
                        HStack(spacing: 0) {
                            Color.black
                            Color(white: 0.96)
                        }
                    } else {
                        bg
                    }
                    HStack(spacing: 6) {
                        Text("Aa").font(.system(size: 20, weight: .bold)).foregroundStyle(theme.id == "system" ? Color(white: 0.5) : fg)
                        Circle().fill(hl).frame(width: 10, height: 10)
                    }
                }
                .frame(height: 64)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(selected ? Mono.text : Mono.line, lineWidth: selected ? 2 : 1))
                Text(theme.name).mono(.labelMedium).foregroundStyle(selected ? Mono.text : Mono.muted).lineLimit(1)
            }
        }
        .buttonStyle(PressStyle(scale: 0.96))
        .accessibilityLabel(theme.name)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}
