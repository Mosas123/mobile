import SwiftUI

private let dim = Color.white.opacity(0.34)
private let gapMs: Int64 = 5_500

@MainActor
enum LyricsCache {
    static var store: [String: Lyrics] = [:]
}

private enum Entry: Identifiable {
    case line(Int, LyricLine, start: Int64, end: Int64)
    case gap(start: Int64, end: Int64)

    var id: String {
        switch self {
        case let .line(i, _, s, _): "l\(i)-\(s)"
        case let .gap(s, _): "g\(s)"
        }
    }
    var start: Int64 {
        switch self {
        case let .line(_, _, s, _), let .gap(s, _): s
        }
    }
    var end: Int64 {
        switch self {
        case let .line(_, _, _, e), let .gap(_, e): e
        }
    }
    var isGap: Bool { if case .gap = self { true } else { false } }

    static func build(_ lines: [LyricLine]) -> [Entry] {
        var out: [Entry] = []
        if let first = lines.first, first.timeMs >= gapMs { out.append(.gap(start: 0, end: first.timeMs)) }
        for (i, line) in lines.enumerated() {
            let next = i + 1 < lines.count ? lines[i + 1].timeMs : .max
            let end = line.endMs > line.timeMs ? line.endMs : next
            out.append(.line(i, line, start: line.timeMs, end: end))
            if line.endMs > 0, next != .max, next - line.endMs >= gapMs { out.append(.gap(start: line.endMs, end: next)) }
        }
        return out
    }
}

struct LyricsPanel: View {
    let track: Track
    @Environment(AppModel.self) private var model
    @State private var loaded: (id: String, lyrics: Lyrics)?

    private var lyrics: Lyrics? { loaded?.id == track.id ? loaded?.lyrics : nil }

    var body: some View {
        ZStack {
            if let lyrics {
                if let synced = lyrics.synced, !synced.isEmpty {
                    SyncedLyrics(lines: synced)
                        .id(track.id)
                } else if let plain = lyrics.plain {
                    ScrollView {
                        Text(plain)
                            .font(.system(size: 22, weight: .semibold))
                            .lineSpacing(10)
                            .foregroundStyle(.white.opacity(0.85))
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 28)
                            .padding(.vertical, 24)
                    }
                    .scrollIndicators(.hidden)
                } else if lyrics.instrumental {
                    MessageState(icon: "music.note", title: "Instrumental", message: "Sit back and enjoy.")
                } else {
                    MessageState(icon: "quote.bubble", title: "No lyrics for this song", message: "lrc.red doesn't have this one yet.")
                }
            } else {
                LoadingState()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .task(id: track.id) {
            let id = track.id
            if let cached = LyricsCache.store[id] {
                loaded = (id, cached)
                return
            }
            loaded = nil
            let l = await model.data.lyrics(for: track)
            guard !Task.isCancelled, id == track.id else { return }
            if l.synced != nil || l.plain != nil || l.instrumental { LyricsCache.store[id] = l }
            loaded = (id, l)
        }
    }
}

private struct SyncedLyrics: View {
    let lines: [LyricLine]
    @Environment(PlayerEngine.self) private var player
    @State private var entries: [Entry] = []
    @State private var active = -1
    @State private var lastDrag: Date = .distantPast
    @State private var dragging = false
    @State private var settled = false

    private var wordSynced: Bool { lines.contains { !$0.words.isEmpty } }

