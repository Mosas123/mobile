import SwiftUI

struct LibraryScreen: View {
    @Environment(Router.self) private var router
    @Environment(DownloadStore.self) private var downloads
    @Environment(\.accent) private var accent
    @State private var page = 0
    @Namespace private var ns

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                Text("Library").mono(.headlineLarge).foregroundStyle(Mono.text).frame(maxWidth: .infinity, alignment: .leading)
                IconButton(icon: "clock.arrow.circlepath", size: 20, frame: 44) { router.open(.collection(.history)) }
                IconButton(icon: "gearshape", size: 20, frame: 44) { router.open(.settings) }
            }
            .padding(.leading, 20)
            .padding(.trailing, 8)
            .padding(.top, 16)
            .padding(.bottom, 4)
            PinnedRow()
            tabRow
            TabView(selection: $page) {
                LikedTracksPage().trackSelectable("library-liked").tag(0)
                AlbumsPage().tag(1)
                ArtistsPage().tag(2)
                PlaylistsPage().tag(3)
                DownloadsPage().trackSelectable("downloads").tag(4)
            }
            .tabViewStyle(.page(indexDisplayMode: .never))
        }
        .background(Mono.black)
        .hideNavBar()
    }

    private var libraryTabs: [String] {
        ["Liked Tracks", "Albums", "Artists", "Playlists and Mixes", "Downloads"]
    }

    private var tabRow: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 0) {
                    ForEach(Array(libraryTabs.enumerated()), id: \.offset) { i, title in
                        Button {
                            withAnimation(.spring(ratio: 0.9, stiffness: 400)) { page = i }
                        } label: {
                            Text(title)
                                .mono(.titleSmall)
                                .foregroundStyle(page == i ? Mono.text : Mono.muted)
                                .padding(.horizontal, 12)
                                .frame(height: 46)
                                .overlay(alignment: .bottom) {
                                    if page == i {
                                        Capsule()
                                            .fill(accent == Mono.defaultAccent ? Mono.text : accent)
                                            .frame(height: 3)
                                            .padding(.horizontal, 12)
                                            .matchedGeometryEffect(id: "indicator", in: ns)
                                    }
                                }
                        }
                        .buttonStyle(.plain)
                        .id(i)
                    }
                }
                .padding(.horizontal, 8)
            }
            .overlay(alignment: .bottom) { Rectangle().fill(Mono.line).frame(height: 1) }
            .onChange(of: page) { _, p in withAnimation { proxy.scrollTo(p, anchor: .center) } }
            .animation(.spring(ratio: 0.85, stiffness: 420), value: page)
        }
    }
}

private struct LikedTracksPage: View {
    @Environment(LibraryStore.self) private var library
    @Environment(PlayerEngine.self) private var player

    var body: some View {
        let tracks = library.state.liked.map(\.value)
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                if tracks.isEmpty {
                    MessageState(icon: "heart", title: "No liked tracks yet.", message: "Tap the heart on any song to save it here.")
                        .padding(.top, 40)
                } else {
                    HStack(spacing: 10) {
                        Text(plural(tracks.count, "song")).mono(.bodyMedium).foregroundStyle(Mono.muted).frame(maxWidth: .infinity, alignment: .leading)
                        PillButton(title: "Shuffle", icon: "shuffle") { player.play(tracks, shuffle: true, from: "Liked Tracks") }
                        PillButton(title: "Play", icon: "play.fill", filled: true) { player.play(tracks, from: "Liked Tracks") }
                    }
                    .padding(.horizontal, 20)
                    .padding(.top, 16)
                    .padding(.bottom, 8)
                    LikedTracksList(tracks: tracks)
                }
            }
        }
    }
}

private struct AlbumsPage: View {
    @Environment(LibraryStore.self) private var library
    @Environment(Router.self) private var router

    var body: some View {
        ScrollView {
            if library.state.albums.isEmpty {
                MessageState(icon: "square.stack", title: "No liked albums yet.", message: "Save albums to find them here.").padding(.top, 40)
            } else {
                Button { router.open(.collection(.albums)) } label: {
                    HStack(spacing: 6) {
                        Text(plural(library.state.albums.count, "album")).mono(.bodyMedium).foregroundStyle(Mono.muted)
                        Spacer()
                        Text("View list").mono(.titleSmall).foregroundStyle(Mono.text)
                        Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Mono.faint)
                    }
                    .padding(.horizontal, 20)
                    .padding(.top, 16)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                AdaptiveCardGrid(minWidth: 150) { width in
                    ForEach(library.state.albums.map(\.value)) { AlbumCard(album: $0, width: width) }
                }
            }
        }
    }
}

