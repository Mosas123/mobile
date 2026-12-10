import SwiftUI

struct ProgressRing: View {
    let value: Double
    var color: Color = Mono.text
    var track: Color = Mono.line
    var lineWidth: CGFloat = 2

    var body: some View {
        ZStack {
            Circle().stroke(track, lineWidth: lineWidth)
            Circle()
                .trim(from: 0, to: max(0.02, value))
                .stroke(color, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .animation(.linear(duration: 0.2), value: value)
        }
    }
}

struct DownloadMark: View {
    let trackId: String
    var size: CGFloat = 12
    @Environment(DownloadStore.self) private var downloads
    @Environment(\.accent) private var accent

    var body: some View {
        if let e = downloads.entry(trackId) {
            Group {
                switch e.state {
                case .done:
                    Image(systemName: "arrow.down.circle.fill").font(.system(size: size)).foregroundStyle(accent)
                case .running:
                    ProgressRing(value: downloads.progress[trackId] ?? 0, color: accent, lineWidth: 1.6).frame(width: size - 1, height: size - 1)
                case .queued:
                    Image(systemName: "arrow.down.circle").font(.system(size: size)).foregroundStyle(Mono.faint)
                case .failed:
                    Image(systemName: "exclamationmark.circle").font(.system(size: size)).foregroundStyle(Mono.error)
                }
            }
            .padding(.trailing, 5)
            .accessibilityLabel(label(e.state))
        }
    }

    private func label(_ s: DownloadState) -> String {
        switch s {
        case .done: "Downloaded"
        case .running: "Downloading"
        case .queued: "Waiting to download"
        case .failed: "Download failed"
        }
    }
}

struct DownloadButton: View {
    let tracks: [Track]
    var size: CGFloat = 24
    var frame: CGFloat = 48
    var tint: Color?
    @Environment(DownloadStore.self) private var downloads
    @Environment(Router.self) private var router
    @Environment(\.accent) private var accent
    @State private var confirm = false

    var body: some View {
        let status = downloads.status(tracks)
        let color = tint ?? accent
        if tracks.contains(where: \.playable) {
            Button {
                switch status {
                case .none, .partial:
                    downloads.download(tracks)
                    router.showToast("Downloading \(plural(tracks.filter(\.playable).count, "song"))")
                case .active:
                    downloads.cancelOrRemove(tracks)
                case .done:
                    confirm = true
                }
            } label: {
                ZStack {
                    switch status {
                    case .none:
                        Image(systemName: "arrow.down.circle").font(.system(size: size)).foregroundStyle(Mono.muted)
                    case .partial:
                        Image(systemName: "arrow.down.circle.dotted").font(.system(size: size)).foregroundStyle(Mono.muted)
                    case .active(let f):
                        ProgressRing(value: f, color: color, lineWidth: 2.2).frame(width: size - 2, height: size - 2)
                        RoundedRectangle(cornerRadius: 1.5).fill(color).frame(width: size * 0.3, height: size * 0.3)
                    case .done:
                        Image(systemName: "arrow.down.circle.fill").font(.system(size: size)).foregroundStyle(color)
                    }
                }
                .frame(width: frame, height: frame)
                .contentTransition(.symbolEffect(.replace))
            }
            .buttonStyle(PressStyle(scale: 0.85))
            .accessibilityLabel(accessibility(status))
            .alert("Remove download?", isPresented: $confirm) {
                Button("Cancel", role: .cancel) {}
                Button("Export to Files") { router.export = ExportRequest(ids: tracks.filter { downloads.isDownloaded($0.id) }.map(\.id), folders: true) }
                Button("Remove", role: .destructive) {
                    downloads.remove(tracks.map(\.id))
                    router.showToast("Download removed")
                }
            } message: {
                Text("These songs won't be available offline anymore.")
            }
        }
    }

    private func accessibility(_ s: CollectionDownload) -> String {
        switch s {
        case .none: "Download"
        case .partial(let n, let total): "Download remaining, \(n) of \(total) downloaded"
        case .active(let f): "Downloading, \(Int(f * 100)) percent. Tap to cancel"
        case .done: "Downloaded"
        }
    }
}

struct OfflineBanner: View {
    @Environment(DownloadStore.self) private var downloads

    var body: some View {
        if downloads.offline {
            HStack(spacing: 8) {
                Image(systemName: downloads.offlineMode ? "airplane" : "wifi.slash").font(.system(size: 12, weight: .semibold))
                Text(downloads.offlineMode ? "Offline mode · only downloads play" : "No connection · only downloads play").mono(.labelMedium)
            }
            .foregroundStyle(Mono.text)
            .padding(.horizontal, 12)
            .frame(height: 28)
            .background(Mono.elevated, in: Capsule())
            .transition(.opacity.combined(with: .move(edge: .top)))
        }
    }
}
