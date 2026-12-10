import Foundation
import Observation

struct Shelf<T: Sendable>: Sendable {
    var items: [T] = []
    var loading = false
    var failed = false
    var at: Date = .distantPast
}

struct ExploreShelves: Sendable {
    var newAlbums = Shelf<Album>(loading: true)
    var tracks = Shelf<Track>(loading: true)
    var albums = Shelf<Album>(loading: true)
}

@MainActor
@Observable
final class HomeFeedStore {
    private(set) var songs = Shelf<Track>()
    private(set) var albums = Shelf<Album>()
    private(set) var artists = Shelf<Artist>()
    private(set) var genres: [Genre] = []
    private(set) var explore: [String: ExploreShelves] = [:]
    private let data: MonoData
    @ObservationIgnored private var revision: UInt64 = 0

    init(data: MonoData) {
        self.data = data
    }

    func load() { apply(data.home()) }

    func apply(_ c: HomeContent) {
        guard c.revision >= revision else { return }
        revision = c.revision
        songs = c.songs
        albums = c.albums
        artists = c.artists
        genres = c.genres
        explore = c.explore
    }

    private func run(_ c: HomeCommand) {
        data.perform(c)
        apply(data.home())
    }

    func ensure() { run(.ensure) }
    func refreshSongs() { run(.refreshSongs) }
    func refreshAlbums() { run(.refreshAlbums) }
    func refreshArtists() { run(.refreshArtists) }
    func ensureGenres() { run(.ensureGenres) }
    func ensureExplore(_ genre: String?, force: Bool = false) { run(.ensureExplore(genre ?? "", force: force)) }
}
