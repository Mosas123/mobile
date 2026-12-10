import SwiftUI

enum HomePrefs {
    static let songs = "home-show-recommended-songs"
    static let albums = "home-show-recommended-albums"
    static let artists = "home-show-recommended-artists"
    static let jump = "home-show-jump-back-in"
    static let picks = "home-show-editors-picks"
    static let shuffle = "home-shuffle-editors-picks"
}

struct HomePageSettings: View {
    @Environment(\.dismiss) private var dismiss
    @AppStorage(HomePrefs.songs) private var songs = true
    @AppStorage(HomePrefs.albums) private var albums = true
    @AppStorage(HomePrefs.artists) private var artists = true
    @AppStorage(HomePrefs.jump) private var jump = true
    @AppStorage(HomePrefs.picks) private var picks = true
    @AppStorage(HomePrefs.shuffle) private var shuffle = true

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                HStack(spacing: 4) {
                    IconButton(icon: "chevron.left", size: 18, frame: 44) { dismiss() }
                    Text("Home page").mono(.titleLarge).foregroundStyle(Mono.text)
                    Spacer()
                }
                .padding(.horizontal, 4)
                .padding(.vertical, 4)
                .padding(.bottom, 12)
                HomeToggleRow(title: "Show Recommended Songs", subtitle: "Display recommended songs section on home page", on: $songs)
                HomeToggleRow(title: "Show Recommended Albums", subtitle: "Display recommended albums section on home page", on: $albums)
                HomeToggleRow(title: "Show Recommended Artists", subtitle: "Display recommended artists section on home page", on: $artists)
                HomeToggleRow(title: "Show Jump Back In", subtitle: "Display jump back in section on home page", on: $jump)
                HomeToggleRow(title: "Show Editor's Picks", subtitle: "Display editor's picks section on home page", on: $picks)
                HomeToggleRow(title: "Shuffle Editor's Picks", subtitle: "Randomize the order of editor's picks", on: $shuffle)
                Color.clear.frame(height: 24)
            }
        }
        .scrollIndicators(.hidden)
        .background(Mono.black)
        .hideNavBar()
    }
}

private struct HomeToggleRow: View {
    let title: String
    let subtitle: String
    @Binding var on: Bool

    var body: some View {
        Button { on.toggle() } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).mono(.titleMedium).foregroundStyle(Mono.text)
                    Text(subtitle).mono(.bodyMedium).foregroundStyle(Mono.muted).fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Toggle("", isOn: $on).labelsHidden().toggleStyle(MonoToggleStyle())
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 10)
            .contentShape(Rectangle())
        }
        .buttonStyle(RowPressStyle())
    }
}
