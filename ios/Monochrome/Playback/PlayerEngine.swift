import ApoloEngine
import AVFoundation
import MediaPlayer
import Observation
import QuartzCore
import UIKit

enum QueueSource: String, Sendable { case context, queue, auto }
enum RepeatMode: Sendable { case off, all, one }

struct QueueItem: Identifiable, Equatable, Sendable {
    let id = UUID()
    var track: Track
    var source: QueueSource
    var from: String?
    var seq: Int
}

@MainActor
@Observable
final class PlayerEngine {
    private(set) var items: [QueueItem] = []
    private(set) var index = 0
    private(set) var playWhenReady = false
    private(set) var isPlaying = false
    private(set) var buffering = false
    private(set) var shuffle = false
    private(set) var repeatMode: RepeatMode = .off
    private(set) var durationMs: Int64 = 0
    private(set) var bufferedMs: Int64 = 0
    private(set) var error: String?
    private(set) var radio: RadioState?
    private(set) var radioLoading = false
    private(set) var stream: StreamInfo?
    private(set) var probe: AudioProbe?
    private(set) var ended = false
    private var anchorMs: Double = 0
    private var anchorTime: CFTimeInterval = CACurrentMediaTime()
    private var anchorRate: Double = 0

    @ObservationIgnored private let data: MonoData
    @ObservationIgnored private let library: LibraryStore
    @ObservationIgnored private let downloads: DownloadStore
    @ObservationIgnored private var decoder = PlayerEngine.makeDecoder()
    @ObservationIgnored private var prepareTask: Task<Void, Never>?
    @ObservationIgnored private var observerTask: Task<Void, Never>?
    @ObservationIgnored private var loadGeneration = 0
    @ObservationIgnored private var hasLoadedTrack = false
    @ObservationIgnored private var playbackState: PlaybackState = .idle
    @ObservationIgnored private let trace = PlaybackTrace()
    @ObservationIgnored private var lastClockSample: (time: CFTimeInterval, position: Double)?
    @ObservationIgnored private var nextClockSample: CFTimeInterval = 0
    @ObservationIgnored private var lastLoadingClock: TimeInterval?
    @ObservationIgnored private var nextSourceTask: Task<Void, Never>?
    @ObservationIgnored private var nextSourceID: UUID?
    @ObservationIgnored private var nextSource: (id: UUID, quality: StreamQuality, info: StreamInfo, engine: ApoloEngine, time: CFTimeInterval)?
    @ObservationIgnored private var qualityUpgradeTask: Task<Void, Never>?
    @ObservationIgnored private var stagedDecoder: ApoloEngine?
    @ObservationIgnored private var autoTask: Task<Void, Never>?
    @ObservationIgnored private var autoFailedFor: String?
    @ObservationIgnored private var streams: [String: StreamInfo] = [:]
    @ObservationIgnored private var retries: [String: Int] = [:]
    @ObservationIgnored private var reported: Set<String> = []
    @ObservationIgnored private var nextSeq = 1_000_000
    @ObservationIgnored private var nowPlayingArtworkURL: String?
    @ObservationIgnored private var nowPlayingArtwork: MPMediaItemArtwork?
    let audio = PlaybackAudio()

    init(data: MonoData, library: LibraryStore, downloads: DownloadStore) {
        self.data = data
        self.library = library
        self.downloads = downloads
        wireDiagnostics(decoder, role: "active")
        trace.record("app.session engine=40150e7f ffmpeg=1888b40e route=ffmpeg prefetch=adaptive")
        observe()
        setupAudio()
        RemoteCommands.install(self)
    }

    private static func makeDecoder() -> ApoloEngine {
        ApoloEngine(
            managesSystemMediaControls: false,
            managesAudioSession: false,
            requiresFFmpeg: true,
            prefetchRemoteRanges: true,
            expandedRemotePrefetch: true
        )
    }

    private func wireDiagnostics(_ engine: ApoloEngine, role: String) {
        let trace = self.trace
        engine.setDiagnosticHandler { event in
            trace.record("engine.\(role) " + event)
        }
    }

    private static let dolbySample = Track(
        id: "qa:dolby-channel-id",
        title: "Dolby Atmos Channel ID",
        artists: [ArtistRef(id: "qa:dolby", name: "Dolby Laboratories")],
        durationMs: 0
    )
    private static let dolbySampleURL = URL(string: "https://ott.dolby.com/OnDelKits/DDP/Dolby_Digital_Plus_Online_Delivery_Kit_v1.4.1/Test_Signals/muxed_streams/MP4/Example/ChID_voices_1280x720p_25fps_h264_6ch_640kbps_ddp_joc.mp4")

    func playDolbySample() {
        play([Self.dolbySample], from: "Playback Diagnostics")
    }

    func exportPlaybackTrace() throws -> URL {
        try trace.export()
    }

    func markAudioCut() {
        trace.record("app.audioCut generation=\(loadGeneration) positionMs=\(Int(positionMs()))")
    }

    var current: QueueItem? { items.indices.contains(index) ? items[index] : nil }
    var currentTrack: Track? { current?.track }
    var active: Bool { current != nil }
    var currentFrom: String? { current?.from }
    var currentSource: QueueSource { current?.source ?? .context }
    var hasNext: Bool { nextIndex != nil }
    var hasPrevious: Bool { previousIndex != nil }
    var upcoming: [(offset: Int, item: QueueItem)] {
        items.indices.contains(index + 1) ? (index + 1..<items.count).map { ($0, items[$0]) } : []
    }

