import AuthenticationServices
import Foundation
import Observation
import UIKit

@MainActor
@Observable
final class AccountStore {
    private(set) var user: AccountUser?
    private(set) var profile: Profile?
    private(set) var sync = SyncStatus()
    private(set) var lastAuth: AuthEvent?
    private(set) var authSerial = 0
    private let data: MonoData
    static let callbackScheme = "monochrome"

    init(data: MonoData) {
        self.data = data
    }

    var signedIn: Bool { user != nil }

    func load() {
        apply(data.account())
        sync = data.syncStatus()
    }

    func apply(_ c: AccountContent) {
        if user != c.user { user = c.user }
        if profile != c.profile { profile = c.profile }
    }

    func apply(_ s: SyncStatus) { sync = s }

    func apply(_ e: AuthEvent, _ c: AccountContent) {
        apply(c)
        lastAuth = e
        authSerial += 1
    }

    func restore() async {
        guard signedIn else { return }
        await data.refreshAccount()
        data.refreshIfStale()
    }

    func signIn(email: String, password: String) async throws {
        try await data.signIn(email: email.trimmingCharacters(in: .whitespaces), password: password)
        apply(data.account())
    }

    func signUp(email: String, password: String) async throws -> Bool {
        let signed = try await data.signUp(email: email.trimmingCharacters(in: .whitespaces), password: password)
        apply(data.account())
        return signed
    }

    func resetPassword(email: String) async throws {
        try await data.requestPasswordReset(email: email.trimmingCharacters(in: .whitespaces))
    }

    func signInWithDiscord() async throws {
        try await signIn(provider: "discord")
    }

    func signIn(provider: String) async throws {
        let url = try await data.socialSignInURL(provider: provider)
        let callback = try await WebAuth.start(url: url, scheme: Self.callbackScheme)
        _ = handleCallback(callback)
    }

    @discardableResult
    func handleCallback(_ url: URL) -> Bool { data.handleCallback(url) }

    func updateProfile(username: String, displayName: String, avatar: String) async throws {
        try await data.updateProfile(["username": username, "display_name": displayName, "avatar_url": avatar])
        apply(data.account())
    }

    func isUsernameTaken(_ name: String) async throws -> Bool {
        try await data.usernameTaken(name)
    }

    func saveProfile(_ p: Profile) async throws {
        try await data.saveProfile(p)
        apply(data.account())
    }

    func publicProfile(_ username: String) async throws -> PublicProfile? {
        try await data.publicProfile(username)
    }

    func lastfmStats(_ username: String) async -> LastfmStats {
        await data.lastfmStats(username)
    }

    func lastfmTarget(_ kind: LastfmKind, name: String, artist: String?) async throws -> LastfmTarget {
        try await data.lastfmTarget(kind, name: name, artist: artist)
    }

    func search(_ query: String) async throws -> SearchResults {
        try await data.search(query)
    }

    func syncNow() {
        guard signedIn, !sync.syncing else { return }
        data.syncNow()
        sync = data.syncStatus()
    }

    func refreshIfStale() {
        if signedIn { data.refreshIfStale() }
    }

    func clearCloud(alsoLocal: Bool) async throws {
        try await data.clearCloud(alsoLocal: alsoLocal)
    }

    func signOut() async {
        await data.signOut()
        apply(data.account())
        sync = data.syncStatus()
    }
}

@MainActor
enum WebAuth {
    private final class Anchor: NSObject, ASWebAuthenticationPresentationContextProviding {
        func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
            MainActor.assumeIsolated {
                UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first ?? ASPresentationAnchor()
            }
        }
    }

    private static let anchor = Anchor()
    private static var current: ASWebAuthenticationSession?

    static func start(url: URL, scheme: String) async throws -> URL {
        try await withCheckedThrowingContinuation { cont in
            let handler: ASWebAuthenticationSession.CompletionHandler = { callback, error in
                if let callback { cont.resume(returning: callback) }
                else { cont.resume(throwing: error ?? MonoError.server("Sign-in was cancelled")) }
            }
            let session: ASWebAuthenticationSession
            if #available(iOS 17.4, *) {
                session = ASWebAuthenticationSession(url: url, callback: .customScheme(scheme), completionHandler: handler)
            } else {
                session = ASWebAuthenticationSession(url: url, callbackURLScheme: scheme, completionHandler: handler)
            }
            session.presentationContextProvider = anchor
            session.prefersEphemeralWebBrowserSession = false
            current = session
            session.start()
        }
    }
}
