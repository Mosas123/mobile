import Foundation
import MonochromeCore

extension CoreData {
    func saveProfile(_ profile: Profile) async throws {
        try await mapped { try await self.core.account().saveProfile(profile: MonochromeCore.Profile(profile)) }
    }

    func publicProfile(_ username: String) async throws -> PublicProfile? {
        let p = try await mapped { try await self.core.account().publicProfile(username: username) }
        return p.map {
            PublicProfile(
                profile: Profile($0.profile), isOwner: $0.isOwner, showPlaylists: $0.showPlaylists,
                playlists: $0.playlists.map { ProfilePlaylist(id: $0.id, name: $0.name, cover: $0.cover, trackCount: Int($0.trackCount)) },
                showLastfm: $0.showLastfm
            )
        }
    }

    func lastfmStats(_ username: String) async -> LastfmStats {
        let s = await core.lastfmStats(username: username)
        return LastfmStats(
            recent: s.recent.map(LastfmItem.init), topArtists: s.topArtists.map(LastfmItem.init),
            topAlbums: s.topAlbums.map(LastfmItem.init), topTracks: s.topTracks.map(LastfmItem.init)
        )
    }

    func lastfmTarget(_ kind: LastfmKind, name: String, artist: String?) async throws -> LastfmTarget {
        let k: MonochromeCore.LastfmKind = switch kind {
        case .track: .track
        case .album: .album
        case .artist: .artist
        }
        let t = try await mapped { try await self.core.lastfmTarget(kind: k, name: name, artist: artist) }
        return switch t {
        case .track(let track): .track(Track(track))
        case .album(let id): .album(id)
        case .artist(let id): .artist(id)
        case .notFound: .notFound
        }
    }
}

extension ProfileStatus {
    static func parse(_ raw: String?) -> ProfileStatus? {
        guard let raw, let s = parseProfileStatus(raw: raw) else { return nil }
        return ProfileStatus(kind: s.kind, id: s.id, title: s.title, subtitle: s.subtitle, image: s.image, text: s.text)
    }

    static func json(for track: Track) -> String {
        trackStatus(track: MonochromeCore.Track(track))
    }

    static func json(for album: Album) -> String {
        albumStatus(album: MonochromeCore.Album(album))
    }
}

extension FavoriteAlbum {
    init(_ a: MonochromeCore.FavoriteAlbum) {
        self.init(id: a.id, title: a.title, artist: a.artist, cover: a.cover, description: a.description)
    }

    init(album: Album) {
        self.init(favoriteAlbum(album: MonochromeCore.Album(album)))
    }
}

extension MonochromeCore.FavoriteAlbum {
    init(_ a: FavoriteAlbum) {
        self.init(id: a.id, title: a.title, artist: a.artist, cover: a.cover, description: a.description)
    }
}

extension MonochromeCore.Profile {
    init(_ p: Profile) {
        self.init(
            username: p.username, displayName: p.displayName, avatarUrl: p.avatarUrl, about: p.about, website: p.website,
            banner: p.banner, status: p.status, lastfmUsername: p.lastfmUsername,
            favoriteAlbums: p.favoriteAlbums.map(MonochromeCore.FavoriteAlbum.init),
            publicPlaylists: p.publicPlaylists, publicLastfm: p.publicLastfm
        )
    }
}

extension LastfmItem {
    init(_ i: MonochromeCore.LastfmItem) {
        self.init(
            name: i.name, artist: i.artist, image: i.image, plays: i.plays, nowPlaying: i.nowPlaying,
            playedAt: i.playedAt.map { Date(timeIntervalSince1970: TimeInterval($0)) }
        )
    }
}