    private var nextIndex: Int? {
        unblocked(from: index, step: 1, wrap: repeatMode == .all)
    }

    private var previousIndex: Int? {
        unblocked(from: index, step: -1, wrap: repeatMode == .all && items.count > 1)
    }

    var previousTrack: Track? { previousIndex.map { items[$0].track } }
    var nextTrack: Track? { nextIndex.map { items[$0].track } }

    func positionMs(at time: CFTimeInterval = CACurrentMediaTime()) -> Double {
        let p = anchorMs + (time - anchorTime) * 1000 * anchorRate
        return min(max(0, p), Double(max(durationMs, 1)))
    }

    private func setAnchor(_ ms: Double, rate: Double) {
        anchorMs = ms
        anchorTime = CACurrentMediaTime()
        anchorRate = rate
    }

    private func seq() -> Int {
        nextSeq += 1
        return nextSeq
    }

    func startRadio(_ seeds: [Track], name: String) {
        let playable = seeds.filter(downloads.canPlay)
        guard !playable.isEmpty else { return }
        play(Array(playable.prefix(5)), from: name, radio: RadioState(name: name, seeds: playable))
    }

    func play(_ tracks: [Track], start: Int = 0, shuffle: Bool = false, from: String? = nil, radio: RadioState? = nil) {
        let playable = tracks.filter(downloads.canPlay)
        guard !playable.isEmpty else { return }
        let startId = tracks.indices.contains(start) ? tracks[start].id : nil
        let queued = upcoming.map(\.item).filter { $0.source == .queue }
        var list = playable.enumerated().map { QueueItem(track: $0.element, source: .context, from: from, seq: $0.offset) }
        var startIndex = max(0, list.firstIndex { $0.track.id == startId } ?? 0)
        if shuffle {
            startIndex = Int.random(in: list.indices)
            let first = list.remove(at: startIndex)
            list = [first] + list.shuffled()
            startIndex = 0
        }
        list.insert(contentsOf: queued, at: startIndex + 1)
        self.shuffle = shuffle
        items = list
        index = startIndex
        autoFailedFor = nil
        autoTask?.cancel()
        autoTask = nil
        radioLoading = false
        self.radio = radio
        startCurrent(at: 0, play: true)
        topUp()
    }

    func playNext(_ track: Track) {
        guard active else { return play([track]) }
        items.insert(QueueItem(track: track, source: .queue, from: nil, seq: seq()), at: index + 1)
        queueChanged()
    }

    func addToQueue(_ track: Track) {
        guard active else { return play([track]) }
        var at = index + 1
        while at < items.count, items[at].source == .queue { at += 1 }
        items.insert(QueueItem(track: track, source: .queue, from: nil, seq: seq()), at: at)
        queueChanged()
    }

    func clearQueue() {
        let cur = current?.id
        items = items.enumerated().filter { $0.offset <= index || $0.element.source != .queue }.map(\.element)
        index = items.firstIndex { $0.id == cur } ?? 0
        queueChanged()
    }

    func setAutoplay(_ on: Bool) {
        library.setAutoplay(on)
        autoFailedFor = nil
        if !on, radio == nil {
            let cur = current?.id
            items = items.enumerated().filter { $0.offset <= index || $0.element.source != .auto }.map(\.element)
            index = items.firstIndex { $0.id == cur } ?? 0
            queueChanged()
        } else {
            topUp()
        }
    }

    func toggle() {
        guard active else { return }
        if error != nil {
            error = nil
            startCurrent(at: positionMs(), play: true)
        } else if playWhenReady {
            pause()
        } else {
            if ended { seek(to: 0) }
            resume()
        }
    }

    func resume() {
        guard active else { return }
        let position = ended ? 0 : positionMs()
        if hasLoadedTrack, !ended, error == nil {
            playWhenReady = true
            Audio.activate(multichannel: currentTrack?.id == Self.dolbySample.id)
            decoder.play()
            updateNowPlaying()
        } else if prepareTask == nil {
            startCurrent(at: position, play: true)
        }
    }

    func pause() {
        trace.record("app.pause generation=\(loadGeneration)")
        lastClockSample = nil
        lastLoadingClock = nil
        cancelNextSource()
        cancelQualityUpgrade()
        playWhenReady = false
        setAnchor(positionMs(), rate: 0)
        if hasLoadedTrack {
            decoder.pause()
        } else {
            cancelLoad()
        }
        isPlaying = false
        buffering = false
        updateNowPlaying()
    }

    func next() {
        guard let n = nextIndex else { return }
        jump(to: n)
    }

    func previous() {
        if positionMs() > 3000 || previousIndex == nil { seek(to: 0) } else { jump(to: previousIndex!) }
    }

    func skipNextItem() { if let n = nextIndex { jump(to: n) } }
    func skipPreviousItem() { if let p = previousIndex { jump(to: p) } }

    func skipTo(_ i: Int) {
        guard items.indices.contains(i) else { return }
        playWhenReady = true
        jump(to: i)
    }

    private func jump(to i: Int) {
        index = i
        ended = false
        startCurrent(at: 0, play: playWhenReady)
        topUp()
    }

