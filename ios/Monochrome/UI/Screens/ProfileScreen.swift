import SwiftUI

struct ProfileScreen: View {
    let username: String
    @Environment(AccountStore.self) private var account
    @Environment(\.dismiss) private var dismiss
    @State private var state: Loadable<PublicProfile?> = .loading
    @State private var attempt = 0

    var body: some View {
        Group {
            switch state {
            case .loading:
                placeholder { LoadingState() }
            case .failed(let m):
                placeholder { MessageState(icon: "wifi.exclamationmark", title: m, message: "Check your connection and try again.", action: "Retry") { attempt += 1 } }
            case .ready(nil):
                placeholder { MessageState(icon: "person.crop.circle.badge.questionmark", title: "User not found", message: "@\(username) doesn't exist.", action: "Go back") { dismiss() } }
            case .ready(let p?):
                ProfileContent(page: p) { attempt += 1 }
            }
        }
        .background(Mono.black)
        .hideNavBar()
        .task(id: attempt) {
            if case .ready(.some) = state {} else { state = .loading }
            do { state = .ready(try await account.publicProfile(username)) } catch { state = .failed("Couldn't load this profile") }
        }
        .onChange(of: account.profile) { _, _ in
            if case .ready(let p?) = state, p.isOwner { attempt += 1 }
        }
    }

    private func placeholder<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        content()
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .overlay(alignment: .topLeading) {
                IconButton(icon: "chevron.left", size: 18, frame: 44, glass: true) { dismiss() }
                    .padding(.leading, 4)
            }
    }
}

private struct ProfileContent: View {
    let page: PublicProfile
    let reload: () -> Void
    @Environment(AccountStore.self) private var account
    @Environment(Router.self) private var router
    @Environment(PlayerEngine.self) private var player
    @Environment(\.openURL) private var openURL
    @State private var accent: Color
    @State private var editing = false
    @State private var stats: LastfmStats?

    init(page: PublicProfile, reload: @escaping () -> Void) {
        self.page = page
        self.reload = reload
        _accent = State(initialValue: AccentExtractor.cached(page.profile.banner ?? page.profile.avatarUrl) ?? Mono.defaultAccent)
    }

    var body: some View {
        let p = page.profile
        let name = p.displayName?.nilIfEmpty ?? p.username ?? "User"
        let lastfm = page.showLastfm ? p.lastfmUsername?.nilIfEmpty : nil
        DetailScaffold(title: name, tint: accent, threshold: 200) {
            LazyVStack(alignment: .leading, spacing: 0) {
                ProfileHeader(profile: p, name: name, accent: accent)
                VStack(alignment: .leading, spacing: 14) {
                    if page.isOwner {
                        PillButton(title: "Edit profile", icon: "pencil") { editing = true }
                    }
                    if let s = ProfileStatus.parse(p.status) {
                        StatusCard(status: s) { open(s) }
                    }
                    if let about = p.about?.nilIfEmpty {
                        Text(about).mono(.bodyMedium).foregroundStyle(Mono.text).fixedSize(horizontal: false, vertical: true)
                    }
                    let site = p.website?.nilIfEmpty.flatMap(websiteURL)
                    if site != nil || lastfm != nil {
                        HStack(spacing: 18) {
                            if let site {
                                LinkLabel(icon: "link", title: site.host ?? site.absoluteString) { openURL(site) }
                            }
                            if let lastfm, let url = URL(string: "https://last.fm/user/" + (lastfm.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? lastfm)) {
                                LinkLabel(icon: "dot.radiowaves.left.and.right", title: "Last.fm") { openURL(url) }
                            }
                        }
                    }
                }
                .padding(.horizontal, 20)
                .padding(.top, 12)
                if !p.favoriteAlbums.isEmpty {
                    SectionHeader(title: "Favorite albums")
                    HScroller {
                        ForEach(p.favoriteAlbums) { a in
                            Button { router.open(.album(a.id)) } label: {
                                VStack(alignment: .leading, spacing: 4) {
                                    MediaCard(artwork: a.cover, title: a.title, subtitle: a.artist)
                                    if !a.description.isEmpty {
                                        Text(a.description).mono(.bodySmall).foregroundStyle(Mono.faint).lineLimit(3).frame(width: 150, alignment: .leading)
                                    }
                                }
                            }
                            .buttonStyle(PressStyle())
                        }
                    }
                }
                if page.showPlaylists {
                    SectionHeader(title: "Public playlists")
                    if page.playlists.isEmpty {
                        Text("No public playlists.").mono(.bodyMedium).foregroundStyle(Mono.muted).padding(.horizontal, 20)
                    } else {
                        HScroller {
                            ForEach(page.playlists) { pl in
                                Button { router.open(.playlist(pl.id)) } label: {
                                    MediaCard(artwork: pl.cover, title: pl.name, subtitle: plural(pl.trackCount, "track"))
                                }
                                .buttonStyle(PressStyle())
                            }
                        }
                    }
                }
                if let lastfm {
                    LastfmSections(stats: stats, select: select)
                        .task(id: lastfm) { stats = await account.lastfmStats(lastfm) }
                }
                Color.clear.frame(height: 32)
            }
        }
        .modifier(ExtractedAccent(url: p.banner ?? p.avatarUrl, accent: $accent))
        .sheet(isPresented: $editing, onDismiss: reload) { ProfileEditor() }
    }

