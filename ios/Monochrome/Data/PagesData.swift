import Foundation
import MonochromeCore

struct SocialLink: Hashable, Sendable {
    var service: String
    var label: String
    var url: String
    var text: String
    var primary: Bool
}

struct ArtistExtras: Sendable {
    var bio: String?
    var bioSource: String?
    var links: [SocialLink] = []
    var popularity: Int?
}

struct AlbumExtras: Sendable {
    var moreAlbums: [Album] = []
    var epsSingles: [Album] = []
    var originalYear: String?
}

struct CatalogPlaylist: Hashable, Identifiable, Sendable {
    var id: String
    var title: String
    var description: String?
    var artwork: String?
    var trackCount: Int?
}

struct EditorPick: Hashable, Identifiable, Sendable {
    var kind: String
    var id: String
    var title: String
    var subtitle: String
    var artwork: String?
    var explicit: Bool
    var year: String?
}

struct Discography: Sendable {
    var albums: [Album] = []
    var eps: [Album] = []
    var singles: [Album] = []
}

protocol PagesData: AnyObject, Sendable {
    func albumExtras(_ album: Album) async -> AlbumExtras
    func similarArtists(_ artist: ArtistRef, limit: Int) async -> [Artist]
    func similarAlbums(_ artist: ArtistRef, excluding: String?, limit: Int) async -> [Album]
    func artistExtras(id: String, name: String) async -> ArtistExtras
    func artistTracks(id: String, name: String, count: Int) async throws -> (tracks: [Track], hasMore: Bool)
    func discography(_ artistId: String) async throws -> Discography
    func releaseTracks(_ albums: [Album]) async -> [Track]
    func searchFull(_ query: String) async throws -> (SearchResults, [CatalogPlaylist])
    func searchTracks(_ query: String, limit: Int) async throws -> [Track]
    func searchAlbums(_ query: String, limit: Int) async throws -> [Album]
    func searchArtists(_ query: String, limit: Int) async throws -> [Artist]
    func track(_ id: String) async throws -> Track
    func editorsPicks() async throws -> [EditorPick]
    func resolvePick(_ pick: EditorPick) async -> String?
}

extension CoreData: PagesData {
    func albumExtras(_ album: Album) async -> AlbumExtras {
        let e = await core.albumExtras(album: .init(album))
        return AlbumExtras(moreAlbums: e.moreAlbums.map(Album.init), epsSingles: e.epsSingles.map(Album.init), originalYear: e.originalYear)
    }

    func similarArtists(_ artist: ArtistRef, limit: Int) async -> [Artist] {
        await core.similarArtistsFor(artist: .init(artist), limit: UInt32(limit)).map(Artist.init)
    }

    func similarAlbums(_ artist: ArtistRef, excluding: String?, limit: Int) async -> [Album] {
        await core.similarAlbumsFor(artist: .init(artist), excludeAlbum: excluding, limit: UInt32(limit)).map(Album.init)
    }

    func artistExtras(id: String, name: String) async -> ArtistExtras {
        let e = await core.artistExtras(id: id, name: name)
        return ArtistExtras(
            bio: e.bio, bioSource: e.bioSource,
            links: e.links.map { SocialLink(service: $0.service, label: $0.label, url: $0.url, text: $0.text, primary: $0.primary) },
            popularity: e.popularity.map(Int.init)
        )
    }

    func artistTracks(id: String, name: String, count: Int) async throws -> (tracks: [Track], hasMore: Bool) {
        let p = try await pagesMapped { try await self.core.artistTracks(id: id, name: name, count: UInt32(count)) }
        return (p.tracks.map(Track.init), p.hasMore)
    }

    func discography(_ artistId: String) async throws -> Discography {
        let d = try await pagesMapped { try await self.core.discography(artistId: artistId) }
        return Discography(albums: d.albums.map(Album.init), eps: d.eps.map(Album.init), singles: d.singles.map(Album.init))
    }

    func releaseTracks(_ albums: [Album]) async -> [Track] {
        await core.releaseTracks(albums: albums.map(MonochromeCore.Album.init)).map(Track.init)
    }

    func searchFull(_ query: String) async throws -> (SearchResults, [CatalogPlaylist]) {
        let f = try await pagesMapped { try await self.core.searchFull(query: query) }
        let r = f.results
        return (
            SearchResults(top: r.top.map(TopResult.init), tracks: r.tracks.map(Track.init), albums: r.albums.map(Album.init), artists: r.artists.map(Artist.init)),
            f.playlists.map { CatalogPlaylist(id: $0.id, title: $0.title, description: $0.description, artwork: $0.artwork, trackCount: $0.trackCount.map(Int.init)) }
        )
    }

    func searchTracks(_ query: String, limit: Int) async throws -> [Track] {
        try await pagesMapped { try await self.core.searchTracks(query: query, limit: UInt32(limit)) }.map(Track.init)
    }

    func searchAlbums(_ query: String, limit: Int) async throws -> [Album] {
        try await pagesMapped { try await self.core.searchAlbums(query: query, limit: UInt32(limit)) }.map(Album.init)
    }

    func searchArtists(_ query: String, limit: Int) async throws -> [Artist] {
        try await pagesMapped { try await self.core.searchArtists(query: query, limit: UInt32(limit)) }.map(Artist.init)
    }

    func track(_ id: String) async throws -> Track {
        Track(try await pagesMapped { try await self.core.track(id: id) })
    }

    func editorsPicks() async throws -> [EditorPick] {
        try await pagesMapped { try await self.core.editorsPicks() }.map {
            EditorPick(kind: $0.kind, id: $0.id, title: $0.title, subtitle: $0.subtitle, artwork: $0.artwork, explicit: $0.explicit, year: $0.year)
        }
    }

    func resolvePick(_ pick: EditorPick) async -> String? {
        await core.resolvePick(pick: MonochromeCore.EditorPick(
            kind: pick.kind, id: pick.id, title: pick.title, subtitle: pick.subtitle, artwork: pick.artwork, explicit: pick.explicit, year: pick.year
        ))
    }

    private func pagesMapped<T>(_ work: () async throws -> T) async throws -> T {
        do { return try await work() } catch let e as CoreError {
            switch e {
            case .SessionRequired: throw MonoError.session
            case .Api(let m), .Network(let m), .Malformed(let m), .Internal(let m): throw MonoError.server(m)
            }
        }
    }
}

extension AppModel {
    var pages: PagesData? { data as? PagesData }
}