    func seek(to ms: Double) {
        guard active, ms.isFinite else { return }
        let target = min(max(0, ms), Double(durationMs))
        trace.record("app.seek generation=\(loadGeneration) targetMs=\(Int(target))")
        lastClockSample = nil
        if ended || !hasLoadedTrack || stream?.isLocal == false {
            startCurrent(at: target, play: playWhenReady, coalescingSeek: true)
            return
        }
        let generation = loadGeneration
        setAnchor(target, rate: anchorRate)
        Task { @MainActor [weak self] in
            guard let self, self.loadGeneration == generation else { return }
            await self.decoder.seek(to: target / 1000)
        }
        updateNowPlaying()
    }

    func remove(_ i: Int) {
        guard items.indices.contains(i), i != index else { return }
        let cur = current?.id
        items.remove(at: i)
        index = items.firstIndex { $0.id == cur } ?? 0
        queueChanged()
    }

    func move(from: Int, to: Int) {
        guard items.indices.contains(from), from != index else { return }
        let cur = current?.id
        let item = items.remove(at: from)
        items.insert(item, at: min(max(index + 1, to), items.count))
        index = items.firstIndex { $0.id == cur } ?? 0
        queueChanged()
    }

    func toggleShuffle() {
        shuffle.toggle()
        guard let cur = current else { return }
        let before = Array(items[..<index])
        let after = Array(items[(index + 1)...])
        let queued = after.filter { $0.source == .queue }
        let auto = after.filter { $0.source == .auto }
        let rest = after.filter { $0.source == .context }
        if shuffle {
            items = before + [cur] + queued + rest.shuffled() + auto
        } else {
            let context = (before + rest).filter { $0.source == .context }.sorted { $0.seq < $1.seq }
            let earlier = context.filter { $0.seq < cur.seq }
            let later = context.filter { $0.seq > cur.seq }
            let oldAuto = before.filter { $0.source != .context }
            items = oldAuto + earlier + [cur] + queued + later + auto
        }
        index = items.firstIndex { $0.id == cur.id } ?? 0
        queueChanged()
    }

    func cycleRepeat() {
        repeatMode = switch repeatMode {
        case .off: .all
        case .all: .one
        case .one: .off
        }
        queueChanged()
        topUp()
    }

    func setQuality(_ q: StreamQuality) {
        library.setQuality(q)
        streams.removeAll()
        guard active else { return }
        startCurrent(at: positionMs(), play: playWhenReady)
    }

    private func queueChanged() {
        prepareNextSource()
        topUp()
    }

    private func cancelNextSource() {
        nextSourceTask?.cancel()
        nextSourceTask = nil
        nextSourceID = nil
        nextSource?.engine.stop()
        nextSource = nil
    }

    private func cancelQualityUpgrade() {
        qualityUpgradeTask?.cancel()
        qualityUpgradeTask = nil
        if stagedDecoder !== decoder { stagedDecoder?.stop() }
        stagedDecoder = nil
    }

    private func prepareNextSource() {
        guard isPlaying, repeatMode != .one, !downloads.offline,
              qualityUpgradeTask == nil, stagedDecoder == nil,
              let nextIndex, nextIndex != index,
              currentTrack?.id != Self.dolbySample.id else {
            cancelNextSource()
            return
        }
        let item = items[nextIndex]
        guard nextSourceID != item.id else { return }
        cancelNextSource()
        let quality = library.state.quality
        let generation = loadGeneration
        nextSourceID = item.id
        nextSourceTask = Task(priority: .utility) { [weak self] in
            try? await Task.sleep(for: .seconds(3))
            guard let self, !Task.isCancelled, self.isPlaying else { return }
            self.trace.record("app.nextSource.begin generation=\(generation) quality=\(quality.rawValue)")
            let info = try? await self.resolveDesiredStream(trackId: item.track.id, quality: quality)
            guard !Task.isCancelled, self.loadGeneration == generation,
                  self.nextSourceID == item.id, self.library.state.quality == quality else { return }
            if let info {
                let engine = Self.makeDecoder()
                self.wireDiagnostics(engine, role: "next")
                engine.volume = 0
                do {
                    try await engine.load(
                        url: info.url,
                        sourceMIMEType: info.format,
                        isAtmos: info.isAtmos
                    )
                    engine.pause()
                    guard !Task.isCancelled, self.loadGeneration == generation,
                          self.nextSourceID == item.id,
                          self.library.state.quality == quality,
                          !self.buffering else {
                        engine.stop()
                        return
                    }
                    self.nextSource = (item.id, quality, info, engine, CACurrentMediaTime())
                    self.trace.record("app.nextAudio.ready generation=\(generation) quality=\(quality.rawValue) atmos=\(info.isAtmos)")
                } catch {
                    engine.stop()
                }
            }
            self.trace.record("app.nextSource.end generation=\(generation) ready=\(self.nextSource != nil)")
            if self.nextSource == nil { self.nextSourceID = nil }
            self.nextSourceTask = nil
        }
    }

    private func cancelLoad() {
        loadGeneration += 1
        cancelNextSource()
        lastClockSample = nil
        nextClockSample = 0
        lastLoadingClock = nil
        prepareTask?.cancel()
        prepareTask = nil
        cancelQualityUpgrade()
        hasLoadedTrack = false
        playbackState = .idle
        decoder.stop()
    }