    var body: some View {
        let userScrolling = dragging || Date.now.timeIntervalSince(lastDrag) < 3
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(entries.enumerated()), id: \.element.id) { i, entry in
                        let distance = active < 0 ? i + 1 : abs(i - active)
                        switch entry {
                        case let .line(_, line, start, _):
                            LineItem(line: line, isActive: i == active, distance: userScrolling ? 0 : distance, wordSynced: wordSynced) {
                                lastDrag = .distantPast
                                player.seek(to: Double(start))
                            }
                            .id(entry.id)
                        case let .gap(start, end):
                            GapDots(start: start, end: end, active: i == active)
                                .id(entry.id)
                        }
                    }
                    Text("Lyrics from lrc.red")
                        .mono(.labelMedium)
                        .foregroundStyle(.white.opacity(0.4))
                        .padding(.horizontal, 12)
                        .padding(.vertical, 28)
                }
                .padding(.horizontal, 12)
                .padding(.top, 24)
                .padding(.bottom, 360)
            }
            .scrollIndicators(.hidden)
            .mask(LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black, location: 0.06), .init(color: .black, location: 0.9), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom))
            .modifier(ScrollDragTracker(dragging: $dragging, lastDrag: $lastDrag))
            .background {
                TimelineView(.animation(minimumInterval: 1.0 / 30, paused: !player.isPlaying)) { _ in
                    Color.clear.onChange(of: activeIndex(player.positionMs()), initial: true) { _, a in
                        withAnimation(.spring(ratio: 0.85, stiffness: 200)) { active = a }
                    }
                }
            }
            .onChange(of: active) { _, a in scroll(proxy, to: a) }
            .onChange(of: dragging) { _, d in
                guard !d else { return }
                Task {
                    try? await Task.sleep(for: .seconds(3.05))
                    if !dragging { scroll(proxy, to: active) }
                }
            }
        }
        .onAppear { if entries.isEmpty { entries = Entry.build(lines) } }
    }

    private func scroll(_ proxy: ScrollViewProxy, to index: Int) {
        guard index >= 0, index < entries.count, !dragging, Date.now.timeIntervalSince(lastDrag) >= 3 else { return }
        let id = entries[index].id
        if !settled {
            settled = true
            proxy.scrollTo(id, anchor: UnitPoint(x: 0, y: 0.24))
        } else {
            withAnimation(.spring(ratio: 1, stiffness: 90)) {
                proxy.scrollTo(id, anchor: UnitPoint(x: 0, y: 0.24))
            }
        }
    }

    private func activeIndex(_ pos: Double) -> Int {
        let p = Int64(pos) + 120
        var a = -1
        for (i, e) in entries.enumerated() {
            guard e.start <= p else { break }
            if e.isGap && p >= e.end { continue }
            a = i
        }
        return a
    }
}

private struct ScrollDragTracker: ViewModifier {
    @Binding var dragging: Bool
    @Binding var lastDrag: Date

    func body(content: Content) -> some View {
        if #available(iOS 18.0, *) {
            content.onScrollPhaseChange { _, phase in
                let interacting = phase == .interacting || phase == .decelerating
                if interacting { lastDrag = .now }
                if dragging != interacting { dragging = interacting }
            }
        } else {
            content.simultaneousGesture(
                DragGesture(minimumDistance: 8)
                    .onChanged { _ in
                        lastDrag = .now
                        if !dragging { dragging = true }
                    }
                    .onEnded { _ in
                        lastDrag = .now
                        dragging = false
                    }
            )
        }
    }
}

private struct LineItem: View {
    let line: LyricLine
    let isActive: Bool
    let distance: Int
    let wordSynced: Bool
    let onTap: () -> Void
    @Environment(PlayerEngine.self) private var player

