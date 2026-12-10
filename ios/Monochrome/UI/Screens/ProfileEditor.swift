import SwiftUI

struct ProfileEditor: View {
    @Environment(AccountStore.self) private var account
    @Environment(Router.self) private var router
    @Environment(\.dismiss) private var dismiss
    @State private var displayName = ""
    @State private var username = ""
    @State private var avatar = ""
    @State private var banner = ""
    @State private var about = ""
    @State private var website = ""
    @State private var lastfm = ""
    @State private var status: String?
    @State private var albums: [FavoriteAlbum] = []
    @State private var publicPlaylists = true
    @State private var publicLastfm = true
    @State private var usernameError: String?
    @State private var error: String?
    @State private var busy = false
    @State private var loaded = false

    var body: some View {
        let avatarInvalid = invalidURL(avatar)
        let bannerInvalid = invalidURL(banner)
        let websiteInvalid = invalidURL(website)
        let canSave = !busy && !username.trimmingCharacters(in: .whitespaces).isEmpty && !avatarInvalid && !bannerInvalid && !websiteInvalid
        EditorScaffold(title: "Edit profile", confirm: busy ? "Saving…" : "Save", canSave: canSave) { save() } content: {
            EditorField(label: "Display name", text: Binding(get: { displayName }, set: { displayName = String($0.prefix(64)) }))
            EditorField(label: "Username", text: Binding(get: { username }, set: { username = String($0.replacingOccurrences(of: " ", with: "").prefix(32)); usernameError = nil }), keyboard: .asciiCapable, error: usernameError != nil, hint: usernameError ?? (username.isEmpty ? "Username cannot be empty" : nil))
            EditorField(label: "Avatar image URL", text: $avatar, keyboard: .URL, error: avatarInvalid, hint: avatarInvalid ? "Use an https:// image link" : nil)
            EditorField(label: "Banner image URL", text: $banner, keyboard: .URL, error: bannerInvalid, hint: bannerInvalid ? "Use an https:// image link" : nil)
            StatusPicker(status: $status)
            FavoriteAlbumsPicker(albums: $albums)
            EditorField(label: "About me", text: Binding(get: { about }, set: { about = String($0.prefix(500)) }), axis: .vertical)
            EditorField(label: "Website", text: $website, keyboard: .URL, error: websiteInvalid, hint: websiteInvalid ? "Use an https:// link" : nil)
            EditorField(label: "Last.fm username", text: Binding(get: { lastfm }, set: { lastfm = $0.replacingOccurrences(of: " ", with: "") }), keyboard: .URL)
            Text("Privacy").mono(.labelMedium).foregroundStyle(Mono.muted).padding(.top, 4)
            PrivacyToggle(title: "Public playlists", subtitle: "Show your public playlists on your profile", isOn: $publicPlaylists)
            PrivacyToggle(title: "Show Last.fm link & stats", subtitle: "Show your scrobbles and top music on your profile", isOn: $publicLastfm)
            if let error { Text(error).mono(.bodySmall).foregroundStyle(Mono.error) }
        }
        .interactiveDismissDisabled(busy)
        .onAppear(perform: load)
    }

    private func invalidURL(_ s: String) -> Bool {
        !s.trimmingCharacters(in: .whitespaces).isEmpty && !isImageURL(s)
    }

    private func load() {
        guard !loaded else { return }
        loaded = true
        let p = account.profile
        displayName = p?.displayName ?? account.user?.name ?? ""
        username = p?.username ?? ""
        avatar = p?.avatarUrl ?? ""
        banner = p?.banner ?? ""
        about = p?.about ?? ""
        website = p?.website ?? ""
        lastfm = p?.lastfmUsername ?? ""
        status = p?.status
        albums = p?.favoriteAlbums ?? []
        publicPlaylists = p?.publicPlaylists ?? true
        publicLastfm = p?.publicLastfm ?? true
    }

    private func save() {
        let newName = username.trimmingCharacters(in: .whitespaces)
        let trim = { (s: String) in s.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty }
        let profile = Profile(
            username: newName,
            displayName: trim(displayName),
            avatarUrl: trim(avatar),
            about: trim(about),
            website: trim(website),
            banner: trim(banner),
            status: status,
            lastfmUsername: trim(lastfm),
            favoriteAlbums: Array(albums.prefix(FavoriteAlbum.limit)),
            publicPlaylists: publicPlaylists,
            publicLastfm: publicLastfm
        )
        busy = true
        error = nil
        usernameError = nil
        Task {
            defer { busy = false }
            do {
                if newName != account.profile?.username, try await account.isUsernameTaken(newName) {
                    usernameError = "Username is already taken"
                    return
                }
                try await account.saveProfile(profile)
                router.showToast("Profile saved")
                dismiss()
            } catch {
                self.error = error.localizedDescription
            }
        }
    }
}

private struct PrivacyToggle: View {
    let title: String
    let subtitle: String
    @Binding var isOn: Bool

    var body: some View {
        Toggle(isOn: $isOn) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).mono(.titleSmall).foregroundStyle(Mono.text)
                Text(subtitle).mono(.bodySmall).foregroundStyle(Mono.muted)
            }
        }
        .toggleStyle(LabeledMonoToggle())
        .padding(.vertical, 4)
    }
}