    private func startCurrent(at ms: Double, play: Bool, coalescingSeek: Bool = false) {
        guard let item = current else { return stop() }
        let prepared = nextSource.flatMap { source in
            ms == 0 && !coalescingSeek
                && source.id == item.id && source.quality == library.state.quality
                && CACurrentMediaTime() - source.time < 600 && (!downloads.offline || source.info.isLocal)
                ? source : nil
        }
        if prepared != nil {
            nextSource = nil
            nextSourceID = nil
            nextSourceTask = nil
        }
        cancelLoad()
        error = nil
        ended = false
        stream = nil
        probe = nil
        bufferedMs = 0
        durationMs = item.track.durationMs
        playWhenReady = play
        isPlaying = false
        buffering = play
        setAnchor(ms, rate: 0)
        updateNowPlaying()
        guard play else { return }

        let multichannel = item.track.id == Self.dolbySample.id
        let multichannelConfigured = Audio.activate(multichannel: multichannel)
        let generation = loadGeneration
        trace.record("app.audioSession generation=\(generation) multichannelRequested=\(multichannel) configurationSucceeded=\(multichannelConfigured)")
        trace.record("app.load generation=\(generation) quality=\(library.state.quality.rawValue) positionMs=\(Int(ms))")
        if let prepared, ms == 0, !coalescingSeek {
            decoder = prepared.engine
            decoder.volume = Float(audio.sleep.fade)
            stream = prepared.info
            hasLoadedTrack = true
            playbackState = decoder.state
            trace.record("app.nextAudio.hit generation=\(generation) ageMs=\(Int((CACurrentMediaTime() - prepared.time) * 1000))")
            if !multichannel, prepared.info.isAtmos {
                let configured = Audio.activate(multichannel: true)
                trace.record("app.audioSession generation=\(generation) multichannelRequested=true configurationSucceeded=\(configured)")
            }
            decoder.play()
            library.recordPlay(item.track)
            updatePlaybackState()
            prepareTask = Task { [weak self] in
                guard let self else { return }
                let details = await self.data.probe(prepared.info, trackId: item.track.id)
                guard self.loadGeneration == generation,
                      self.stream?.url == prepared.info.url else { return }
                self.probe = details
                self.prepareTask = nil
            }
            return
        }
        prepareTask = Task { [weak self] in
            guard let self else { return }
            do {
                if coalescingSeek { try await Task.sleep(for: .milliseconds(80)) }
                guard !Task.isCancelled, self.loadGeneration == generation else { return }
                let info: StreamInfo
                let resolution = try await self.resolveForStart(item.track)
                info = resolution.info
                guard !Task.isCancelled, self.loadGeneration == generation else { return }
                let qaSample = item.track.id == Self.dolbySample.id
                self.trace.record("app.source generation=\(generation) local=\(info.isLocal) lossless=\(info.lossless) bitrate=\(info.bitrate ?? 0) dolbySample=\(qaSample)")
                if !qaSample, info.isAtmos {
                    let configured = Audio.activate(multichannel: true)
                    self.trace.record("app.audioSession generation=\(generation) multichannelRequested=true configurationSucceeded=\(configured)")
                }
                try await self.decoder.load(
                    url: info.url,
                    sourceMIMEType: info.format,
                    isAtmos: info.isAtmos
                )
                guard !Task.isCancelled, self.loadGeneration == generation else { return }
                let format = self.decoder.diagnostics
                self.trace.record("app.format generation=\(generation) codec=\(format.codec ?? "unknown") container=\(format.container ?? "unknown") rate=\(format.sampleRate ?? 0) channels=\(format.channels ?? 0) atmosHint=\(format.isAtmos)")
                self.stream = info
                self.hasLoadedTrack = true
                self.prepareTask = nil
                if !qaSample, !coalescingSeek { self.library.recordPlay(item.track) }
                if ms > 0 { await self.decoder.seek(to: ms / 1000) }
                guard !Task.isCancelled, self.loadGeneration == generation else { return }
                self.updatePlaybackState()
                if let targetTask = resolution.targetTask {
                    self.scheduleQualityUpgrade(
                        targetTask,
                        item: item,
                        generation: generation,
                        initial: info
                    )
                }
                if !qaSample, !info.isLocal {
                    self.trace.record("app.probe.begin generation=\(generation)")
                    let details = await self.data.probe(info, trackId: item.track.id)
                    guard self.loadGeneration == generation,
                          self.stream?.url == info.url else { return }
                    self.probe = details
                    self.trace.record("app.probe.end generation=\(generation) identified=\(details != nil)")
                }
            } catch {
                guard !Task.isCancelled, self.loadGeneration == generation else { return }
                await self.handleFailure(error, item: item)
            }
        }
    }

    private func stop() {
        cancelLoad()
        playWhenReady = false
        isPlaying = false
        buffering = false
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    }

    private struct StartResolution {
        let info: StreamInfo
        let targetTask: Task<StreamInfo, Error>?
    }

    private func resolveDesiredStream(trackId: String, quality: StreamQuality) async throws -> StreamInfo {
        if quality == .lossless,
           UserDefaults.standard.bool(forKey: "playback.preferDolbyAtmos") {
            do {
                let atmos = try await data.resolveAtmosStream(trackId: trackId)
                if atmos.isAtmos {
                    trace.record("app.atmos.accept track=\(trackId) format=\(atmos.format)")
                    return atmos
                }
                trace.record("app.atmos.reject track=\(trackId) reason=notJOC format=\(atmos.format)")
            } catch {
                trace.record("app.atmos.unavailable track=\(trackId) code=\((error as NSError).code)")
            }
        }
        return try await data.resolveStream(trackId: trackId, quality: quality)
    }

