import SwiftUI

struct AlbumMoreSections: View {
    let album: Album
    @Binding var originalYear: String?
    @Environment(AppModel.self) private var model
    @State private var extras = AlbumExtras()
    @State private var artists: [Artist] = []
    @State private var albums: [Album] = []

    var body: some View {
        let name = album.artists.first?.name ?? album.artistLine
        VStack(alignment: .leading, spacing: 0) {
            ReleaseShelf(title: "More from \(name)", albums: extras.moreAlbums)
            ReleaseShelf(title: "EPs & Singles from \(name)", albums: extras.epsSingles)
            if !artists.isEmpty {
                SectionHeader(title: "Similar artists")
                HScroller { ForEach(artists) { ArtistCard(artist: $0) } }
            }
            ReleaseShelf(title: "Similar albums", albums: albums, showArtist: true)
        }
        .task(id: album.id) {
            guard let pages = model.pages, let artist = album.artists.first else { return }
            let e = await pages.albumExtras(album)
            extras = e
            originalYear = e.originalYear
            async let a = pages.similarArtists(artist, limit: 12)
            async let b = pages.similarAlbums(artist, excluding: album.id, limit: 12)
            let (sa, sb) = await (a, b)
            artists = sa
            albums = sb.filter { $0.id != album.id }
        }
    }
}

struct ReleaseShelf: View {
    let title: String
    let albums: [Album]
    var showArtist = false

    var body: some View {
        if !albums.isEmpty {
            SectionHeader(title: title)
            HScroller { ForEach(albums) { AlbumCard(album: $0, showArtist: showArtist, width: 150) } }
        }
    }
}
