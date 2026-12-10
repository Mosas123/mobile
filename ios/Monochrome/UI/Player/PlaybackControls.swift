import SwiftUI

struct PlaybackQuickControls: View {
    @Environment(PlayerEngine.self) private var player
    @State private var sleeping = false

    private static let speeds: [Double] = [0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2, 2.5, 3, 4]

    var body: some View {
        @Bindable var settings = player.audio.settings
        let sleep = player.audio.sleep
        HStack(spacing: 4) {
            Menu {
                Picker("Speed", selection: Binding(get: { settings.speed }, set: { settings.speed = $0 })) {
                    ForEach(Self.speeds + (Self.speeds.contains(settings.speed) ? [] : [settings.speed]), id: \.self) { s in
                        Text(PlaybackSettings.speedLabel(s)).tag(s)
                    }
                }
                Toggle("Preserve pitch", isOn: $settings.preservePitch)
            } label: {
                ZStack(alignment: .bottom) {
                    Text(settings.speedLabel)
                        .font(.system(size: 15, weight: .semibold).monospacedDigit())
                        .foregroundStyle(settings.speed != 1 ? .white : .white.opacity(0.55))
                        .frame(minWidth: 48, minHeight: 48)
                    Circle().fill(.white).frame(width: 4, height: 4).padding(.bottom, 2).opacity(settings.speed != 1 ? 1 : 0)
                }
            }
            .accessibilityLabel("Playback speed")
            Button { sleeping = true } label: {
                ZStack(alignment: .bottom) {
                    HStack(spacing: 5) {
                        Image(systemName: sleep.active ? "moon.zzz.fill" : "moon.zzz").font(.system(size: 19, weight: .medium))
                        if let label = sleep.label {
                            Text(label).font(.system(size: 13, weight: .semibold).monospacedDigit())
                        }
                    }
                    .foregroundStyle(sleep.active ? .white : .white.opacity(0.55))
                    .frame(minWidth: 48, minHeight: 48)
                    Circle().fill(.white).frame(width: 4, height: 4).padding(.bottom, 2).opacity(sleep.active ? 1 : 0)
                }
            }
            .buttonStyle(PressStyle(scale: 0.9))
            .accessibilityLabel("Sleep timer")
        }
        .sheet(isPresented: $sleeping) { SleepTimerSheet() }
    }
}

struct SleepTimerSheet: View {
    @Environment(PlayerEngine.self) private var player
    @Environment(Router.self) private var router
    @Environment(\.dismiss) private var dismiss
    @State private var custom = ""
    @FocusState private var focused: Bool

    var body: some View {
        let sleep = player.audio.sleep
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Sleep timer").mono(.titleMedium).foregroundStyle(Mono.text)
                Text(sleep.status.map { sleep.atTrackEnd ? $0 : "\($0) remaining" } ?? "Off").mono(.bodyMedium).foregroundStyle(Mono.muted)
            }
            .padding(20)
            .padding(.top, 8)
            Divider().overlay(Mono.line)
            Color.clear.frame(height: 6)
            ForEach(SleepTimer.presets, id: \.0) { m, label in
                SheetAction(icon: "timer", label: label) { set(m) }
            }
            SheetAction(icon: "music.note", label: "End of current track") {
                sleep.setTrackEnd()
                done("Playback will stop after this track")
            }
            HStack(spacing: 18) {
                Image(systemName: "pencil").font(.system(size: 19)).foregroundStyle(Mono.muted).frame(width: 24)
                TextField("", text: $custom, prompt: Text("Custom minutes").foregroundStyle(Mono.faint))
                    .keyboardType(.numberPad)
                    .focused($focused)
                    .mono(.bodyLarge)
                    .foregroundStyle(Mono.text)
                Button("Set") { if let m = minutes { set(m) } }
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(minutes == nil ? Mono.faint : Mono.text)
                    .disabled(minutes == nil)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 14)
            if sleep.active {
                Divider().overlay(Mono.line).padding(.vertical, 6)
                if !sleep.atTrackEnd {
                    SheetAction(icon: "plus.circle", label: "+15 min") {
                        sleep.extend(minutes: 15)
                        done(nil)
                    }
                }
                SheetAction(icon: "xmark.circle", label: "Turn off", tint: Mono.error) {
                    sleep.cancel()
                    done("Sleep timer turned off")
                }
            }
            Color.clear.frame(height: 8)
        }
        .sizedSheet()
    }

    private var minutes: Int? {
        Int(custom.trimmingCharacters(in: .whitespaces)).flatMap { (1...720).contains($0) ? $0 : nil }
    }

    private func set(_ m: Int) {
        player.audio.sleep.set(minutes: m)
        done("Sleep timer set for \(SleepTimer.minutesLabel(m))")
    }

    private func done(_ toast: String?) {
        focused = false
        if let toast { router.showToast(toast) }
        dismiss()
    }
}