    private func resolveForStart(_ track: Track) async throws -> StartResolution {
        if track.id == Self.dolbySample.id || data.localFile(trackId: track.id) != nil || downloads.offline {
            return StartResolution(info: try await resolve(track), targetTask: nil)
        }
        let desired = library.state.quality
        let fast: StreamQuality? = switch desired {
        case .lossless: .high
        case .high: .low
        case .low: nil
        }
        guard let fast else {
            return StartResolution(
                info: try await resolveDesiredStream(trackId: track.id, quality: desired),
                targetTask: nil
            )
        }

        let targetTask = Task { [weak self] () throws -> StreamInfo in
            guard let self else { throw CancellationError() }
            return try await self.resolveDesiredStream(trackId: track.id, quality: desired)
        }
        let fastTask = Task { [weak self] () throws -> StreamInfo in
            guard let self else { throw CancellationError() }
            return try await self.data.resolveStream(trackId: track.id, quality: fast)
        }
        let results = AsyncStream<(target: Bool, info: StreamInfo?)> { continuation in
            Task {
                let result = await targetTask.result
                continuation.yield((true, try? result.get()))
            }
            Task {
                let result = await fastTask.result
                continuation.yield((false, try? result.get()))
            }
        }
        var winner: (target: Bool, info: StreamInfo?) = (false, nil)
        var completed = 0
        for await value in results {
            completed += 1
            if value.info != nil {
                winner = value
                break
            }
            if completed == 2 { break }
        }
        guard let info = winner.info else { throw MonoError.unavailable }
        if winner.target {
            fastTask.cancel()
            trace.record("app.fastStart winner=target quality=\(desired.rawValue)")
            return StartResolution(info: info, targetTask: nil)
        }
        trace.record("app.fastStart winner=fast quality=\(fast.rawValue) target=\(desired.rawValue)")
        return StartResolution(info: info, targetTask: targetTask)
    }

    private func streamRank(_ info: StreamInfo) -> Int {
        if info.isAtmos { return 4 }
        if info.lossless || info.quality == .lossless { return 3 }
        if info.quality == .high { return 2 }
        return 1
    }

    private func scheduleQualityUpgrade(
        _ targetTask: Task<StreamInfo, Error>,
        item: QueueItem,
        generation: Int,
        initial: StreamInfo
    ) {
        qualityUpgradeTask?.cancel()
        qualityUpgradeTask = Task { [weak self] in
            guard let self else { return }
            defer {
                if self.loadGeneration == generation {
                    self.qualityUpgradeTask = nil
                    self.prepareNextSource()
                }
            }
            guard let target = try? await targetTask.value,
                  !Task.isCancelled,
                  self.loadGeneration == generation,
                  self.current?.id == item.id,
                  self.streamRank(target) > self.streamRank(initial),
                  target.url != initial.url else {
                self.trace.record("app.upgrade.skip generation=\(generation)")
                return
            }
            await self.stageQualityUpgrade(
                target,
                item: item,
                generation: generation,
                from: initial
            )
        }
    }

