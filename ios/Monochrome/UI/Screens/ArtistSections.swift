import SwiftUI

struct ArtistAbout: View {
    let artist: Artist
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var extras = ArtistExtras()
    @State private var showBio = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let p = extras.popularity {
                Text("\(p)% Popularity").mono(.labelMedium).foregroundStyle(Mono.muted)
            }
            if let bio = extras.bio {
                let long = bio.count > 200
                VStack(alignment: .leading, spacing: 6) {
                    Text(long ? String(bio.prefix(200)).trimmingCharacters(in: .whitespacesAndNewlines) + "..." : bio)
                        .mono(.bodyMedium).foregroundStyle(Mono.muted)
                        .fixedSize(horizontal: false, vertical: true)
                    if long {
                        Button("Read more") { showBio = true }
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(Mono.text)
                    }
                }
            }
            if !extras.links.isEmpty { links }
        }
        .padding(.horizontal, 20)
        .padding(.top, extras.bio == nil && extras.links.isEmpty && extras.popularity == nil ? 0 : 16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .task(id: artist.id) {
            guard let pages = model.pages else { return }
            let e = await pages.artistExtras(id: artist.id, name: artist.name)
            withAnimation(.easeOut(duration: 0.2)) { extras = e }
        }
        .sheet(isPresented: $showBio) { BioSheet(name: artist.name, bio: extras.bio ?? "", source: extras.bioSource) }
    }

    private var links: some View {
        let groups = grouped(extras.links)
        let primary = groups.filter { $0.first?.primary == true }
        let rest = groups.filter { $0.first?.primary != true }
        return ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(primary, id: \.first!.service) { g in
                    if g.count == 1 {
                        Button { open(g[0].url) } label: { LinkChip(link: g[0], count: 1) }.buttonStyle(PressStyle())
                    } else {
                        Menu {
                            Section(g[0].label) { ForEach(g, id: \.url) { l in Button(l.text) { open(l.url) } } }
                        } label: { LinkChip(link: g[0], count: g.count) }
                    }
                }
                if !rest.isEmpty {
                    Menu {
                        ForEach(rest, id: \.first!.service) { g in
                            if g.count == 1 {
                                Button { open(g[0].url) } label: { Label(g[0].service == "web" ? "Websites" : g[0].label, systemImage: icon(g[0].service)) }
                            } else {
                                Menu(g[0].service == "web" ? "Websites" : g[0].label) { ForEach(g, id: \.url) { l in Button(l.text) { open(l.url) } } }
                            }
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(Mono.text)
                            .frame(width: 36, height: 34)
                            .background(Mono.elevated, in: Capsule())
                    }
                    .accessibilityLabel("More links")
                }
            }
        }
        .scrollClipDisabled()
    }

    private func grouped(_ links: [SocialLink]) -> [[SocialLink]] {
        var order: [String] = []
        var map: [String: [SocialLink]] = [:]
        for l in links {
            if map[l.service] == nil { order.append(l.service) }
            map[l.service, default: []].append(l)
        }
        return order.compactMap { map[$0] }
    }

    private func open(_ s: String) {
        if let u = URL(string: s) { openURL(u) }
    }
}

private func icon(_ service: String) -> String {
    switch service {
    case "web": "globe"
    case "youtube", "ytmusic", "vimeo", "twitch", "dailymotion": "play.rectangle"
    case "spotify", "applemusic", "deezer", "soundcloud", "bandcamp", "tidal", "amazonmusic", "qobuz", "audiomack", "mixcloud": "music.note"
    case "instagram", "flickr": "camera"
    case "wikipedia", "wikidata", "genius", "discogs", "musicbrainz", "lastfm": "book"
    case "bandsintown", "songkick": "calendar"
    case "patreon", "kofi": "heart"
    default: "link"
    }
}

private struct LinkChip: View {
    let link: SocialLink
    let count: Int

    var body: some View {
        HStack(spacing: 6) {
            Image(systemName: icon(link.service)).font(.system(size: 12, weight: .semibold))
            Text(link.label).mono(.labelLarge).lineLimit(1)
            if count > 1 { Text("\(count)").mono(.labelSmall).foregroundStyle(Mono.muted) }
        }
        .foregroundStyle(Mono.text)
        .padding(.horizontal, 12)
        .frame(height: 34)
        .background(Mono.elevated, in: Capsule())
    }
}

