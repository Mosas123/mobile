import SwiftUI

private enum SearchFilter: String, CaseIterable {
    case all = "All", songs = "Songs", albums = "Albums", artists = "Artists"
}

private enum SearchState {
    case idle, loading, failed(String), ready(SearchResults)
}

struct SearchScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(LibraryStore.self) private var library
    @Environment(Router.self) private var router
    @State private var query = ""
    @State private var filter: SearchFilter = .all
    @State private var state: SearchState = .idle
    @State private var attempt = 0
    @FocusState private var focused: Bool

    private var trimmed: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                Text("Search").mono(.headlineLarge).foregroundStyle(Mono.text)
                    .padding(.leading, 4)
                    .padding(.bottom, 14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(Rectangle())
                    .onTapGesture { focused = false }
                field
                if !trimmed.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(SearchFilter.allCases, id: \.self) { f in
                                Chip(text: f.rawValue, selected: filter == f) { filter = f }
                            }
                        }
                    }
                    .padding(.top, 12)
                    .scrollClipDisabled()
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 16)
            content
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .contentShape(Rectangle())
                .simultaneousGesture(TapGesture().onEnded { focused = false })
        }
        .background(Mono.black)
        .hideNavBar()
        .task(id: "\(trimmed)|\(attempt)") {
            let q = trimmed
            guard !q.isEmpty else {
                state = .idle
                return
            }
            try? await Task.sleep(for: .milliseconds(320))
            guard !Task.isCancelled else { return }
            if case .ready = state {} else { state = .loading }
            do {
                let r = try await model.data.search(q)
                guard !Task.isCancelled else { return }
                state = .ready(r)
            } catch {
                guard !Task.isCancelled else { return }
                state = .failed("Search is unavailable right now")
            }
        }
        .onChange(of: router.searchFocusToken) { _, _ in focused = true }
        .onChange(of: router.tab) { _, t in
            if t == .search { if query.isEmpty { focused = true } } else { focused = false }
        }
    }

    private var field: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass").font(.system(size: 17, weight: .semibold)).foregroundStyle(Mono.muted)
            TextField("", text: $query, prompt: Text("Artists, songs or albums").foregroundStyle(Mono.faint))
                .font(.system(size: 16))
                .foregroundStyle(Mono.text)
                .tint(Mono.text)
                .focused($focused)
                .submitLabel(.search)
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
                .onSubmit {
                    library.recordSearch(query)
                    focused = false
                }
            if !query.isEmpty {
                IconButton(icon: "xmark", size: 15, color: Mono.muted, frame: 40) {
                    query = ""
                    focused = true
                }
            }
        }
        .padding(.leading, 14)
        .padding(.trailing, 4)
        .frame(height: 50)
        .background(Mono.elevated, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    @ViewBuilder private var content: some View {
        switch state {
        case .idle:
            RecentSearches(pick: { query = $0 })
        case .loading:
            LoadingState().frame(maxHeight: .infinity, alignment: .top).padding(.top, 40)
        case let .failed(message):
            MessageState(icon: "wifi.exclamationmark", title: message, message: "Check your connection and try again.", action: "Retry") { attempt += 1 }
                .frame(maxHeight: .infinity)
        case let .ready(r):
            if r.isEmpty {
                MessageState(icon: "magnifyingglass", title: "No results for “\(trimmed)”", message: "Try a different spelling or fewer words.")
                    .frame(maxHeight: .infinity)
            } else {
                SearchResultsList(results: r, filter: filter) { library.recordSearch(query) }
            }
        }
    }
}

private struct RecentSearches: View {
    let pick: (String) -> Void
    @Environment(LibraryStore.self) private var library

    var body: some View {
        let searches = library.state.searches
        if searches.isEmpty {
            MessageState(icon: "magnifyingglass", title: "Find your music", message: "Search millions of songs in lossless quality.")
                .frame(maxHeight: .infinity)
        } else {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    HStack {
                        Text("Recent searches").mono(.titleMedium).foregroundStyle(Mono.text)
                        Spacer()
                        Button("Clear") { withAnimation { library.clearSearches() } }
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(Mono.muted)
                            .frame(height: 40)
                            .padding(.horizontal, 12)
                    }
                    .padding(.leading, 20)
                    .padding(.trailing, 8)
                    .padding(.top, 16)
                    ForEach(searches, id: \.self) { s in
                        HStack(spacing: 16) {
                            Image(systemName: "clock.arrow.circlepath").font(.system(size: 17)).foregroundStyle(Mono.faint)
                            Text(s).mono(.bodyLarge).foregroundStyle(Mono.text).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                            IconButton(icon: "xmark", size: 14, color: Mono.faint, frame: 44) { withAnimation { library.removeSearch(s) } }
                        }
                        .padding(.leading, 20)
                        .padding(.trailing, 4)
                        .contentShape(Rectangle())
                        .onTapGesture { pick(s) }
                    }
                }
            }
            .scrollDismissesKeyboard(.immediately)
        }
    }
}

