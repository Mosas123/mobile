import Foundation
import os

struct NetResponse: Sendable {
    let status: Int
    let contentType: String?
    let contentRange: String?
    let contentLength: Int64?
    let body: Data
}

enum Net {
    typealias Fetch = @Sendable (URL, String?) async throws -> NetResponse

    static let didFallBack = Notification.Name("NetDidFallBack")

    private struct State {
        var fetch: Fetch?
        var fallback = false
    }

    private static let state = OSAllocatedUnfairLock(initialState: State())

    static func install(_ fetch: @escaping Fetch) {
        state.withLock { $0.fetch = fetch }
    }

    static var fallback: Bool { state.withLock { $0.fallback } }

    static func fetch(_ url: URL, range: String? = nil) async throws -> NetResponse {
        guard let f = state.withLock({ $0.fetch }) else { throw URLError(.unsupportedURL) }
        return try await f(url, range)
    }

    static func isTransport(_ error: Error) -> Bool {
        let ns = error as NSError
        if ns.domain != NSURLErrorDomain, let inner = ns.userInfo[NSUnderlyingErrorKey] as? Error {
            return isTransport(inner)
        }
        guard ns.domain == NSURLErrorDomain else { return false }
        let codes: [URLError.Code] = [.timedOut, .networkConnectionLost, .cannotConnectToHost, .cannotFindHost, .dnsLookupFailed, .secureConnectionFailed, .cannotLoadFromNetwork]
        return codes.map(\.rawValue).contains(ns.code)
    }

    static func confirm(_ url: URL) async -> Bool {
        if fallback { return true }
        guard let r = try? await fetch(url, range: "bytes=0-0"), r.status < 500 else { return false }
        let flipped = state.withLock { s -> Bool in
            defer { s.fallback = true }
            return !s.fallback
        }
        if flipped {
            Logger(subsystem: "st.monochrome.ios", category: "net").notice("URLSession unreachable, using core transport")
            await MainActor.run { NotificationCenter.default.post(name: didFallBack, object: nil) }
        }
        return true
    }

    static func probe(_ url: URL) async {
        var req = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 6)
        req.httpMethod = "HEAD"
        do {
            _ = try await URLSession.shared.data(for: req)
        } catch where isTransport(error) {
            _ = await confirm(url)
        } catch {}
    }
}