    private func websiteURL(_ s: String) -> URL? {
        let raw = s.contains("://") ? s : "https://" + s
        guard let u = URL(string: raw), let scheme = u.scheme?.lowercased(), scheme == "https" || scheme == "http", u.host != nil else { return nil }
        return u
    }

    private func open(_ s: ProfileStatus) {
        if s.kind == "album", let id = s.id {
            router.open(.album(id))
        } else {
            select(.track, s.title, s.subtitle)
        }
    }

    private func select(_ kind: LastfmKind, _ name: String, _ artist: String?) {
        Task {
            switch try? await account.lastfmTarget(kind, name: name, artist: artist) {
            case .track(let t): player.play([t], from: t.title)
            case .album(let id): router.open(.album(id))
            case .artist(let id): router.open(.artist(id))
            default: router.showToast("Not available on Monochrome")
            }
        }
    }
}

private struct ProfileHeader: View {
    let profile: Profile
    let name: String
    let accent: Color
    @Environment(\.topInset) private var top

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ZStack {
                LinearGradient(colors: [accent.darken(0.3), Mono.black], startPoint: .top, endPoint: .bottom)
                if let banner = profile.banner?.nilIfEmpty {
                    Artwork(url: banner, radius: 0, pixels: 1200)
                    LinearGradient(stops: [.init(color: .black.opacity(0.25), location: 0), .init(color: .clear, location: 0.5), .init(color: Mono.black.opacity(0.6), location: 1)], startPoint: .top, endPoint: .bottom)
                }
            }
            .frame(height: 150 + top)
            .frame(maxWidth: .infinity)
            .clipped()
            Artwork(url: profile.avatarUrl, circle: true, pixels: 336)
                .frame(width: 104, height: 104)
                .background(Circle().fill(Mono.elevated))
                .overlay(Circle().strokeBorder(Mono.black, lineWidth: 4))
                .padding(.top, -52)
                .padding(.horizontal, 20)
            VStack(alignment: .leading, spacing: 2) {
                Text(name).mono(.headlineMedium).foregroundStyle(Mono.text).lineLimit(2)
                if let u = profile.username { Text("@\(u)").mono(.bodyLarge).foregroundStyle(Mono.muted) }
            }
            .padding(.horizontal, 20)
            .padding(.top, 10)
        }
    }
}

