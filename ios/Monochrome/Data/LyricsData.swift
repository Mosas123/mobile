import Foundation
import MonochromeCore

extension CoreData {
    func translatedLyrics(for track: Track) async -> Lyrics {
        Lyrics(await core.lyrics().translate(track: .init(track)))
    }

    func romanizedLyrics(for track: Track) async -> Lyrics {
        Lyrics(await core.lyrics().romanize(track: .init(track)))
    }

    func lyricsOffset(trackId: String) -> Int64 {
        core.lyrics().offset(trackId: trackId)
    }

    func setLyricsOffset(_ ms: Int64, trackId: String) {
        core.lyrics().setOffset(trackId: trackId, offsetMs: ms)
    }

    func exportLyrics(for track: Track, lrc: Bool) -> (filename: String, content: String)? {
        core.lyrics().export(track: .init(track), format: lrc ? .lrc : .plain).map { ($0.filename, $0.content) }
    }
}

extension Lyrics {
    init(_ l: MonochromeCore.Lyrics) {
        let word = { (w: MonochromeCore.LyricWord) in LyricWord(startMs: w.startMs, endMs: w.endMs, text: w.text) }
        let line = { (l: MonochromeCore.LyricLine) in
            LyricLine(timeMs: l.timeMs, text: l.text, endMs: l.endMs, words: l.words.map(word), background: l.background.map(word), alignEnd: l.alignEnd, translation: l.translation, romanized: l.romanized)
        }
        self.init(synced: l.synced?.map(line), plain: l.plain, instrumental: l.instrumental, plainLines: l.plainLines.map(line), source: l.source)
    }
}
