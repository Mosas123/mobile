import AVFoundation
import UniformTypeIdentifiers

final class CoreAssetLoader: NSObject, AVAssetResourceLoaderDelegate, @unchecked Sendable {
    static let scheme = "mono-core"
    private static let chunk: Int64 = 512 * 1024

    let queue = DispatchQueue(label: "st.monochrome.core-asset-loader")
    let assetURL: URL
    private let source: URL
    private var tasks: [ObjectIdentifier: Task<Void, Never>] = [:]

    init?(source: URL) {
        guard var c = URLComponents(url: source, resolvingAgainstBaseURL: false), c.scheme == "https" else { return nil }
        c.scheme = Self.scheme
        guard let u = c.url else { return nil }
        self.source = source
        self.assetURL = u
    }

    deinit {
        tasks.values.forEach { $0.cancel() }
    }

    func resourceLoader(_ resourceLoader: AVAssetResourceLoader, shouldWaitForLoadingOfRequestedResource loadingRequest: AVAssetResourceLoadingRequest) -> Bool {
        let key = ObjectIdentifier(loadingRequest)
        nonisolated(unsafe) let request = loadingRequest
        tasks[key] = Task { [weak self, source] in
            await Self.serve(request, source: source)
            self?.queue.async { self?.tasks[key] = nil }
        }
        return true
    }

    func resourceLoader(_ resourceLoader: AVAssetResourceLoader, didCancel loadingRequest: AVAssetResourceLoadingRequest) {
        tasks.removeValue(forKey: ObjectIdentifier(loadingRequest))?.cancel()
    }

    private static func serve(_ request: AVAssetResourceLoadingRequest, source: URL) async {
        do {
            if let info = request.contentInformationRequest {
                let r = try await Net.fetch(source, range: "bytes=0-1")
                guard (200..<300).contains(r.status) else { throw URLError(.badServerResponse) }
                let mime = r.contentType?.split(separator: ";").first.map { $0.trimmingCharacters(in: .whitespaces) }
                info.contentType = mime.flatMap { UTType(mimeType: $0)?.identifier } ?? UTType.audio.identifier
                info.contentLength = total(r) ?? 0
                info.isByteRangeAccessSupported = r.status == 206
            }
            if let data = request.dataRequest {
                var offset = data.currentOffset != 0 ? data.currentOffset : data.requestedOffset
                let end: Int64? = data.requestsAllDataToEndOfResource ? nil : data.requestedOffset + Int64(data.requestedLength)
                while end.map({ offset < $0 }) ?? true {
                    try Task.checkCancellation()
                    let last = min(offset + chunk, end ?? .max) - 1
                    let r = try await Net.fetch(source, range: "bytes=\(offset)-\(last)")
                    guard (200..<300).contains(r.status) else {
                        if r.status == 416 { break }
                        throw URLError(.badServerResponse)
                    }
                    try Task.checkCancellation()
                    if r.body.isEmpty { break }
                    data.respond(with: r.body)
                    offset += Int64(r.body.count)
                    if r.status == 200 || total(r).map({ offset >= $0 }) == true { break }
                }
            }
            request.finishLoading()
        } catch is CancellationError {
        } catch {
            request.finishLoading(with: error)
        }
    }

    private static func total(_ r: NetResponse) -> Int64? {
        if let range = r.contentRange, let slash = range.lastIndex(of: "/") {
            return Int64(range[range.index(after: slash)...])
        }
        return r.contentLength
    }
}