    private func stageQualityUpgrade(
        _ target: StreamInfo,
        item: QueueItem,
        generation: Int,
        from initial: StreamInfo
    ) async {
        guard playWhenReady, current?.id == item.id else { return }
        let stage = Self.makeDecoder()
        wireDiagnostics(stage, role: "upgrade")
        stage.volume = 0
        stagedDecoder = stage
        let began = CACurrentMediaTime()
        trace.record("app.upgrade.begin generation=\(generation) from=\(initial.quality.rawValue) to=\(target.quality.rawValue) atmos=\(target.isAtmos)")
        do {
            try await stage.load(
                url: target.url,
                sourceMIMEType: target.format,
                isAtmos: target.isAtmos
            )
            stage.pause()
        } catch {
            trace.record("app.upgrade.rollback generation=\(generation) reason=open code=\((error as NSError).code)")
            if stagedDecoder === stage { stagedDecoder = nil }
            stage.stop()
            return
        }

        var readyPosition: TimeInterval?
        var lastPreparation: TimeInterval = 0
        for attempt in 0..<2 where readyPosition == nil {
            guard !Task.isCancelled, loadGeneration == generation,
                  current?.id == item.id, playWhenReady else { break }
            let lead = attempt == 0 ? 4.0 : min(max(lastPreparation + 2.0, 6.0), 18.0)
            let targetPosition = decoder.elapsed + lead
            if durationMs > 0, targetPosition >= Double(durationMs) / 1000 - 2 { break }
            let seekBegan = CACurrentMediaTime()
            await stage.seek(to: targetPosition)
            stage.play()
            let deadline = CACurrentMediaTime() + 18
            while CACurrentMediaTime() < deadline {
                guard !Task.isCancelled, loadGeneration == generation,
                      current?.id == item.id, playWhenReady else { break }
                if case .failed = stage.state { break }
                if stage.state == .playing, stage.elapsed >= targetPosition + 0.04 {
                    stage.pause()
                    readyPosition = stage.elapsed
                    break
                }
                try? await Task.sleep(for: .milliseconds(40))
            }
            lastPreparation = CACurrentMediaTime() - seekBegan
            if let position = readyPosition, decoder.elapsed > position + 0.10 {
                readyPosition = nil
            }
        }

        guard let handoffPosition = readyPosition,
              !Task.isCancelled, loadGeneration == generation,
              current?.id == item.id, playWhenReady else {
            trace.record("app.upgrade.rollback generation=\(generation) reason=preroll elapsedMs=\(Int((CACurrentMediaTime() - began) * 1000))")
            if stagedDecoder === stage { stagedDecoder = nil }
            stage.stop()
            return
        }

        while decoder.elapsed < handoffPosition - 0.045 {
            guard !Task.isCancelled, loadGeneration == generation,
                  current?.id == item.id, playWhenReady else {
                stage.stop()
                if stagedDecoder === stage { stagedDecoder = nil }
                return
            }
            try? await Task.sleep(for: .milliseconds(15))
        }
        guard decoder.elapsed <= handoffPosition + 0.14 else {
            trace.record("app.upgrade.rollback generation=\(generation) reason=missedHandoff")
            stage.stop()
            if stagedDecoder === stage { stagedDecoder = nil }
            return
        }

        let old = decoder
        let baseVolume = Float(audio.sleep.fade)
        stage.play()
        for step in 1...10 {
            guard !Task.isCancelled, loadGeneration == generation,
                  current?.id == item.id, playWhenReady else {
                stage.stop()
                old.volume = baseVolume
                if stagedDecoder === stage { stagedDecoder = nil }
                return
            }
            let fraction = Float(step) / 10
            stage.volume = baseVolume * fraction
            old.volume = baseVolume * (1 - fraction)
            try? await Task.sleep(for: .milliseconds(20))
        }
        decoder = stage
        stagedDecoder = nil
        stream = target
        playbackState = stage.state
        old.stop()
        trace.record("app.upgrade.commit generation=\(generation) handoffGapMs=\(Int(abs(stage.elapsed - handoffPosition) * 1000)) elapsedMs=\(Int((CACurrentMediaTime() - began) * 1000)) atmos=\(target.isAtmos)")
        updatePlaybackState()
        updateNowPlaying()
        let details = await data.probe(target, trackId: item.track.id)
        guard loadGeneration == generation, stream?.url == target.url else { return }
        probe = details
    }

    private func resolve(_ track: Track) async throws -> StreamInfo {
        if track.id == Self.dolbySample.id {
            guard !downloads.offline else { throw MonoError.offline }
            guard let url = Self.dolbySampleURL else { throw MonoError.unavailable }
            return StreamInfo(url: url, format: "video/mp4", source: "Dolby QA", lossless: false, bitrate: nil, quality: .high)
        }
        if data.localFile(trackId: track.id) != nil {
            return try await data.resolveStream(trackId: track.id, quality: library.state.quality)
        }
        if downloads.offline { throw MonoError.offline }
        let q = library.state.quality
        let key = "\(track.id)|\(q.rawValue)"
        if let s = streams[key] { return s }
        let info = try await data.resolveStream(trackId: track.id, quality: q)
        streams[key] = info
        return info
    }

    private func handleFailure(_ err: Error, item: QueueItem) async {
        let generation = loadGeneration
        let tid = item.track.id
        trace.record("app.failure generation=\(generation) attempt=\(retries[tid, default: 0] + 1) code=\((err as NSError).code)")
        if tid == Self.dolbySample.id {
            setError(err)
            return
        }
        streams = streams.filter { !$0.key.hasPrefix(tid + "|") }
        if case MonoError.session = err {
            setError(err)
            return
        }
        if case MonoError.offline = err {
            if let n = nextPlayable(after: index) {
                index = n
                startCurrent(at: 0, play: true)
            } else {
                setError(err)
            }
            return
        }
        data.reportStream(trackId: tid, ok: false)
        let attempt = retries[tid, default: 0]
        if attempt < 2 {
            retries[tid] = attempt + 1
            try? await Task.sleep(for: .milliseconds(600 * (attempt + 1)))
            guard !Task.isCancelled, loadGeneration == generation, current?.id == item.id else { return }
            startCurrent(at: positionMs(), play: playWhenReady)
        } else if let n = nextIndex, n != index {
            retries[tid] = nil
            index = n
            startCurrent(at: 0, play: true)
        } else {
            setError(err)
        }
    }

    private func setError(_ err: Error) {
        cancelLoad()
        buffering = false
        isPlaying = false
        playWhenReady = false
        error = switch err {
        case let e as URLError where [.notConnectedToInternet, .networkConnectionLost, .timedOut, .cannotFindHost].contains(e.code): "Connection problem"
        case MonoError.unavailable, MonoError.notFound: "Stream unavailable"
        case MonoError.network: "Connection problem"
        case MonoError.server: "Couldn't load this track"
        case MonoError.session: "Verification didn't complete"
        case MonoError.offline: "Not downloaded"
        case let e as URLError where e.code == .fileDoesNotExist: "Download missing"
        default: "Playback error"
        }
        updateNowPlaying()
    }