private struct BioSheet: View {
    let name: String
    let bio: String
    let source: String?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text("Artist Biography").mono(.titleLarge).foregroundStyle(Mono.text)
                Spacer()
                IconButton(icon: "xmark", size: 15, color: Mono.muted, frame: 40) { dismiss() }
            }
            .padding(.leading, 20)
            .padding(.trailing, 8)
            .padding(.top, 12)
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(name).mono(.headlineSmall).foregroundStyle(Mono.text)
                    Text(bio).mono(.bodyLarge).foregroundStyle(Mono.text).lineSpacing(5).textSelection(.enabled)
                    if let source { Text("Source: \(source)").mono(.bodySmall).foregroundStyle(Mono.faint) }
                }
                .padding(20)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .presentationBackground(Mono.raised)
    }
}

struct PopularTracks: View {
    let page: ArtistPage
    @Environment(AppModel.self) private var model
    @Environment(PlayerEngine.self) private var player
    @State private var tracks: [Track]
    @State private var count = 5
    @State private var hasMore = true
    @State private var loading = false

    init(page: ArtistPage) {
        self.page = page
        _tracks = State(initialValue: page.topTracks)
    }

    var body: some View {
        if !tracks.isEmpty {
            let artist = page.artist
            SectionHeader(title: "Popular")
            let shown = Array(tracks.prefix(count))
            ForEach(Array(shown.enumerated()), id: \.element.id) { i, t in
                TrackRow(track: t, lead: .number(i + 1)) { player.play(tracks, start: i, from: artist.name) }
            }
            HStack(spacing: 4) {
                if tracks.count > count || hasMore {
                    Button(count < 10 ? "Show more" : "Load more") { more() }
                        .disabled(loading)
                }
                if count > 5 {
                    Button("Show less") { withAnimation(.spring(ratio: 0.9, stiffness: 400)) { count = 5 } }
                }
                if loading { ProgressView().controlSize(.small).tint(Mono.muted).padding(.leading, 8) }
            }
            .buttonStyle(.plain)
            .font(.system(size: 14, weight: .semibold))
            .foregroundStyle(Mono.muted)
            .padding(.horizontal, 20)
            .padding(.vertical, 10)
        }
    }

    private func more() {
        let target = count < 10 ? 10 : count + 10
        if tracks.count >= target || !hasMore {
            withAnimation(.spring(ratio: 0.9, stiffness: 400)) { count = min(target, tracks.count) }
            if tracks.count <= count { hasMore = false }
            return
        }
        guard let pages = model.pages else { return }
        loading = true
        Task {
            let r = try? await pages.artistTracks(id: page.artist.id, name: page.artist.name, count: target)
            loading = false
            guard let r else { return }
            withAnimation(.spring(ratio: 0.9, stiffness: 400)) {
                if r.tracks.count >= tracks.count { tracks = r.tracks }
                hasMore = r.hasMore
                count = min(target, tracks.count)
            }
        }
    }
}

struct InLibrarySection: View {
    let artist: Artist
    @Environment(LibraryStore.self) private var library
    @Environment(PlayerEngine.self) private var player
    @State private var open = false

    var body: some View {
        let s = library.state
        let albums = s.albums.map(\.value).filter { matches($0.artists) }
        let tracks = s.liked.map(\.value).filter { matches($0.artists) }.sorted { $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending }
        if !albums.isEmpty || !tracks.isEmpty {
            Button { withAnimation(.spring(ratio: 0.9, stiffness: 400)) { open.toggle() } } label: {
                HStack {
                    Text("In your library").mono(.titleLarge).foregroundStyle(Mono.text)
                    Text("\(albums.count + tracks.count)").mono(.labelLarge).foregroundStyle(Mono.muted)
                    Spacer()
                    Image(systemName: "chevron.down")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(Mono.muted)
                        .rotationEffect(.degrees(open ? 180 : 0))
                }
                .padding(.leading, 20)
                .padding(.trailing, 20)
                .padding(.top, 28)
                .padding(.bottom, 12)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(open ? "Expanded" : "Collapsed")
            if open {
                if !albums.isEmpty {
                    HScroller { ForEach(albums) { AlbumCard(album: $0, showArtist: false, width: 130) } }
                        .padding(.bottom, 8)
                }
                ForEach(Array(tracks.enumerated()), id: \.element.id) { i, t in
                    TrackRow(track: t) { player.play(tracks, start: i, from: artist.name) }
                }
            }
        }
    }

    private func matches(_ refs: [ArtistRef]) -> Bool {
        refs.contains { $0.id == artist.id || $0.name.caseInsensitiveCompare(artist.name) == .orderedSame }
    }
}

struct SimilarArtistsSection: View {
    let artist: Artist
    @Environment(AppModel.self) private var model
    @State private var artists: [Artist] = []

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if !artists.isEmpty {
                SectionHeader(title: "Similar artists")
                HScroller { ForEach(artists) { ArtistCard(artist: $0) } }
            }
        }
        .task(id: artist.id) {
            guard let pages = model.pages else { return }
            artists = await pages.similarArtists(ArtistRef(id: artist.id, name: artist.name), limit: 12)
        }
    }
}

