import Dispatch
import Foundation
import Observation
import os
import QuartzCore

@MainActor
@Observable
final class SleepTimer {
    static let presets: [(Int, String)] = [(15, "15 min"), (30, "30 min"), (45, "45 min"), (60, "1 hour"), (90, "1.5 hours"), (120, "2 hours")]

    private(set) var endsAt: Date?
    private(set) var atTrackEnd = false
    private(set) var remaining = 0
    @ObservationIgnored private(set) var fade: Double = 1
    @ObservationIgnored var changed: (() -> Void)?
    @ObservationIgnored var expired: (() -> Void)?
    @ObservationIgnored private var task: Task<Void, Never>?

    var active: Bool { endsAt != nil || atTrackEnd }

    var label: String? {
        if atTrackEnd { return "END" }
        guard endsAt != nil else { return nil }
        return remaining >= 3600
            ? String(format: "%d:%02d", remaining / 3600, (remaining % 3600) / 60)
            : String(format: "%d:%02d", remaining / 60, remaining % 60)
    }

    var status: String? { atTrackEnd ? "After this track" : label }

    func set(minutes: Int) {
        atTrackEnd = false
        endsAt = Date().addingTimeInterval(Double(minutes) * 60)
        start()
    }

    func setTrackEnd() {
        task?.cancel()
        endsAt = nil
        atTrackEnd = true
        remaining = 0
        fade = 1
        changed?()
    }

    func extend(minutes: Int) {
        guard let e = endsAt else { return set(minutes: minutes) }
        endsAt = e.addingTimeInterval(Double(minutes) * 60)
        update()
    }

    func cancel() {
        task?.cancel()
        task = nil
        endsAt = nil
        atTrackEnd = false
        remaining = 0
        fade = 1
        changed?()
    }

    func consumeTrackEnd() -> Bool {
        guard atTrackEnd else { return false }
        cancel()
        return true
    }

    private func start() {
        task?.cancel()
        update()
        changed?()
        task = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(250))
                guard let self, !Task.isCancelled else { return }
                self.update()
            }
        }
    }

    private func update() {
        guard let e = endsAt else { return }
        let left = max(0, e.timeIntervalSinceNow)
        let secs = Int(left.rounded(.up))
        if secs != remaining { remaining = secs }
        let f = left < 20 ? left / 20 : 1
        if f != fade {
            fade = f
            changed?()
        }
        if left <= 0 {
            expired?()
            cancel()
        }
    }

    static func minutesLabel(_ m: Int) -> String {
        if m < 60 { return "\(m) minute\(m == 1 ? "" : "s")" }
        let h = m / 60, r = m % 60
        if r == 0 { return "\(h) hour\(h == 1 ? "" : "s")" }
        return "\(h)h \(r)m"
    }
}

@MainActor
final class PlaybackAudio {
    let sleep = SleepTimer()
}

/// Bounded, in-memory trace shared by the app and Apolo's worker callbacks.
final class PlaybackTrace: Sendable {
    private struct Buffer: Sendable {
        var entries = Array(repeating: "", count: 4096)
        var next = 0
        var count = 0
    }

    private let started = DispatchTime.now().uptimeNanoseconds
    private let buffer = OSAllocatedUnfairLock(initialState: Buffer())

    func record(_ event: String) {
        let message = String(event.prefix(512))
        buffer.withLock { buffer in
            let ms = (DispatchTime.now().uptimeNanoseconds - started) / 1_000_000
            buffer.entries[buffer.next] = "\(ms) \(message)"
            buffer.next = (buffer.next + 1) % buffer.entries.count
            buffer.count = min(buffer.count + 1, buffer.entries.count)
        }
    }

    func export() throws -> URL {
        let snapshot = buffer.withLock { $0 }
        let start = (snapshot.next + snapshot.entries.count - snapshot.count) % snapshot.entries.count
        let lines = (0..<snapshot.count).map { snapshot.entries[(start + $0) % snapshot.entries.count] }
        let header = "Monochrome Apolo playback trace v1 · relative time in ms"
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("Monochrome-Apolo-Playback.txt")
        try ([header] + lines).joined(separator: "\n").write(to: url, atomically: true, encoding: .utf8)
        return url
    }
}
