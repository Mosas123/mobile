import SwiftUI

struct LikedTracksList: View {
    let tracks: [Track]
    @Environment(PlayerEngine.self) private var player
    @Environment(DownloadStore.self) private var downloads
    @Environment(Router.self) private var router
    @AppStorage("library.likedCards") private var cards = false
    @State private var query = ""

    var body: some View {
        let q = query.trimmingCharacters(in: .whitespaces)
        let shown = q.isEmpty ? tracks : PlaylistIO.filter(tracks, query: q).map { tracks[$0] }
        HStack(spacing: 8) {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass").font(.system(size: 14, weight: .semibold)).foregroundStyle(Mono.muted)
                TextField("", text: $query, prompt: Text("Search liked songs").foregroundStyle(Mono.faint))
                    .font(.system(size: 15))
                    .foregroundStyle(Mono.text)
                    .tint(Mono.text)
                    .autocorrectionDisabled()
                    .textInputAutocapitalization(.never)
                    .submitLabel(.search)
                if !query.isEmpty {
                    Button { query = "" } label: {
                        Image(systemName: "xmark.circle.fill").font(.system(size: 15)).foregroundStyle(Mono.faint)
                    }
                    .accessibilityLabel("Clear search")
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 9)
            .background(Mono.elevated, in: Capsule())
            IconButton(icon: cards ? "list.bullet" : "square.grid.2x2", size: 17, color: Mono.muted, frame: 38) { cards.toggle() }
                .accessibilityLabel(cards ? "List view" : "Card view")
        }
        .padding(.horizontal, 20)
        .padding(.bottom, 4)
        downloadAll
        if shown.isEmpty {
            Text("No matching songs").mono(.bodyMedium).foregroundStyle(Mono.muted).frame(maxWidth: .infinity).padding(.vertical, 32)
        } else if cards {
            AdaptiveCardGrid(minWidth: 150) { width in
                ForEach(Array(shown.enumerated()), id: \.element.id) { i, t in
                    Button { player.play(shown, start: i, from: "Liked Tracks") } label: {
                        MediaCard(artwork: t.artwork, title: t.title, subtitle: t.artistLine, width: width)
                    }
                    .buttonStyle(PressStyle())
                    .simultaneousGesture(LongPressGesture().onEnded { _ in router.trackMenu = t })
                }
            }
        } else {
            ForEach(Array(shown.enumerated()), id: \.element.id) { i, t in
                TrackRow(track: t) { player.play(shown, start: i, from: "Liked Tracks") }
            }
        }
    }

    @ViewBuilder private var downloadAll: some View {
        let status = downloads.status(tracks)
        HStack {
            switch status {
            case .done:
                PillButton(title: "Downloaded", icon: "arrow.down.circle.fill") { router.showToast("All liked songs are downloaded") }
            case .active:
                PillButton(title: "Downloading…", icon: "stop.circle") { downloads.cancelOrRemove(tracks) }
            case .none, .partial:
                PillButton(title: "Download all", icon: "arrow.down.circle") {
                    downloads.download(tracks)
                    router.showToast("Downloading \(plural(tracks.filter(\.playable).count, "song"))")
                }
            }
            Spacer()
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 6)
    }
}