    private func observe() {
        observerTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(100))
                guard let self, !Task.isCancelled else { return }
                self.updatePlaybackState()
            }
        }
        let nc = NotificationCenter.default
        nc.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] note in
            let type = (note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt).flatMap(AVAudioSession.InterruptionType.init)
            let opts = (note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt).map(AVAudioSession.InterruptionOptions.init)
            MainActor.assumeIsolated {
                guard let self else { return }
                if type == .began, self.playWhenReady { self.pause(); self.resumeAfterInterruption = true }
                if type == .ended, opts?.contains(.shouldResume) == true, self.resumeAfterInterruption { self.resume() }
                if type == .ended { self.resumeAfterInterruption = false }
            }
        }
        nc.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] note in
            let reason = (note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt).flatMap(AVAudioSession.RouteChangeReason.init)
            MainActor.assumeIsolated { if reason == .oldDeviceUnavailable { self?.pause() } }
        }
    }

    @ObservationIgnored private var resumeAfterInterruption = false

    private func updatePlaybackState() {
        guard hasLoadedTrack else { return }
        let engineState = decoder.state
        let state: PlaybackState
        if engineState == .loading, playWhenReady, stream?.isLocal != false {
            let position = decoder.elapsed
            let advanced = lastLoadingClock.map { position > $0 + 0.01 } ?? false
            lastLoadingClock = position
            state = advanced || playbackState == .playing ? .playing : .loading
        } else {
            lastLoadingClock = nil
            state = engineState
        }
        samplePlaybackClock(state: state)
        if state != .finished {
            let position = decoder.elapsed
            if position.isFinite {
                setAnchor(position * 1000, rate: isPlaying ? 1 : 0)
            }
        }
        let duration = decoder.duration
        if duration.isFinite, duration > 0, duration < Double(Int64.max / 1000) {
            durationMs = Int64(duration * 1000)
        }
        guard state != playbackState else { return }
        playbackState = state
        let label: String
        switch state {
        case .idle: label = "idle"
        case .loading: label = "loading"
        case .playing: label = "playing"
        case .paused: label = "paused"
        case .finished: label = "finished"
        case .failed: label = "failed"
        }
        trace.record("app.state generation=\(loadGeneration) state=\(label)")
        isPlaying = state == .playing && playWhenReady
        buffering = playWhenReady && (state == .loading || state == .idle)
        setAnchor(anchorMs, rate: isPlaying ? 1 : 0)
        switch state {
        case .playing:
            prepareNextSource()
            if let tid = currentTrack?.id, tid != Self.dolbySample.id {
                retries[tid] = nil
                if reported.insert(tid).inserted { data.reportStream(trackId: tid, ok: true) }
            }
        case .finished:
            itemEnded()
            return
        case .failed(let message):
            guard let item = current else { return }
            let generation = loadGeneration
            prepareTask = Task { [weak self] in
                guard let self, self.loadGeneration == generation else { return }
                await self.handleFailure(MonoError.server(message), item: item)
            }
        case .loading:
            cancelNextSource()
        case .idle, .paused:
            break
        }
        updateNowPlaying()
    }

    private func samplePlaybackClock(state: PlaybackState) {
        guard state == .playing, playWhenReady else {
            lastClockSample = nil
            return
        }
        let now = CACurrentMediaTime()
        guard now >= nextClockSample else { return }
        let position = decoder.elapsed
        guard position.isFinite else { return }
        nextClockSample = now + 1
        if let previous = lastClockSample {
            let wallMs = Int((now - previous.time) * 1000)
            let mediaMs = String(format: "%.0f", (position - previous.position) * 1000)
            trace.record("app.clock generation=\(loadGeneration) positionMs=\(String(format: "%.0f", position * 1000)) wallDeltaMs=\(wallMs) mediaDeltaMs=\(mediaMs)")
        }
        lastClockSample = (now, position)
    }

    private func itemEnded() {
        if consumeSleepAtEnd() { return }
        if repeatMode == .one {
            startCurrent(at: 0, play: true)
        } else if let n = nextIndex, n != index {
            index = n
            startCurrent(at: 0, play: true)
            topUp()
        } else {
            ended = true
            playWhenReady = false
            setAnchor(Double(durationMs), rate: 0)
            updateNowPlaying()
        }
    }

    private func nextPlayable(after i: Int) -> Int? {
        let order = Array(items.indices.dropFirst(i + 1)) + (repeatMode == .all ? Array(items.indices.prefix(i)) : [])
        return order.first { downloads.isDownloaded(items[$0].track.id) }
    }

    private func remaining() -> Int { min(5, max(0, items.count - index - 1)) }

    func topUp() {
        guard currentTrack?.id != Self.dolbySample.id else { return }
        if let radio { return radioTopUp(radio) }
        guard library.state.autoplay, !downloads.offline, !items.isEmpty, repeatMode == .off, autoTask == nil, remaining() <= 4,
              let cur = current?.track, autoFailedFor != cur.id
        else { return }
        let seeds = [cur] + items[..<index].reversed().prefix(4).map(\.track)
        let exclude = Set(items.map(\.track.id)).union(library.state.history.prefix(40).map(\.value.id))
        autoTask = Task { [weak self, data] in
            let recs = await data.similar(to: seeds, excluding: exclude, limit: 10)
            guard !Task.isCancelled, let self else { return }
            self.autoTask = nil
            if recs.isEmpty { self.autoFailedFor = cur.id; return }
            guard self.library.state.autoplay, !self.items.isEmpty else { return }
            self.items += recs.map { QueueItem(track: $0, source: .auto, from: "Autoplay", seq: self.seq()) }
            self.prepareNextSource()
        }
    }

    private func radioTopUp(_ radio: RadioState) {
        guard !downloads.offline, !items.isEmpty, autoTask == nil, items.count - index - 1 <= 2 else { return }
        radioLoading = true
        let queue = items.map(\.track.id)
        autoTask = Task { [weak self, data] in
            let recs = await data.radioBatch(seeds: radio.seeds, queue: queue, limit: 5)
            guard !Task.isCancelled, let self, self.radio == radio else { return }
            self.autoTask = nil
            self.radioLoading = false
            guard !recs.isEmpty else { return }
            self.items += recs.map { QueueItem(track: $0, source: .auto, from: radio.name, seq: self.seq()) }
            self.prepareNextSource()
        }
    }

    func updateNowPlaying() {
        let scrobbleItem = currentTrack?.id == Self.dolbySample.id ? nil : current
        ScrobbleHook.shared.update(scrobbleItem, playing: isPlaying)
        guard let t = currentTrack else {
            MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
            return
        }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: t.title,
            MPMediaItemPropertyArtist: t.artistLine,
            MPMediaItemPropertyPlaybackDuration: Double(durationMs) / 1000,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: positionMs() / 1000,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? 1.0 : 0.0,
            MPNowPlayingInfoPropertyDefaultPlaybackRate: 1.0,
            MPNowPlayingInfoPropertyMediaType: MPNowPlayingInfoMediaType.audio.rawValue,
        ]
        if let a = t.albumTitle { info[MPMediaItemPropertyAlbumTitle] = a }
        if t.artwork == nowPlayingArtworkURL, let art = nowPlayingArtwork { info[MPMediaItemPropertyArtwork] = art }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
        MPNowPlayingInfoCenter.default().playbackState = isPlaying ? .playing : .paused
        RemoteCommands.refresh(self)
        if let url = t.artwork, url != nowPlayingArtworkURL {
            nowPlayingArtworkURL = url
            nowPlayingArtwork = nil
            Task {
                guard let img = await ImagePipeline.shared.image(url, pixels: 640), self.currentTrack?.artwork == url else { return }
                self.nowPlayingArtwork = .make(img)
                self.updateNowPlaying()
            }
        }
    }
}

