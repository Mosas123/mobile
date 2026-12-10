import Foundation
import Observation

@MainActor
@Observable
final class SessionStore {
    typealias Challenge = ChallengeStatus

    private(set) var challenge: Challenge = .none
    private let data: MonoData

    init(data: MonoData) {
        self.data = data
    }

    var challengeURL: URL { data.challengeURL }
    var isFresh: Bool { data.sessionFresh() }

    func load() { challenge = data.challenge() }

    func apply(_ c: Challenge) {
        if challenge != c { challenge = c }
    }

    func ensure(quiet: Bool = false) async {
        await data.ensureSession(quiet: quiet)
    }

    func onBridgeMessage(_ raw: String) {
        let parts = raw.split(separator: ":", maxSplits: 1, omittingEmptySubsequences: false)
        let kind = parts.first.map(String.init) ?? ""
        let value = parts.count > 1 ? String(parts[1]) : ""
        switch kind {
        case "token": data.challengeToken(value)
        case "state": data.challengeProgress(interactive: value == "interactive")
        case "error": data.challengeFailed()
        default: break
        }
    }

    func dismissFailure() {
        if challenge == .failed { challenge = .none }
        data.dismissChallenge()
    }

    func retry() {
        challenge = .none
        data.retryChallenge()
    }

    func showDemoFailure() {
        challenge = .failed
    }
}
