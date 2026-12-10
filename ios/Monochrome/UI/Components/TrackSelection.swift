import SwiftUI

@MainActor
@Observable
final class TrackSelection {
    static let shared = TrackSelection()

    private(set) var scope: String?
    private(set) var tracks: [Track] = []

    var active: Bool { scope != nil }

    func contains(_ track: Track) -> Bool { tracks.contains { $0.id == track.id } }

    func begin(_ scope: String, with track: Track) {
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        withAnimation(.easeOut(duration: 0.2)) {
            self.scope = scope
            tracks = [track]
        }
    }

    func toggle(_ track: Track) {
        if let i = tracks.firstIndex(where: { $0.id == track.id }) {
            tracks.remove(at: i)
            if tracks.isEmpty { clear() }
        } else {
            tracks.append(track)
        }
    }

    func clear() {
        withAnimation(.easeOut(duration: 0.2)) {
            scope = nil
            tracks = []
        }
    }

    func end(_ scope: String) {
        if self.scope == scope { clear() }
    }
}

extension View {
    func trackSelectable(_ scope: String) -> some View {
        environment(\.selectionScope, scope)
            .onDisappear { TrackSelection.shared.end(scope) }
    }
}

struct SelectionMark: View {
    let on: Bool

    var body: some View {
        Image(systemName: on ? "checkmark.circle.fill" : "circle")
            .font(.system(size: 22))
            .foregroundStyle(on ? Mono.text : Mono.muted)
            .frame(width: 44, height: 44)
    }
}

struct SelectionBar: View {
    @Environment(PlayerEngine.self) private var player
    @Environment(LibraryStore.self) private var library
    @Environment(DownloadStore.self) private var downloads
    @Environment(Router.self) private var router
    private var selection: TrackSelection { .shared }

    var body: some View {
        if selection.active {
            let tracks = selection.tracks
            VStack(spacing: 8) {
                HStack {
                    Text("\(tracks.count) selected").mono(.titleMedium).foregroundStyle(Mono.text)
                    Spacer()
                    Button("Clear") { selection.clear() }
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(Mono.muted)
                }
                HStack(spacing: 0) {
                    item("play.fill", "Play") {
                        player.play(tracks)
                    }
                    item("text.badge.plus", "Add to queue") {
                        tracks.forEach(player.addToQueue)
                        router.showToast("Added \(plural(tracks.count, "track")) to queue")
                    }
                    item("plus.circle", "Add to playlist") {
                        router.addToPlaylist = tracks
                    }
                    item("arrow.down.circle", "Download") {
                        downloads.download(tracks)
                        router.showToast("Downloading \(plural(tracks.count, "track"))")
                    }
                    item(allLiked(tracks) ? "heart.fill" : "heart", allLiked(tracks) ? "Unlike" : "Like") {
                        let unlike = allLiked(tracks)
                        for t in tracks where library.isLiked(t.id) == unlike { library.toggleLike(t) }
                        router.showToast(unlike ? "Removed from Liked Songs" : "Added to Liked Songs")
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .background(RoundedRectangle(cornerRadius: 16).fill(Mono.raised))
            .padding(.horizontal, 8)
            .padding(.bottom, 6)
            .transition(.move(edge: .bottom).combined(with: .opacity))
            .onChange(of: router.tab) { selection.clear() }
        }
    }

    private func allLiked(_ tracks: [Track]) -> Bool {
        !tracks.isEmpty && tracks.allSatisfy { library.isLiked($0.id) }
    }

    private func item(_ icon: String, _ label: String, action: @escaping () -> Void) -> some View {
        Button {
            action()
            selection.clear()
        } label: {
            VStack(spacing: 4) {
                Image(systemName: icon).font(.system(size: 18)).foregroundStyle(Mono.text)
                Text(label).mono(.labelSmall).foregroundStyle(Mono.muted).lineLimit(1).minimumScaleFactor(0.8)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 4)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}