private struct SearchResultsList: View {
    let results: SearchResults
    let filter: SearchFilter
    let commit: () -> Void
    @Environment(PlayerEngine.self) private var player
    @Environment(Router.self) private var router

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                switch filter {
                case .all:
                    if let top = results.top { TopResultCard(top: top, commit: commit) }
                    if !results.tracks.isEmpty {
                        SectionHeader(title: "Songs")
                        ForEach(Array(results.tracks.prefix(5).enumerated()), id: \.element.id) { i, t in
                            TrackRow(track: t) { commit(); player.play(results.tracks, start: i, from: "Search") }
                        }
                    }
                    if !results.artists.isEmpty {
                        SectionHeader(title: "Artists")
                        HScroller {
                            ForEach(results.artists) { a in ArtistCard(artist: a, width: 110).simultaneousGesture(TapGesture().onEnded(commit)) }
                        }
                    }
                    if !results.albums.isEmpty {
                        SectionHeader(title: "Albums")
                        HScroller {
                            ForEach(results.albums) { a in AlbumCard(album: a).simultaneousGesture(TapGesture().onEnded(commit)) }
                        }
                    }
                case .songs:
                    ForEach(Array(results.tracks.enumerated()), id: \.element.id) { i, t in
                        TrackRow(track: t) { commit(); player.play(results.tracks, start: i, from: "Search") }
                    }
                case .albums:
                    ForEach(results.albums) { a in
                        ListRow(artwork: a.artwork, title: a.title, subtitle: [a.typeLabel, a.artistLine, a.year].compactMap { $0 }.joined(separator: " · "), explicit: a.explicit) {
                            commit(); router.open(.album(a.id))
                        }
                    }
                case .artists:
                    ForEach(results.artists) { a in
                        ListRow(artwork: a.avatar, title: a.name, subtitle: "Artist", circle: true) { commit(); router.open(.artist(a.id)) }
                    }
                }
                Color.clear.frame(height: 16)
            }
            .padding(.top, 4)
        }
        .scrollDismissesKeyboard(.immediately)
    }
}

struct ListRow: View {
    let artwork: String?
    let title: String
    let subtitle: String
    var circle = false
    var explicit = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 14) {
                Artwork(url: artwork, radius: 4, circle: circle, pixels: 160).frame(width: 56, height: 56)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).mono(.titleMedium).foregroundStyle(Mono.text).lineLimit(1)
                    HStack(spacing: 6) {
                        if explicit { ExplicitBadge() }
                        Text(subtitle).mono(.bodyMedium).foregroundStyle(Mono.muted).lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 8)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressStyle(scale: 0.98))
    }
}

private struct TopResultCard: View {
    let top: TopResult
    let commit: () -> Void
    @Environment(PlayerEngine.self) private var player
    @Environment(Router.self) private var router

    var body: some View {
        let (art, title, sub, circle, isTrack): (String?, String, String, Bool, Bool) = switch top {
        case let .artist(a): (a.avatar, a.name, "Artist", true, false)
        case let .album(a): (a.artwork, a.title, "\(a.typeLabel) · \(a.artistLine)", false, false)
        case let .track(t): (t.artwork, t.title, "Song · \(t.artistLine)", false, true)
        }
        VStack(alignment: .leading, spacing: 0) {
            Text("Top result").mono(.titleLarge).foregroundStyle(Mono.text).padding(.leading, 4).padding(.bottom, 12)
            Button {
                commit()
                switch top {
                case let .artist(a): router.open(.artist(a.id))
                case let .album(a): router.open(.album(a.id))
                case let .track(t): player.play([t], from: "Search")
                }
            } label: {
                HStack(spacing: 16) {
                    Artwork(url: art, radius: 6, circle: circle, pixels: 320).frame(width: 88, height: 88)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(title).mono(.headlineSmall).foregroundStyle(Mono.text).lineLimit(2).multilineTextAlignment(.leading)
                        Text(sub).mono(.bodyMedium).foregroundStyle(Mono.muted).lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    Image(systemName: isTrack ? "play.fill" : "arrow.up.right")
                        .font(.system(size: 17, weight: .bold))
                        .foregroundStyle(.black)
                        .frame(width: 44, height: 44)
                        .background(Mono.text, in: Circle())
                }
                .padding(16)
                .background(Mono.raised, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
            .buttonStyle(PressStyle(scale: 0.98))
        }
        .padding(.horizontal, 16)
        .padding(.top, 20)
    }
}
