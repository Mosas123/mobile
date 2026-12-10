import SwiftUI

private struct SectionTitle: View {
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

private struct OptionRow<Trailing: View>: View {
    let title: String
    let subtitle: String
    var dimmed = false
    @ViewBuilder var trailing: Trailing

    var body: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).mono(.titleMedium).foregroundStyle(Mono.text)
                Text(subtitle).mono(.bodyMedium).foregroundStyle(Mono.muted).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            trailing
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 10)
        .opacity(dimmed ? 0.4 : 1)
    }
}

private struct MenuLabel: View {
    let text: String

    var body: some View {
        HStack(spacing: 4) {
            Text(text).mono(.labelLarge)
            Image(systemName: "chevron.up.chevron.down").font(.system(size: 11, weight: .semibold))
        }
        .foregroundStyle(Mono.text)
        .padding(.horizontal, 12)
        .frame(height: 32)
        .background(Capsule().fill(Mono.elevated))
    }
}

struct PlaybackSettingsScreen: View {
    @Environment(PlayerEngine.self) private var player
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        @Bindable var s = player.audio.settings
        ScrollView {
            VStack(spacing: 0) {
                HStack(spacing: 4) {
                    IconButton(icon: "chevron.left", size: 18, frame: 44) { dismiss() }
                    Text("Playback").mono(.titleLarge).foregroundStyle(Mono.text)
                    Spacer()
                }
                .padding(.horizontal, 4)
                .padding(.vertical, 4)
                SectionTitle(title: "Speed")
                OptionRow(title: "Playback Speed", subtitle: "Currently \(s.speedLabel)") {
                    if s.speed != 1 {
                        Button("Reset") { s.speed = 1 }
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(Mono.text)
                    }
                }
                HStack(spacing: 12) {
                    Text("0.25x").mono(.bodySmall).foregroundStyle(Mono.faint)
                    Slider(value: Binding(get: { s.speed }, set: { s.speed = ($0 * 100).rounded() / 100 }), in: PlaybackSettings.speedRange)
                        .tint(.white)
                    Text("4x").mono(.bodySmall).foregroundStyle(Mono.faint)
                }
                .padding(.horizontal, 20)
                .padding(.bottom, 6)
                OptionRow(title: "Preserve Pitch", subtitle: "Keep the original pitch when changing speed") {
                    Toggle("", isOn: $s.preservePitch).labelsHidden().toggleStyle(MonoToggleStyle())
                }
                divider
                SectionTitle(title: "Transitions")
                OptionRow(title: "Gapless Playback", subtitle: "Start the next track with no silence in between") {
                    Toggle("", isOn: $s.gapless).labelsHidden().toggleStyle(MonoToggleStyle())
                }
                OptionRow(title: "Crossfade", subtitle: "Overlap the end and start of tracks") {
                    Toggle("", isOn: $s.crossfade).labelsHidden().toggleStyle(MonoToggleStyle())
                }
                OptionRow(title: "Crossfade Duration", subtitle: "How long tracks overlap", dimmed: !s.crossfade) {
                    Menu {
                        Picker("Crossfade Duration", selection: $s.crossfadeSeconds) {
                            ForEach(PlaybackSettings.crossfadeOptions, id: \.self) { Text(seconds($0)).tag($0) }
                        }
                    } label: {
                        MenuLabel(text: seconds(s.crossfadeSeconds))
                    }
                    .disabled(!s.crossfade)
                }
                divider
                SectionTitle(title: "Volume")
                OptionRow(title: "ReplayGain Mode", subtitle: "Normalize volume across tracks") {
                    Menu {
                        Picker("ReplayGain Mode", selection: $s.replayGain) {
                            ForEach(ReplayGainMode.allCases, id: \.self) { Text($0.label).tag($0) }
                        }
                    } label: {
                        MenuLabel(text: s.replayGain.label)
                    }
                }
                OptionRow(title: "ReplayGain Pre-Amp", subtitle: "Extra gain in dB", dimmed: s.replayGain == .off) {
                    HStack(spacing: 2) {
                        IconButton(icon: "minus", size: 14, frame: 34) { s.preamp = max(-15, s.preamp - 0.5) }
                        Text(String(format: "%+.1f dB", s.preamp))
                            .font(.system(size: 14, weight: .semibold).monospacedDigit())
                            .foregroundStyle(Mono.text)
                            .frame(minWidth: 64)
                        IconButton(icon: "plus", size: 14, frame: 34) { s.preamp = min(15, s.preamp + 0.5) }
                    }
                    .disabled(s.replayGain == .off)
                }
                Text("ReplayGain is applied when the stream provides loudness data.")
                    .mono(.bodySmall).foregroundStyle(Mono.faint)
                    .padding(.horizontal, 20).padding(.vertical, 4)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Color.clear.frame(height: 24)
            }
        }
        .background(Mono.black)
        .hideNavBar()
    }

    private var divider: some View {
        Rectangle().fill(Mono.line).frame(height: 1).padding(.top, 12)
    }

    private func seconds(_ n: Int) -> String { n == 1 ? "1 second" : "\(n) seconds" }
}
