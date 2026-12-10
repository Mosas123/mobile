import Foundation
import Network
import Observation
import UIKit

enum CollectionDownload: Equatable {
    case none
    case active(Double)
    case partial(Int, Int)
    case done
}

@MainActor
@Observable
final class DownloadStore {
    private(set) var content = DownloadsContent()
    private(set) var progress: [String: Double] = [:]
    private(set) var reachable = true
    private var index: [String: DownloadEntry] = [:]
    @ObservationIgnored private let data: MonoData
    @ObservationIgnored private let monitor = NWPathMonitor()
    @ObservationIgnored private var background: UIBackgroundTaskIdentifier = .invalid

    init(data: MonoData) {
        self.data = data
        monitor.pathUpdateHandler = { [weak self] path in
            let ok = path.status == .satisfied
            Task { @MainActor in
                guard let self, self.reachable != ok else { return }
                self.reachable = ok
            }
        }
        monitor.start(queue: DispatchQueue(label: "st.monochrome.path"))
    }

    var offline: Bool { content.offline || !reachable }
    var offlineMode: Bool { content.offline }
    var entries: [DownloadEntry] { content.entries }
    var done: [DownloadEntry] {
        content.entries.enumerated().filter { $0.element.state == .done }
            .sorted { (Int($0.element.addedAt.timeIntervalSince1970), $1.offset) > (Int($1.element.addedAt.timeIntervalSince1970), $0.offset) }
            .map(\.element)
    }
    var pending: [DownloadEntry] { content.entries.filter { $0.state != .done } }
    var active: Bool { content.entries.contains { $0.state == .queued || $0.state == .running } }

    func load() { apply(data.downloads()) }

    func apply(_ c: DownloadsContent) {
        guard c.revision >= content.revision else { return }
        content = c
        index = Dictionary(c.entries.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        progress = progress.filter { index[$0.key]?.state == .running }
        holdBackground(active)
    }

    func apply(_ p: DownloadProgress) {
        guard index[p.trackId] != nil else { return }
        let f = p.fraction
        if abs((progress[p.trackId] ?? -1) - f) >= 0.01 || f >= 1 { progress[p.trackId] = f }
    }

    func entry(_ id: String) -> DownloadEntry? { index[id] }
    func isDownloaded(_ id: String) -> Bool { index[id]?.state == .done }
    func canPlay(_ track: Track) -> Bool { track.playable && !MenuStore.shared.hides(track) && (!offline || isDownloaded(track.id)) }

    func status(_ tracks: [Track]) -> CollectionDownload {
        let playable = tracks.filter(\.playable)
        guard !playable.isEmpty else { return .none }
        let known = playable.compactMap { index[$0.id] }
        if known.contains(where: { $0.state == .queued || $0.state == .running }) {
            let sum = known.reduce(0.0) { acc, e in
                acc + (e.state == .done ? 1 : e.state == .running ? (progress[e.id] ?? 0) : 0)
            }
            return .active(sum / Double(playable.count))
        }
        let finished = known.filter { $0.state == .done }.count
        if finished == playable.count { return .done }
        return finished > 0 ? .partial(finished, playable.count) : .none
    }

    func download(_ tracks: [Track]) { run(.add(tracks.filter { $0.playable && index[$0.id]?.state != .done })) }
    func cancel(_ ids: [String]) { run(.cancel(ids)) }
    func remove(_ ids: [String]) { run(.remove(ids)) }
    func removeAll() { run(.removeAll) }
    func retry(_ ids: [String]) { run(.retry(ids)) }
    func setOffline(_ on: Bool) { run(.setOffline(on)) }
    func setQuality(_ q: StreamQuality?) { run(.setQuality(q)) }
    func setDownloadLiked(_ on: Bool) { run(.setDownloadLiked(on)) }

    func cancelOrRemove(_ tracks: [Track]) {
        let ids = tracks.map(\.id).filter { index[$0] != nil }
        let unfinished = ids.filter { index[$0]?.state != .done }
        if unfinished.isEmpty { remove(ids) } else { cancel(unfinished) }
    }

    private func run(_ c: DownloadCommand) {
        data.perform(c)
        apply(data.downloads())
    }

    private func holdBackground(_ on: Bool) {
        if on, background == .invalid {
            background = UIApplication.shared.beginBackgroundTask(withName: "downloads") { [weak self] in
                MainActor.assumeIsolated { self?.holdBackground(false) }
            }
        } else if !on, background != .invalid {
            UIApplication.shared.endBackgroundTask(background)
            background = .invalid
        }
    }
}

func formatBytes(_ bytes: Int64) -> String {
    let f = ByteCountFormatter()
    f.countStyle = .file
    f.allowsNonnumericFormatting = false
    return f.string(fromByteCount: bytes)
}
