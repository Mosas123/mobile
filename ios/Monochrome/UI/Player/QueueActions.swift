import SwiftUI

struct QueueActions: View {
    @Environment(PlayerEngine.self) private var player
    @Environment(LibraryStore.self) private var library
    @Environment(DownloadStore.self) private var downloads
    @Environment(Router.self) private var router

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                chip("plus.circle", "Add to playlist") { router.addToPlaylist = player.queueTracks }
                chip("heart", "Like all", action: likeAll)
                chip("arrow.down.circle", "Download", action: download)
                chip("xmark.circle", "Clear") {
                    withAnimation { player.clearAll() }
                    router.showToast("Queue cleared")
                }
            }
            .padding(.horizontal, 24)
            .padding(.top, 12)
            .padding(.bottom, 4)
        }
        .listRowInsets(EdgeInsets())
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
    }

    private func chip(_ icon: String, _ label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: icon).font(.system(size: 14, weight: .semibold))
                Text(label).mono(.labelLarge)
            }
            .foregroundStyle(.white.opacity(0.9))
            .padding(.horizontal, 14)
            .frame(height: 34)
            .background(Capsule().fill(.white.opacity(0.1)))
        }
        .buttonStyle(PressStyle(scale: 0.94))
    }

    private func likeAll() {
        let missing = player.queueTracks.filter { !library.isLiked($0.id) }
        guard !missing.isEmpty else { return router.showToast("All tracks in queue are already liked") }
        missing.forEach(library.toggleLike)
        router.showToast("Added \(plural(missing.count, "track")) to Liked")
    }

    private func download() {
        let tracks = player.queueTracks.filter { $0.playable && !downloads.isDownloaded($0.id) }
        guard !tracks.isEmpty else { return router.showToast("Queue is already downloaded") }
        downloads.download(tracks)
        router.showToast("Downloading \(plural(tracks.count, "song"))")
    }
}