private struct StatusCard: View {
    let status: ProfileStatus
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Artwork(url: status.image, radius: 4, pixels: 132).frame(width: 44, height: 44)
                VStack(alignment: .leading, spacing: 1) {
                    Text("Listening to").mono(.labelSmall).foregroundStyle(Mono.faint)
                    Text(status.title).mono(.titleSmall).foregroundStyle(Mono.text).lineLimit(1)
                    if let sub = status.subtitle { Text(sub).mono(.bodySmall).foregroundStyle(Mono.muted).lineLimit(1) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: status.kind == "album" ? "chevron.right" : "play.fill").font(.system(size: 13, weight: .semibold)).foregroundStyle(Mono.muted)
            }
            .padding(10)
            .background(Mono.raised, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressStyle(scale: 0.98))
    }
}

private struct LinkLabel: View {
    let icon: String
    let title: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: icon).font(.system(size: 13, weight: .semibold))
                Text(title).mono(.labelLarge).lineLimit(1)
            }
            .foregroundStyle(Mono.muted)
        }
        .buttonStyle(PressStyle())
    }
}

private struct LastfmSections: View {
    let stats: LastfmStats?
    let select: (LastfmKind, String, String?) -> Void

    var body: some View {
        if let stats {
            if stats.isEmpty {
                SectionHeader(title: "Last.fm")
                Text("No Last.fm stats yet.").mono(.bodyMedium).foregroundStyle(Mono.muted).padding(.horizontal, 20)
            } else {
                if !stats.recent.isEmpty {
                    SectionHeader(title: "Recent scrobbles")
                    ForEach(stats.recent) { item in
                        LastfmRow(item: item, detail: recentDetail(item)) { select(.track, item.name, item.artist) }
                    }
                }
                if !stats.topArtists.isEmpty {
                    SectionHeader(title: "Top artists")
                    HScroller {
                        ForEach(stats.topArtists) { item in
                            Button { select(.artist, item.name, nil) } label: {
                                MediaCard(artwork: item.image, title: item.name, subtitle: plays(item), circle: true, width: 120)
                            }
                            .buttonStyle(PressStyle())
                        }
                    }
                }
                if !stats.topAlbums.isEmpty {
                    SectionHeader(title: "Top albums")
                    HScroller {
                        ForEach(stats.topAlbums) { item in
                            Button { select(.album, item.name, item.artist) } label: {
                                MediaCard(artwork: item.image, title: item.name, subtitle: [item.artist, plays(item)].compactMap { $0 }.joined(separator: " · "), width: 140)
                            }
                            .buttonStyle(PressStyle())
                        }
                    }
                }
                if !stats.topTracks.isEmpty {
                    SectionHeader(title: "Top tracks")
                    ForEach(Array(stats.topTracks.enumerated()), id: \.offset) { _, item in
                        LastfmRow(item: item, detail: plays(item)) { select(.track, item.name, item.artist) }
                    }
                }
            }
        } else {
            SectionHeader(title: "Last.fm")
            LoadingState().frame(minHeight: 120)
        }
    }

    private func plays(_ item: LastfmItem) -> String? {
        item.plays.map { plural(Int($0), "play") }
    }

    private func recentDetail(_ item: LastfmItem) -> String? {
        if item.nowPlaying { return "Scrobbling now" }
        guard let d = item.playedAt else { return nil }
        let f = RelativeDateTimeFormatter()
        f.unitsStyle = .short
        return f.localizedString(for: d, relativeTo: .now)
    }
}

private struct LastfmRow: View {
    let item: LastfmItem
    let detail: String?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 14) {
                Artwork(url: item.image, radius: 4, pixels: 144).frame(width: 48, height: 48)
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.name).mono(.titleSmall).foregroundStyle(Mono.text).lineLimit(1)
                    if let a = item.artist { Text(a).mono(.bodySmall).foregroundStyle(Mono.muted).lineLimit(1) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if let detail {
                    Text(detail).mono(.labelSmall).foregroundStyle(item.nowPlaying ? Mono.text : Mono.faint).lineLimit(1)
                }
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 6)
            .contentShape(Rectangle())
        }
        .buttonStyle(RowPressStyle())
    }
}