struct DiscographyButton: View {
    let artist: Artist
    @State private var showing = false

    var body: some View {
        PillButton(title: "Download discography", icon: "arrow.down.circle") { showing = true }
            .padding(.horizontal, 20)
            .padding(.top, 28)
            .sheet(isPresented: $showing) { DiscographySheet(artist: artist) }
    }
}

private struct DiscographySheet: View {
    let artist: Artist
    @Environment(AppModel.self) private var model
    @Environment(DownloadStore.self) private var downloads
    @Environment(Router.self) private var router
    @Environment(\.dismiss) private var dismiss
    @State private var disco: Discography?
    @State private var failed = false
    @State private var albums = true
    @State private var eps = true
    @State private var singles = true
    @State private var working = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("Download Discography").mono(.titleLarge).foregroundStyle(Mono.text)
            Text("Select which releases to download for \(artist.name):")
                .mono(.bodyMedium).foregroundStyle(Mono.muted)
                .padding(.top, 6)
                .fixedSize(horizontal: false, vertical: true)
            if let d = disco {
                VStack(spacing: 0) {
                    CheckRow(title: "Albums", count: d.albums.count, on: $albums)
                    CheckRow(title: "EPs", count: d.eps.count, on: $eps)
                    CheckRow(title: "Singles", count: d.singles.count, on: $singles)
                }
                .padding(.top, 12)
            } else if failed {
                Text("Couldn't load releases.").mono(.bodyMedium).foregroundStyle(Mono.error).padding(.vertical, 24)
            } else {
                LoadingState().frame(maxWidth: .infinity).padding(.vertical, 24)
            }
            Spacer(minLength: 12)
            HStack(spacing: 12) {
                PillButton(title: "Cancel") { dismiss() }
                Spacer()
                if working { ProgressView().tint(Mono.text) }
                PillButton(title: "Download", icon: "arrow.down", filled: true) { start() }
                    .disabled(disco == nil || working)
                    .opacity(disco == nil ? 0.5 : 1)
            }
        }
        .padding(20)
        .presentationDetents([.height(380)])
        .presentationDragIndicator(.visible)
        .presentationBackground(Mono.raised)
        .task {
            guard let pages = model.pages else { failed = true; return }
            do { disco = try await pages.discography(artist.id) } catch { failed = true }
        }
    }

    private func start() {
        guard let d = disco, let pages = model.pages else { return }
        guard albums || eps || singles else {
            router.showToast("Please select at least one type of release to download.")
            return
        }
        let picked = (albums ? d.albums : []) + (eps ? d.eps : []) + (singles ? d.singles : [])
        guard !picked.isEmpty else { dismiss(); return }
        working = true
        Task {
            let tracks = await pages.releaseTracks(picked)
            working = false
            downloads.download(tracks)
            router.showToast(tracks.isEmpty ? "Nothing to download" : "Downloading \(plural(tracks.count, "song"))")
            dismiss()
        }
    }
}

private struct CheckRow: View {
    let title: String
    let count: Int
    @Binding var on: Bool

    var body: some View {
        Button { on.toggle() } label: {
            HStack(spacing: 14) {
                Image(systemName: on ? "checkmark.square.fill" : "square")
                    .font(.system(size: 22))
                    .foregroundStyle(on ? Mono.text : Mono.muted)
                Text(title).mono(.titleMedium).foregroundStyle(Mono.text)
                Text("\(count)").mono(.bodyMedium).foregroundStyle(Mono.muted)
                Spacer()
            }
            .padding(.vertical, 10)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