private struct ArtistsPage: View {
    @Environment(LibraryStore.self) private var library

    var body: some View {
        ScrollView {
            if library.state.artists.isEmpty {
                MessageState(icon: "person", title: "No liked artists yet.", message: "Follow artists to find them here.").padding(.top, 40)
            } else {
                AdaptiveCardGrid(minWidth: 104) { width in
                    ForEach(library.state.artists.map(\.value)) { ArtistCard(artist: $0, width: width) }
                }
            }
        }
    }
}

struct AdaptiveCardGrid<Content: View>: View {
    let minWidth: CGFloat
    @ViewBuilder let content: (CGFloat) -> Content

    var body: some View {
        GeometryReader { g in
            let avail = g.size.width - 40
            let count = max(1, Int((avail + 14) / (minWidth + 14)))
            let width = floor((avail - CGFloat(count - 1) * 14) / CGFloat(count))
            LazyVGrid(columns: Array(repeating: GridItem(.fixed(width), spacing: 14, alignment: .top), count: count), alignment: .leading, spacing: 16) {
                content(width)
            }
            .padding(.horizontal, 20)
            .padding(.top, 16)
            .padding(.bottom, 16)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .frame(height: height)
    }

    @State private var height: CGFloat = 400
}

private struct PlaylistsPage: View {
    @Environment(LibraryStore.self) private var library
    @Environment(Router.self) private var router
    @State private var creating = false
    @State private var creatingFolder = false
    @State private var menu: String?

    var body: some View {
        let s = library.state
        let folders = s.folders.sorted { $0.createdAt > $1.createdAt }
        let pinned = s.pinned.compactMap { library.playlist($0) }
        let hidden = Set(s.folders.flatMap(\.playlists))
        let others = s.playlists.filter { !s.pinned.contains($0.id) && !hidden.contains($0.id) }.sorted { $0.updatedAt > $1.updatedAt }
        let empty = folders.isEmpty && s.playlists.isEmpty && s.saved.isEmpty
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        PillButton(title: "New playlist", icon: "plus") { creating = true }
                        PillButton(title: "New folder", icon: "folder.badge.plus") { creatingFolder = true }
                        ImportPlaylistButton()
                    }
                    .padding(.horizontal, 20)
                }
                .padding(.top, 16)
                .padding(.bottom, 8)
                if empty {
                    MessageState(icon: "music.note.list", title: "No liked playlists or mixes yet.", message: "Create a playlist or save one to see it here.")
                        .padding(.top, 24)
                }
                ForEach(folders) { f in FolderRow(folder: f) { router.open(.folder(f.id)) } }
                ForEach(pinned) { p in
                    PlaylistMenuRow(playlist: p, pinned: true, action: { router.open(.playlist(p.id)) }, menu: { menu = p.id })
                }
                ForEach(others) { p in
                    PlaylistMenuRow(playlist: p, pinned: false, action: { router.open(.playlist(p.id)) }, menu: { menu = p.id })
                }
                if !s.saved.isEmpty {
                    Text("Saved playlists and mixes").mono(.titleMedium).foregroundStyle(Mono.muted)
                        .padding(.horizontal, 20).padding(.top, 20).padding(.bottom, 4)
                    ForEach(s.saved) { item in
                        ListRow(artwork: item.artwork, title: item.title, subtitle: item.subtitle ?? [item.owner, item.count.map { plural($0, "song") }].compactMap { $0 }.joined(separator: " · ")) {
                            router.open(item.kind == .playlist ? .playlist(item.id) : .mix(item.id))
                        }
                        .contextMenu {
                            Button(role: .destructive) {
                                library.setSaved(item, saved: false)
                                router.showToast("Removed from Library")
                            } label: { Label("Remove from Library", systemImage: "minus.circle") }
                        }
                    }
                }
                Color.clear.frame(height: 8)
            }
        }
        .sheet(item: Binding(get: { menu.map(IdBox.init) }, set: { menu = $0?.id })) { box in
            PlaylistMenuSheet(playlistId: box.id)
        }
        .sheet(isPresented: $creating) {
            PlaylistEditor(initial: nil) { name, description, cover, isPublic in
                let p = library.createPlaylist(name: name, description: description, cover: cover, isPublic: isPublic)
                creating = false
                router.open(.playlist(p.id))
            }
        }
        .sheet(isPresented: $creatingFolder) {
            FolderEditor(initial: nil) { name, cover in
                _ = library.createFolder(name: name, cover: cover)
                creatingFolder = false
            }
        }
    }
}