extension PlayerEngine {
    var queueTracks: [Track] {
        var seen = Set<String>()
        return items.map(\.track).filter { seen.insert($0.id).inserted }
    }

    func clearAll() {
        guard let cur = current else { return }
        items = [cur]
        index = 0
        queueChanged()
    }

    private func setupAudio() {
        audio.sleep.changed = { [weak self] in
            guard let self else { return }
            self.decoder.volume = Float(self.audio.sleep.fade)
        }
        audio.sleep.expired = { [weak self] in self?.pause() }
    }

    private func consumeSleepAtEnd() -> Bool {
        guard audio.sleep.consumeTrackEnd() else { return false }
        if let n = nextIndex, n != index {
            index = n
            startCurrent(at: 0, play: false)
            topUp()
        } else {
            ended = true
            playWhenReady = false
            setAnchor(Double(durationMs), rate: 0)
            updateNowPlaying()
        }
        return true
    }

}

enum Audio {
    static func configure() {
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default, policy: .longFormAudio)
    }

    @discardableResult
    static func activate(multichannel: Bool) -> Bool {
        let session = AVAudioSession.sharedInstance()
        var configured = false
        do {
            try session.setSupportsMultichannelContent(multichannel)
            configured = true
        } catch {
            // Even if the route rejects multichannel, allow playback for QA.
        }
        try? session.setActive(true)
        return configured
    }
}

@MainActor
enum RemoteCommands {
    static func install(_ engine: PlayerEngine) {
        let c = MPRemoteCommandCenter.shared()
        c.playCommand.addTarget { [weak engine] _ in
            MainActor.assumeIsolated { engine?.resume() }
            return .success
        }
        c.pauseCommand.addTarget { [weak engine] _ in
            MainActor.assumeIsolated { engine?.pause() }
            return .success
        }
        c.togglePlayPauseCommand.addTarget { [weak engine] _ in
            MainActor.assumeIsolated { engine?.toggle() }
            return .success
        }
        c.nextTrackCommand.addTarget { [weak engine] _ in
            MainActor.assumeIsolated { engine?.next() }
            return .success
        }
        c.previousTrackCommand.addTarget { [weak engine] _ in
            MainActor.assumeIsolated { engine?.previous() }
            return .success
        }
        c.changePlaybackPositionCommand.addTarget { [weak engine] event in
            guard let e = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            let t = e.positionTime
            MainActor.assumeIsolated { engine?.seek(to: t * 1000) }
            return .success
        }
    }

    static func refresh(_ engine: PlayerEngine) {
        let c = MPRemoteCommandCenter.shared()
        c.nextTrackCommand.isEnabled = engine.hasNext
        c.previousTrackCommand.isEnabled = engine.active
    }
}

extension MPMediaItemArtwork {
    nonisolated static func make(_ image: UIImage) -> MPMediaItemArtwork {
        MPMediaItemArtwork(boundsSize: image.size) { @Sendable _ in image }
    }
}
