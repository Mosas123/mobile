import SwiftUI

struct BlockedContentScreen: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(Router.self) private var router
    @State private var clearing = false
    private var menu: MenuStore { .shared }

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 4) {
                IconButton(icon: "chevron.left", size: 18, frame: 44) { dismiss() }
                Text("Blocked content").mono(.titleLarge).foregroundStyle(Mono.text)
                Spacer()
                if menu.hasBlocked {
                    Button("Clear all") { clearing = true }
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(Mono.error)
                        .padding(.horizontal, 12)
                }
            }
            .padding(.horizontal, 4)
            .padding(.vertical, 4)
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if !menu.hasBlocked {
                        MessageState(icon: "nosign", title: "No blocked content", message: "Blocked artists, albums and tracks are hidden from search, recommendations and your queue.")
                            .padding(.top, 80)
                    }
                    section("Artists", menu.artists) { menu.unblock(artist: $0.id) }
                    section("Albums", menu.albums) { menu.unblock(album: $0.id) }
                    section("Tracks", menu.tracks) { menu.unblock(track: $0.id) }
                    Color.clear.frame(height: 24)
                }
            }
        }
        .background(Mono.black)
        .hideNavBar()
        .alert("Clear all blocked content?", isPresented: $clearing) {
            Button("Cancel", role: .cancel) {}
            Button("Unblock all", role: .destructive) {
                menu.unblockAll()
                router.showToast("All content unblocked")
            }
        } message: {
            Text("Are you sure you want to unblock all artists, albums, and tracks?")
        }
    }

    @ViewBuilder
    private func section(_ title: String, _ items: [BlockedItem], unblock: @escaping (BlockedItem) -> Void) -> some View {
        if !items.isEmpty {
            Text("\(title.uppercased()) (\(items.count))")
                .mono(.labelSmall)
                .tracking(0.8)
                .foregroundStyle(Mono.muted)
                .padding(.horizontal, 20)
                .padding(.top, 24)
                .padding(.bottom, 8)
            ForEach(items) { item in
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.title).mono(.titleMedium).foregroundStyle(Mono.text).lineLimit(1)
                        Text([item.artist.isEmpty ? nil : item.artist, item.at.formatted(date: .abbreviated, time: .omitted)].compactMap { $0 }.joined(separator: " • "))
                            .mono(.bodySmall).foregroundStyle(Mono.muted).lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    Button("Unblock") {
                        withAnimation(.easeOut(duration: 0.2)) { unblock(item) }
                        router.showToast("Unblocked \(item.title)")
                    }
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(Mono.text)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 7)
                    .overlay(Capsule().stroke(Mono.line, lineWidth: 1))
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 10)
            }
        }
    }
}