private struct DownloadsPage: View {
    @Environment(DownloadStore.self) private var downloads
    @Environment(PlayerEngine.self) private var player
    @Environment(Router.self) private var router
    @Environment(\.accent) private var accent
    @State private var confirm = false
    @State private var free: Int64?

    var body: some View {
        let done = downloads.done.map(\.track)
        let pending = downloads.pending
        let failed = pending.filter { if case .failed = $0.state { true } else { false } }
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                storage(count: done.count)
                    .padding(.horizontal, 20)
                    .padding(.top, 16)
                HStack(spacing: 10) {
                    if !done.isEmpty {
                        PillButton(title: "Play", icon: "play.fill", filled: true) { player.play(done, from: "Downloads") }
                        PillButton(title: "Shuffle", icon: "shuffle") { player.play(done, shuffle: true, from: "Downloads") }
                    }
                    Spacer(minLength: 0)
                    if !done.isEmpty {
                        Button("Export") { router.export = ExportRequest(ids: done.map(\.id), folders: true) }
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(Mono.text)
                            .padding(.horizontal, 4)
                            .frame(height: 38)
                    }
                    if !downloads.entries.isEmpty {
                        Button("Remove all") { confirm = true }
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(Mono.error)
                            .padding(.horizontal, 4)
                            .frame(height: 38)
                    }
                }
                .padding(.horizontal, 20)
                .padding(.top, 16)
                .padding(.bottom, 8)
                if downloads.entries.isEmpty {
                    MessageState(icon: "arrow.down.circle", title: "No downloads yet.", message: "Tap the download button on an album or playlist, or choose Download from a song's menu.")
                        .padding(.top, 8)
                }
                if !pending.isEmpty {
                    HStack {
                        Text(failed.isEmpty ? "Downloading" : "Downloading · \(failed.count) failed").mono(.titleMedium).foregroundStyle(Mono.muted)
                        Spacer()
                        if !failed.isEmpty {
                            Button("Retry") { downloads.retry(failed.map(\.id)) }
                                .font(.system(size: 14, weight: .semibold)).foregroundStyle(Mono.text)
                        } else {
                            Button("Cancel") { downloads.cancel(pending.map(\.id)) }
                                .font(.system(size: 14, weight: .semibold)).foregroundStyle(Mono.muted)
                        }
                    }
                    .padding(.horizontal, 20).padding(.top, 16).padding(.bottom, 4)
                    ForEach(pending) { e in
                        TrackRow(track: e.track) {}
                    }
                }
                if !done.isEmpty {
                    Text("Downloaded").mono(.titleMedium).foregroundStyle(Mono.muted)
                        .padding(.horizontal, 20).padding(.top, 16).padding(.bottom, 4)
                    ForEach(Array(done.enumerated()), id: \.element.id) { i, t in
                        TrackRow(track: t) { player.play(done, start: i, from: "Downloads") }
                    }
                }
                Color.clear.frame(height: 8)
            }
        }
        .task(id: downloads.content.usedBytes) {
            free = (try? URL.homeDirectory.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]))?.volumeAvailableCapacityForImportantUsage
        }
        .alert("Remove all downloads?", isPresented: $confirm) {
            Button("Cancel", role: .cancel) {}
            Button("Remove all", role: .destructive) {
                downloads.removeAll()
                router.showToast("Downloads removed")
            }
        } message: {
            Text("\(plural(downloads.entries.count, "song")) will be removed from this device. Your library isn't affected.")
        }
    }

    private func storage(count: Int) -> some View {
        let used = downloads.content.usedBytes
        let total = used + (free ?? 0)
        return VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline) {
                Text(formatBytes(used)).mono(.headlineSmall).foregroundStyle(Mono.text)
                Text("· \(plural(count, "song"))").mono(.bodyMedium).foregroundStyle(Mono.muted)
                Spacer()
                if let free { Text("\(formatBytes(free)) free").mono(.bodySmall).foregroundStyle(Mono.muted) }
            }
            GeometryReader { g in
                ZStack(alignment: .leading) {
                    Capsule().fill(Mono.line)
                    Capsule().fill(accent == Mono.defaultAccent ? Mono.text : accent)
                        .frame(width: total > 0 ? max(used > 0 ? 6 : 0, g.size.width * CGFloat(Double(used) / Double(total))) : 0)
                }
            }
            .frame(height: 6)
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Offline mode").mono(.titleMedium).foregroundStyle(Mono.text)
                    Text("Only play downloaded songs").mono(.bodySmall).foregroundStyle(Mono.muted)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Toggle("Offline mode", isOn: Binding(get: { downloads.offlineMode }, set: { downloads.setOffline($0) }))
                    .labelsHidden()
                    .toggleStyle(MonoToggleStyle())
                    .allowsHitTesting(false)
            }
            .contentShape(Rectangle())
            .onTapGesture { downloads.setOffline(!downloads.offlineMode) }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Offline mode")
            .accessibilityValue(downloads.offlineMode ? "On" : "Off")
            .accessibilityAddTraits(.isButton)
            .padding(.top, 6)
        }
        .padding(16)
        .background(Mono.elevated.opacity(0.6), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

struct IdBox: Identifiable {
    let id: String
}

struct FolderScreen: View {
    let id: String
    @Environment(LibraryStore.self) private var library
    @Environment(Router.self) private var router
    @Environment(\.dismiss) private var dismiss
    @State private var editing = false
    @State private var deleting = false
    @State private var adding = false
    @State private var menu: String?

    var body: some View {
        Group {
            if let folder = library.folder(id) {
                let lists = folder.playlists.compactMap { library.playlist($0) }
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        HStack(spacing: 0) {
                            IconButton(icon: "chevron.left", size: 18, frame: 44, glass: true) { dismiss() }
                            Spacer()
                            IconButton(icon: "pencil", size: 18, color: Mono.muted, frame: 44) { editing = true }
                            IconButton(icon: "trash", size: 18, color: Mono.muted, frame: 44) { deleting = true }
                        }
                        .padding(.horizontal, 4)
                        .padding(.top, 8)
                        HStack(spacing: 18) {
                            FolderCover(folder: folder).frame(width: 96, height: 96)
                            VStack(alignment: .leading, spacing: 2) {
                                Text("Folder").mono(.labelLarge).foregroundStyle(Mono.muted)
                                Text(folder.name).mono(.headlineMedium).foregroundStyle(Mono.text).lineLimit(2)
                                Text(plural(lists.count, "playlist")).mono(.bodyMedium).foregroundStyle(Mono.muted)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .padding(.horizontal, 20)
                        .padding(.vertical, 12)
                        PillButton(title: "Add playlists", icon: "plus") { adding = true }
                            .padding(.leading, 20)
                            .padding(.top, 4)
                            .padding(.bottom, 12)
                        if lists.isEmpty {
                            MessageState(icon: "folder", title: "This folder is empty.", message: "Add playlists here, or use a playlist's menu to move it into this folder.")
                                .padding(.top, 24)
                        }
                        ForEach(lists) { p in
                            PlaylistMenuRow(playlist: p, pinned: library.isPinned(p.id), action: { router.open(.playlist(p.id)) }, menu: { menu = p.id })
                        }
                    }
                }
                .sheet(isPresented: $editing) {
                    FolderEditor(initial: folder) { name, cover in
                        library.updateFolder(folder.id, name: name, cover: cover)
                        editing = false
                    }
                }
                .sheet(isPresented: $adding) { AddToFolderSheet(folder: folder) }
                .alert("Delete folder?", isPresented: $deleting) {
                    Button("Cancel", role: .cancel) {}
                    Button("Delete", role: .destructive) {
                        dismiss()
                        library.deleteFolder(folder.id)
                    }
                } message: {
                    Text("\"\(folder.name)\" will be deleted. Its playlists stay in your library.")
                }
            } else {
                Color.clear.onAppear { dismiss() }
            }
        }
        .sheet(item: Binding(get: { menu.map(IdBox.init) }, set: { menu = $0?.id })) { box in
            PlaylistMenuSheet(playlistId: box.id)
        }
        .background(Mono.black)
        .hideNavBar()
    }
}