private struct SearchField: View {
    let placeholder: String
    @Binding var text: String

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass").font(.system(size: 14, weight: .semibold)).foregroundStyle(Mono.faint)
            TextField("", text: $text, prompt: Text(placeholder).foregroundStyle(Mono.faint))
                .accessibilityLabel(placeholder)
                .font(.system(size: 16))
                .foregroundStyle(Mono.text)
                .tint(Mono.text)
                .autocorrectionDisabled()
                .submitLabel(.search)
            if !text.isEmpty {
                Button { text = "" } label: {
                    Image(systemName: "xmark.circle.fill").font(.system(size: 15)).foregroundStyle(Mono.faint)
                }
                .accessibilityLabel("Clear search")
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(Mono.elevated, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
    }
}

private struct PickerRow: View {
    let artwork: String?
    let title: String
    let subtitle: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Artwork(url: artwork, radius: 4, pixels: 120).frame(width: 40, height: 40)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).mono(.titleSmall).foregroundStyle(Mono.text).lineLimit(1)
                    Text(subtitle).mono(.bodySmall).foregroundStyle(Mono.muted).lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .contentShape(Rectangle())
        }
        .buttonStyle(RowPressStyle())
    }
}

private struct SearchResultsBox<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        VStack(spacing: 0) { content }
            .padding(.vertical, 4)
            .background(Mono.elevated, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
    }
}

private struct StatusPicker: View {
    @Binding var status: String?
    @Environment(AccountStore.self) private var account
    @State private var query = ""
    @State private var results: SearchResults?

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Status (Listening to…)").mono(.labelMedium).foregroundStyle(Mono.muted)
            SearchField(placeholder: "Search for a song or album…", text: $query)
            if let results, !query.isEmpty {
                SearchResultsBox {
                    ForEach(results.tracks.prefix(3)) { t in
                        PickerRow(artwork: t.artwork, title: t.title, subtitle: "Song · \(t.artistLine)") { pick(ProfileStatus.json(for: t)) }
                    }
                    ForEach(results.albums.prefix(3)) { a in
                        PickerRow(artwork: a.artwork, title: a.title, subtitle: "Album · \(a.artistLine)") { pick(ProfileStatus.json(for: a)) }
                    }
                    if results.tracks.isEmpty && results.albums.isEmpty {
                        Text("No results").mono(.bodySmall).foregroundStyle(Mono.faint).padding(12)
                    }
                }
            }
            if let s = ProfileStatus.parse(status) {
                HStack(spacing: 10) {
                    Artwork(url: s.image, radius: 4, pixels: 96).frame(width: 32, height: 32)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(s.title).mono(.titleSmall).foregroundStyle(Mono.text).lineLimit(1)
                        if let sub = s.subtitle { Text(sub).mono(.bodySmall).foregroundStyle(Mono.muted).lineLimit(1) }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    IconButton(icon: "xmark", size: 13, color: Mono.muted, frame: 32) { status = nil }
                        .accessibilityLabel("Clear status")
                }
                .padding(8)
                .background(Mono.elevated, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            }
        }
        .task(id: query) {
            if query.trimmingCharacters(in: .whitespaces).isEmpty { results = nil } else if let r = await search(query, account: account) { results = r }
        }
    }

    private func pick(_ json: String) {
        status = json
        query = ""
        results = nil
    }
}

private struct FavoriteAlbumsPicker: View {
    @Binding var albums: [FavoriteAlbum]
    @Environment(AccountStore.self) private var account
    @State private var query = ""
    @State private var results: SearchResults?

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Favorite albums (max \(FavoriteAlbum.limit))").mono(.labelMedium).foregroundStyle(Mono.muted)
            ForEach($albums) { $album in
                VStack(spacing: 8) {
                    HStack(spacing: 10) {
                        Artwork(url: album.cover, radius: 4, pixels: 120).frame(width: 40, height: 40)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(album.title).mono(.titleSmall).foregroundStyle(Mono.text).lineLimit(1)
                            Text(album.artist).mono(.bodySmall).foregroundStyle(Mono.muted).lineLimit(1)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        IconButton(icon: "xmark", size: 13, color: Mono.muted, frame: 32) { albums.removeAll { $0.id == album.id } }
                            .accessibilityLabel("Remove \(album.title)")
                    }
                    TextField("", text: Binding(get: { album.description }, set: { album.description = String($0.prefix(200)) }), prompt: Text("Why is this a favorite?").foregroundStyle(Mono.faint), axis: .vertical)
                        .accessibilityLabel("Why is \(album.title) a favorite?")
                        .font(.system(size: 14))
                        .foregroundStyle(Mono.text)
                        .tint(Mono.text)
                        .lineLimit(1...3)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 8)
                        .background(Mono.raised, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                }
                .padding(8)
                .background(Mono.elevated, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            }
            if albums.count >= FavoriteAlbum.limit {
                Text("Max \(FavoriteAlbum.limit) albums reached").mono(.bodySmall).foregroundStyle(Mono.faint)
            } else {
                SearchField(placeholder: "Search for an album…", text: $query)
                if let results, !query.isEmpty {
                    SearchResultsBox {
                        let options = results.albums.filter { a in !albums.contains { $0.id == a.id } }.prefix(5)
                        ForEach(options) { a in
                            PickerRow(artwork: a.artwork, title: a.title, subtitle: a.artistLine) { add(a) }
                        }
                        if options.isEmpty {
                            Text("No albums found").mono(.bodySmall).foregroundStyle(Mono.faint).padding(12)
                        }
                    }
                }
            }
        }
        .task(id: query) {
            if query.trimmingCharacters(in: .whitespaces).isEmpty { results = nil } else if let r = await search(query, account: account) { results = r }
        }
    }

    private func add(_ album: Album) {
        guard albums.count < FavoriteAlbum.limit else { return }
        albums.append(FavoriteAlbum(album: album))
        query = ""
        results = nil
    }
}

@MainActor
private func search(_ query: String, account: AccountStore) async -> SearchResults? {
    let q = query.trimmingCharacters(in: .whitespaces)
    guard !q.isEmpty else { return nil }
    try? await Task.sleep(for: .milliseconds(300))
    guard !Task.isCancelled else { return nil }
    return try? await account.search(q)
}