    var body: some View {
        let fade = isActive || distance == 0 ? 1 : 0.75 - Double(min(distance, 4)) * 0.1
        TimelineView(.animation(paused: !(isActive && player.isPlaying))) { _ in
            let pos = player.positionMs()
            VStack(alignment: line.alignEnd ? .trailing : .leading, spacing: 6) {
                if !line.words.isEmpty {
                    WordFlow(words: line.words, size: 30, weight: .bold, tracking: -0.4, lineHeight: 38, alignEnd: line.alignEnd, lit: isActive, pos: pos)
                } else if !line.text.trimmingCharacters(in: .whitespaces).isEmpty {
                    Text(line.text)
                        .font(.system(size: 30, weight: .bold))
                        .tracking(-0.4)
                        .lineSpacing(4)
                        .foregroundStyle(isActive ? .white : wordSynced ? dim : .white.opacity(0.4))
                        .animation(.easeInOut(duration: 0.4), value: isActive)
                        .multilineTextAlignment(line.alignEnd ? .trailing : .leading)
                }
                if !line.background.isEmpty {
                    WordFlow(words: line.background, size: 20, weight: .semibold, tracking: 0, lineHeight: 26, alignEnd: line.alignEnd, lit: isActive, pos: pos, litScale: 0.85)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: line.alignEnd ? .trailing : .leading)
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .contentShape(RoundedRectangle(cornerRadius: 14))
        .onTapGesture(perform: onTap)
        .scaleEffect(isActive ? 1 : 0.95, anchor: line.alignEnd ? .trailing : .leading)
        .opacity(fade)
        .animation(.easeInOut(duration: 0.45), value: fade)
    }
}

private struct WordFlow: View {
    let words: [LyricWord]
    let size: CGFloat
    let weight: Font.Weight
    let tracking: CGFloat
    let lineHeight: CGFloat
    let alignEnd: Bool
    let lit: Bool
    let pos: Double
    var litScale: Double = 1

    var body: some View {
        FlowLayout(alignEnd: alignEnd, lineHeight: lineHeight) {
            ForEach(Array(groups.enumerated()), id: \.offset) { _, group in
                HStack(spacing: 0) {
                    ForEach(Array(group.enumerated()), id: \.offset) { _, w in
                        LitWord(word: w, font: .system(size: size, weight: weight), tracking: tracking, lit: lit, litScale: litScale, pos: pos)
                    }
                }
            }
        }
    }

    private var groups: [[LyricWord]] {
        var out: [[LyricWord]] = []
        var cur: [LyricWord] = []
        for w in words {
            cur.append(w)
            if w.text.hasSuffix(" ") {
                out.append(cur)
                cur = []
            }
        }
        if !cur.isEmpty { out.append(cur) }
        return out
    }
}

private struct LitWord: View {
    let word: LyricWord
    let font: Font
    let tracking: CGFloat
    let lit: Bool
    let litScale: Double
    let pos: Double

    var body: some View {
        let span = Double(max(word.endMs - word.startMs, 1))
        let p = min(max((pos - Double(word.startMs)) / span, 0), 1)
        let label = Text(word.text).font(font).tracking(tracking)
        label
            .foregroundStyle(dim)
            .overlay {
                label
                    .foregroundStyle(.white)
                    .mask {
                        GeometryReader { g in
                            let edge: CGFloat = 22
                            let x = (g.size.width + edge) * p
                            LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing)
                                .frame(width: edge)
                                .offset(x: x - edge)
                                .background(alignment: .leading) {
                                    Rectangle().frame(width: max(0, x - edge))
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                        }
                    }
                    .opacity(lit ? litScale : 0)
                    .animation(.easeOut(duration: lit ? 0.12 : 0.6), value: lit)
            }
            .offset(y: lit ? -2.5 * p : 0)
            .animation(.easeOut(duration: 0.3), value: lit)
    }
}

struct FlowLayout: Layout {
    var alignEnd = false
    var lineHeight: CGFloat = 0
    var spacing: CGFloat = 0

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = arrange(width: proposal.width ?? .infinity, subviews: subviews)
        let width = rows.map(\.width).max() ?? 0
        let height = rows.reduce(0) { $0 + $1.height }
        return CGSize(width: proposal.width.map { min($0, width) } ?? width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in arrange(width: bounds.width, subviews: subviews) {
            var x = alignEnd ? bounds.maxX - row.width : bounds.minX
            for i in row.items {
                let size = subviews[i].sizeThatFits(.unspecified)
                subviews[i].place(at: CGPoint(x: x, y: y + (row.height - size.height) / 2), proposal: .unspecified)
                x += size.width + spacing
            }
            y += row.height
        }
    }

    private struct Row {
        var items: [Int] = []
        var width: CGFloat = 0
        var height: CGFloat = 0
    }

    private func arrange(width: CGFloat, subviews: Subviews) -> [Row] {
        var rows: [Row] = []
        var row = Row()
        for (i, s) in subviews.enumerated() {
            let size = s.sizeThatFits(.unspecified)
            if !row.items.isEmpty, row.width + spacing + size.width > width {
                rows.append(row)
                row = Row()
            }
            row.width += (row.items.isEmpty ? 0 : spacing) + size.width
            row.height = max(row.height, size.height, lineHeight)
            row.items.append(i)
        }
        if !row.items.isEmpty { rows.append(row) }
        return rows
    }
}

private struct GapDots: View {
    let start: Int64
    let end: Int64
    let active: Bool
    @Environment(PlayerEngine.self) private var player

    var body: some View {
        if active {
            TimelineView(.animation(paused: !player.isPlaying)) { _ in
                let pos = player.positionMs()
                let p = min(max((pos - Double(start)) / Double(max(end - start, 1)), 0), 1)
                let breathe = 1 + 0.12 * sin(pos / 260)
                HStack(spacing: 10) {
                    ForEach(0..<3, id: \.self) { i in
                        let local = min(max(p * 3 - Double(i), 0), 1)
                        Circle()
                            .fill(.white)
                            .frame(width: 14, height: 14)
                            .opacity(0.3 + 0.7 * local)
                            .scaleEffect(breathe * (0.85 + 0.15 * local))
                    }
                }
                .padding(18)
            }
            .transition(.opacity.animation(.easeInOut(duration: 0.3)).combined(with: .scale(scale: 0.5, anchor: .leading)))
        }
    }
}
