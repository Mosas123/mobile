import SwiftUI

extension AppModel {
    func startRadio(_ seeds: [Track], title: String, type: String) {
        guard seeds.contains(where: \.playable) else { return router.showToast("Could not start infinite radio: No tracks found") }
        player.startRadio(seeds, name: radioName(title))
        router.showToast("Started radio based on \(type): \(title)")
    }

    func startRadio(kind: ItemKind, id: String, title: String) {
        router.showToast("Starting radio…")
        Task {
            do { startRadio(try await data.radioSeeds(kind: kind, id: id), title: title, type: kind.rawValue) } catch {
                router.showToast("Could not start infinite radio: No tracks found")
            }
        }
    }
}

struct RadioLoadingLabel: View {
    var size: MonoTextStyle = .bodySmall

    var body: some View {
        HStack(spacing: 6) {
            ProgressView().controlSize(.mini).tint(.white.opacity(0.7))
            Text("Finding more songs for you...").mono(size).foregroundStyle(.white.opacity(0.6)).lineLimit(1)
        }
    }
}

struct RadioMixButtons: View {
    let kind: ItemKind
    var id = ""
    let title: String
    var tracks: [Track]?
    var mix: String?
    @Environment(AppModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        IconButton(icon: "dot.radiowaves.left.and.right", size: 22, color: Mono.muted, frame: 48) {
            if let tracks { model.startRadio(tracks, title: title, type: kind.rawValue) } else { model.startRadio(kind: kind, id: id, title: title) }
        }
        .accessibilityLabel("Radio")
        if let mix {
            IconButton(icon: "square.stack.3d.down.right", size: 22, color: Mono.muted, frame: 48) { router.open(.mix(mix)) }
                .accessibilityLabel("Mix")
        }
    }
}

struct MixScreen: View {
    let id: String
    @Environment(AppModel.self) private var model
    @Environment(LibraryStore.self) private var library
    @Environment(\.dismiss) private var dismiss
    @State private var state: Loadable<MixPage> = .loading
    @State private var attempt = 0

    var body: some View {
        Group {
            switch state {
            case .loading: LoadingState().frame(maxWidth: .infinity, maxHeight: .infinity)
            case .failed(let m):
                MessageState(icon: "wifi.exclamationmark", title: "Could not load mix details.", message: m, action: "Retry") { attempt += 1 }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            case .ready(let page): MixContent(page: page)
            }
        }
        .overlay(alignment: .topLeading) {
            if case .ready = state {} else {
                IconButton(icon: "chevron.left", size: 18, frame: 44, glass: true) { dismiss() }.padding(.leading, 4)
            }
        }
        .background(Mono.black)
        .hideNavBar()
        .task(id: attempt) {
            if case .ready = state { return }
            state = .loading
            let ref = library.state.saved.first { $0.kind == .mix && $0.id == id }
            do { state = .ready(try await model.data.mix(id, title: ref?.title, subtitle: ref?.subtitle)) } catch {
                state = .failed(error.localizedDescription)
            }
        }
    }
}

private struct MixContent: View {
    let page: MixPage
    @Environment(LibraryStore.self) private var library
    @Environment(PlayerEngine.self) private var player
    @Environment(Router.self) private var router
    @Environment(\.topInset) private var top
    @State private var accent: Color

    init(page: MixPage) {
        self.page = page
        _accent = State(initialValue: AccentExtractor.cached(page.mix.cover) ?? Mono.defaultAccent)
    }

    var body: some View {
        let mix = page.mix
        let saved = library.isSaved(ref: mix.id)
        DetailScaffold(title: mix.title, tint: accent, threshold: 520) {
            LazyVStack(alignment: .leading, spacing: 0) {
                MixHeader(page: page, accent: accent)
                DetailActions(tracks: page.tracks, from: mix.title, leading: AnyView(HStack(spacing: 0) {
                    Button {
                        library.setSaved(ItemRef(kind: .mix, id: mix.id, title: mix.title, subtitle: mix.subtitle, artwork: mix.cover, count: page.tracks.count), saved: !saved)
                        router.showToast(saved ? "Removed from Library" : "Saved to Library")
                    } label: {
                        Image(systemName: saved ? "checkmark.circle.fill" : "plus.circle")
                            .font(.system(size: 26))
                            .foregroundStyle(saved ? accent : Mono.muted)
                            .contentTransition(.symbolEffect(.replace))
                            .frame(width: 48, height: 48)
                    }
                    .buttonStyle(PressStyle(scale: 0.85))
                    .accessibilityLabel(saved ? "Remove mix from Library" : "Save mix to Library")
                    DownloadButton(tracks: page.tracks, size: 26, tint: accent)
                }))
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
                ForEach(Array(page.tracks.enumerated()), id: \.element.id) { i, t in
                    TrackRow(track: t, lead: .art) { player.play(page.tracks, start: i, from: mix.title) }
                }
                Color.clear.frame(height: 24)
            }
        }
        .modifier(ExtractedAccent(url: mix.cover, accent: $accent))
        .onAppear { library.recordRecent(.mix, id: mix.id, title: mix.title, subtitle: mix.subtitle, artwork: mix.cover) }
    }
}

private struct MixHeader: View {
    let page: MixPage
    let accent: Color
    @Environment(\.topInset) private var top

    var body: some View {
        let mix = page.mix
        let total = page.tracks.reduce(Int64(0)) { $0 + $1.durationMs }
        VStack(spacing: 0) {
            GeometryReader { g in
                let side = g.size.width * 0.68
                Artwork(url: mix.cover, radius: 8, circle: mix.kind == "artist", pixels: 900)
                    .frame(width: side, height: side)
                    .shadow(color: accent.opacity(0.45), radius: 24, y: 8)
                    .pullGrow(rest: top + 64)
                    .frame(maxWidth: .infinity)
            }
            .aspectRatio(1 / 0.68, contentMode: .fit)
            .padding(.bottom, 24)
            Text(mix.title).mono(.headlineMedium).foregroundStyle(Mono.text).multilineTextAlignment(.center).lineLimit(3)
            if !mix.subtitle.isEmpty {
                Text(mix.subtitle).mono(.titleMedium).foregroundStyle(accent).multilineTextAlignment(.center).lineLimit(2).padding(.top, 6)
            }
            Text(["Mix", plural(page.tracks.count, "song"), total > 0 ? formatMinutes(total) : nil].compactMap { $0 }.joined(separator: " · "))
                .mono(.bodyMedium).foregroundStyle(Mono.muted).padding(.top, 4)
        }
        .padding(.horizontal, 24)
        .padding(.top, top + 64)
        .padding(.bottom, 8)
        .frame(maxWidth: .infinity)
        .background {
            ZStack {
                SoftCover(url: mix.cover).opacity(0.9)
                LinearGradient(colors: [accent.opacity(0.55), .black.opacity(0.7), .black], startPoint: .top, endPoint: .bottom)
            }.stretchy()
        }
    }
}
