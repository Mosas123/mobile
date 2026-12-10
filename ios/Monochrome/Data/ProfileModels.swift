import Foundation

struct FavoriteAlbum: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var title: String
    var artist: String
    var cover: String?
    var description: String

    static let limit = 5
}

struct ProfileStatus: Hashable, Sendable {
    var kind: String
    var id: String?
    var title: String
    var subtitle: String?
    var image: String?
    var text: String
}

struct ProfilePlaylist: Hashable, Sendable, Identifiable {
    var id: String
    var name: String
    var cover: String?
    var trackCount: Int
}

struct PublicProfile: Hashable, Sendable {
    var profile: Profile
    var isOwner: Bool
    var showPlaylists: Bool
    var playlists: [ProfilePlaylist]
    var showLastfm: Bool
}

struct LastfmItem: Hashable, Sendable, Identifiable {
    var name: String
    var artist: String?
    var image: String?
    var plays: Int64?
    var nowPlaying: Bool
    var playedAt: Date?

    var id: String { "\(name)|\(artist ?? "")|\(playedAt?.timeIntervalSince1970 ?? 0)" }
}

struct LastfmStats: Hashable, Sendable {
    var recent: [LastfmItem] = []
    var topArtists: [LastfmItem] = []
    var topAlbums: [LastfmItem] = []
    var topTracks: [LastfmItem] = []

    var isEmpty: Bool { recent.isEmpty && topArtists.isEmpty && topAlbums.isEmpty && topTracks.isEmpty }
}

enum LastfmKind: Sendable {
    case track, album, artist
}

enum LastfmTarget: Sendable {
    case track(Track)
    case album(String)
    case artist(String)
    case notFound
}
