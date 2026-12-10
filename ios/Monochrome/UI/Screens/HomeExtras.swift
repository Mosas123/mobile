import SwiftUI

struct EditorsPicks: View {
    @Environment(AppModel.self) private var model
    @Environment(Router.self) private var router
    @AppStorage(HomePrefs.shuffle) private var shuffle = true
    @State private var picks: [EditorPick]?
    @State private var failed = false
    @State private var opening: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ShelfHeader(title: "Editor's picks")
            if let picks {
                if picks.isEmpty {
                    note("No editor's picks available.")
                } else {
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 14), GridItem(.flexible(), spacing: 14)], alignment: .leading, spacing: 20) {
                        ForEach(picks) { p in
                            Button { open(p) } label: { PickCard(pick: p, busy: opening == p.kind + p.id) }
                                .buttonStyle(PressStyle())
                        }
                    }
                    .padding(.horizontal, 20)
                }
            } else if failed {
                note("Failed to load editor's picks.")
            } else {
                LoadingState()
            }
        }
        .task(id: shuffle) {
            guard let pages = model.pages else { failed = true; return }
            do {
                let all = try await pages.editorsPicks()
                picks = shuffle ? all.shuffled() : all
            } catch {
                failed = picks == nil
            }
        }
    }

    private func note(_ text: String) -> some View {
        Text(text)
            .mono(.bodyMedium)
            .foregroundStyle(Mono.muted)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 20)
            .padding(.vertical, 12)
    }

    private func open(_ p: EditorPick) {
        if p.kind == "playlist" { router.open(.playlist(p.id)); return }
        guard opening == nil, let pages = model.pages else { return }
        opening = p.kind + p.id
        Task {
            let id = await pages.resolvePick(p)
            opening = nil
            guard let id else { router.showToast("Couldn't find this in the catalog"); return }
            router.open(p.kind == "artist" ? .artist(id) : .album(id))
        }
    }
}

private struct PickCard: View {
    let pick: EditorPick
    let busy: Bool

    var body: some View {
        let circle = pick.kind == "artist"
        VStack(alignment: circle ? .center : .leading, spacing: 0) {
            Color.clear
                .aspectRatio(1, contentMode: .fit)
                .overlay(Artwork(url: pick.artwork, radius: 6, circle: circle, pixels: 480))
                .overlay { if busy { ProgressView().tint(.white) } }
            Text(pick.title)
                .mono(.titleSmall)
                .foregroundStyle(Mono.text)
                .lineLimit(circle ? 1 : 2)
                .multilineTextAlignment(circle ? .center : .leading)
                .frame(maxWidth: .infinity, alignment: circle ? .center : .leading)
                .padding(.top, 10)
            Text([pick.subtitle, pick.year].compactMap { $0?.nilIfEmpty }.joined(separator: " · "))
                .mono(.bodySmall)
                .foregroundStyle(Mono.muted)
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: circle ? .center : .leading)
                .padding(.top, 2)
        }
        .contentShape(Rectangle())
    }
}

struct GenreScreen: View {
    let id: String
    let name: String
    @Environment(HomeFeedStore.self) private var feed
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let data = feed.explore[id] ?? ExploreShelves()
        let empty = !data.newAlbums.loading && !data.tracks.loading && !data.albums.loading
            && data.newAlbums.items.isEmpty && data.tracks.items.isEmpty && data.albums.items.isEmpty
            && data.newAlbums.at != .distantPast
        let failed = data.newAlbums.failed && data.tracks.failed && data.albums.failed
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 4) {
                    IconButton(icon: "chevron.left", size: 18, frame: 44, glass: true) { dismiss() }
                    Text(name).mono(.titleLarge).foregroundStyle(Mono.text).lineLimit(1)
                    Spacer()
                }
                .padding(.horizontal, 4)
                .padding(.vertical, 4)
                if failed {
                    MessageState(icon: "exclamationmark.triangle", title: "Failed to load genre content.", action: "Retry") { feed.ensureExplore(id, force: true) }
                } else if empty {
                    MessageState(icon: "music.note", title: "No content available for this genre.")
                } else {
                    ShelfHeader(title: "New & Noteworthy")
                    AlbumsShelf(shelf: data.newAlbums, empty: "No new releases found.", failed: "Failed to load new releases.")
                    ShelfHeader(title: "Trending Tracks")
                    SongsShelf(shelf: data.tracks, empty: "No trending tracks found.", failed: "Failed to load trending tracks.", from: name)
                    ShelfHeader(title: "Trending Albums")
                    AlbumsShelf(shelf: data.albums, empty: "No trending albums found.", failed: "Failed to load trending albums.")
                }
                Color.clear.frame(height: 24)
            }
        }
        .scrollIndicators(.hidden)
        .background(Mono.black)
        .hideNavBar()
        .task(id: id) { feed.ensureExplore(id) }
    }
}
