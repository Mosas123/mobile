import AuthenticationServices
import MonochromeCore
import SwiftUI

extension ScrobbleService {
    var label: String {
        switch self {
        case .lastFm: "Last.fm"
        case .libreFm: "Libre.fm"
        case .sonosphere: "Sonosphere"
        case .listenBrainz: "ListenBrainz"
        case .maloja: "Maloja"
        }
    }
}

private enum ScrobbleSheet: Identifiable {
    case lastfmLogin, lastfmKeys, listenBrainz, maloja
    var id: Self { self }
}

private struct ScrobbleTitle: View {
    let title: String

    var body: some View {
        Text(title.uppercased())
            .mono(.labelSmall)
            .tracking(0.8)
            .foregroundStyle(Mono.muted)
            .padding(.horizontal, 20)
            .padding(.top, 24)
            .padding(.bottom, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct ScrobbleRow<Trailing: View>: View {
    let title: String
    let subtitle: String
    var action: (() -> Void)?
    @ViewBuilder var trailing: Trailing

    var body: some View {
        let content = HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).mono(.titleMedium).foregroundStyle(Mono.text)
                Text(subtitle).mono(.bodyMedium).foregroundStyle(Mono.muted).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            trailing
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 10)
        .contentShape(Rectangle())
        if let action {
            Button(action: action) { content }.buttonStyle(RowPressStyle())
        } else {
            content
        }
    }
}

private struct ScrobbleToggle: View {
    let title: String
    let subtitle: String
    let on: Bool
    let set: (Bool) -> Void

    var body: some View {
        ScrobbleRow(title: title, subtitle: subtitle, action: { set(!on) }) {
            Toggle("", isOn: Binding(get: { on }, set: set)).labelsHidden().toggleStyle(MonoToggleStyle())
        }
    }
}

private struct RowButton: View {
    let title: String
    var danger = false
    let action: () -> Void

    var body: some View {
        Button(title, action: action)
            .font(.system(size: 14, weight: .semibold))
            .foregroundStyle(danger ? Mono.error : Mono.text)
            .padding(8)
    }
}

struct ScrobblingScreen: View {
    @Environment(Router.self) private var router
    @Environment(\.dismiss) private var dismiss
    @State private var hook = ScrobbleHook.shared
    @State private var busy: ScrobbleService?
    @State private var sheet: ScrobbleSheet?
    @State private var disconnecting: ScrobbleService?
    @State private var threshold: Double = 75

    var body: some View {
        let s = hook.state
        ScrollView {
            VStack(spacing: 0) {
                HStack(spacing: 4) {
                    IconButton(icon: "chevron.left", size: 18, frame: 44) { dismiss() }
                    Text("Scrobbling").mono(.titleLarge).foregroundStyle(Mono.text)
                    Spacer()
                }
                .padding(.horizontal, 4)
                .padding(.vertical, 4)
                ScrobbleTitle(title: "General")
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text("Scrobble threshold").mono(.titleMedium).foregroundStyle(Mono.text)
                        Spacer()
                        Text("\(Int(threshold))%").mono(.titleSmall).foregroundStyle(Mono.muted).monospacedDigit()
                    }
                    Text("How much of a track to play before scrobbling, up to 4 minutes").mono(.bodyMedium).foregroundStyle(Mono.muted)
                    Slider(value: $threshold, in: 10...100, step: 5) { editing in
                        if !editing { set { hook.core.setThreshold(percent: UInt32(threshold)) } }
                    }
                    .tint(Mono.text)
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 10)
                if s.queued > 0 {
                    ScrobbleRow(title: "Waiting to send", subtitle: s.queued == 1 ? "1 item will be sent when you're online" : "\(s.queued) items will be sent when you're online") {
                        RowButton(title: "Retry") { hook.core.flush() }
                    }
                }
                ForEach([ScrobbleService.sonosphere, .lastFm, .libreFm], id: \.self) { service in
                    divider
                    ScrobbleTitle(title: service.label)
                    serviceSection(service, s)
                }
                divider
                ScrobbleTitle(title: "ListenBrainz")
                if let a = account(.listenBrainz, s) {
                    ScrobbleRow(title: "User token", subtitle: a.connected ? (a.username.map { "Connected as \($0)" } ?? "Token saved") : "Found on your ListenBrainz profile page", action: { sheet = .listenBrainz }) {
                        chevron
                    }
                    if a.connected {
                        ScrobbleToggle(title: "ListenBrainz scrobbling", subtitle: "Submit listens to ListenBrainz", on: a.enabled) { v in set { hook.core.setEnabled(service: .listenBrainz, enabled: v) } }
                        ScrobbleToggle(title: "Love on like", subtitle: "Love tracks on ListenBrainz when you like them", on: a.loveOnLike) { v in set { hook.core.setLoveOnLike(service: .listenBrainz, love: v) } }
                        ScrobbleRow(title: "Disconnect", subtitle: "Remove your ListenBrainz token from this device", action: { disconnecting = .listenBrainz }) { EmptyView() }
                    }
                }
                divider
                ScrobbleTitle(title: "Maloja")
                if let a = account(.maloja, s) {
                    ScrobbleRow(title: "Server", subtitle: a.connected ? s.malojaUrl.replacingOccurrences(of: "https://", with: "") : "Submit listens to a self-hosted Maloja server", action: { sheet = .maloja }) {
                        chevron
                    }
                    if a.connected {
                        ScrobbleToggle(title: "Maloja scrobbling", subtitle: "Submit listens to your Maloja server", on: a.enabled) { v in set { hook.core.setEnabled(service: .maloja, enabled: v) } }
                        ScrobbleRow(title: "Disconnect", subtitle: "Remove your Maloja API key from this device", action: { disconnecting = .maloja }) { EmptyView() }
                    }
                }
                Color.clear.frame(height: 24)
            }
        }
        .background(Mono.black)
        .hideNavBar()
        .onAppear {
            hook.refresh()
            threshold = Double(hook.state.threshold)
            hook.core.flush()
        }
        .sheet(item: $sheet) { which in
            switch which {
            case .lastfmLogin: LastFmLoginSheet { connected($0, .lastFm) }
            case .lastfmKeys: LastFmKeysSheet(state: s) { hook.refresh() }
            case .listenBrainz: ListenBrainzSheet(state: s) { hook.refresh() }
            case .maloja: MalojaSheet(state: s) { hook.refresh() }
            }
        }
        .alert(disconnecting.map { "Disconnect from \($0.label)?" } ?? "", isPresented: Binding(get: { disconnecting != nil }, set: { if !$0 { disconnecting = nil } })) {
            Button("Cancel", role: .cancel) {}
            Button("Disconnect", role: .destructive) {
                if let d = disconnecting { set { hook.core.disconnect(service: d) } }
            }
        } message: {
            Text("Unsent scrobbles for this service will be discarded.")
        }
    }

    private var divider: some View {
        Rectangle().fill(Mono.line).frame(height: 1).padding(.top, 12)
    }

    private var chevron: some View {
        Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Mono.faint)
    }

    private func account(_ service: ScrobbleService, _ s: ScrobbleState) -> ScrobbleAccount? {
        s.accounts.first { $0.service == service }
    }

    @ViewBuilder
    private func serviceSection(_ service: ScrobbleService, _ s: ScrobbleState) -> some View {
        if let a = account(service, s) {
            ScrobbleRow(title: a.connected ? "Connected as \(a.username ?? service.label)" : "Not connected", subtitle: a.connected ? "Scrobbles go to your \(service.label) profile" : "Connect your \(service.label) account to scrobble tracks") {
                if busy == service {
                    Spinner(color: Mono.muted, lineWidth: 2).frame(width: 20, height: 20).padding(8)
                } else if a.connected {
                    RowButton(title: "Disconnect", danger: true) { disconnecting = service }
                } else {
                    RowButton(title: "Connect") { connect(service) }.disabled(busy != nil)
                }
            }
            if a.connected {
                ScrobbleToggle(title: "Enable scrobbling", subtitle: "Scrobble played tracks to \(service.label)", on: a.enabled) { v in set { hook.core.setEnabled(service: service, enabled: v) } }
                ScrobbleToggle(title: "Love on like", subtitle: "Love tracks on \(service.label) when you like them", on: a.loveOnLike) { v in set { hook.core.setLoveOnLike(service: service, love: v) } }
            } else if service == .lastFm {
                ScrobbleRow(title: "Sign in with password", subtitle: "Use your Last.fm username and password instead", action: { sheet = .lastfmLogin }) { chevron }
            }
            if service == .lastFm {
                ScrobbleRow(title: "Custom API credentials", subtitle: s.lastfmCustom ? "Using your own API key" : "Use your own Last.fm API key and secret", action: { sheet = .lastfmKeys }) { chevron }
            }
        }
    }

    private func set(_ work: () -> Void) {
        work()
        hook.refresh()
    }

    private func connected(_ name: String, _ service: ScrobbleService) {
        hook.refresh()
        router.showToast("Connected to \(service.label) as \(name)")
    }

    private func connect(_ service: ScrobbleService) {
        busy = service
        let core = hook.core
        Task {
            defer { busy = nil }
            do {
                guard let url = URL(string: try await core.beginAuth(service: service)) else { return }
                let name: String
                do {
                    let callback = try await WebAuth.start(url: url, scheme: AccountStore.callbackScheme)
                    name = try await core.completeAuth(service: service, callback: callback.absoluteString)
                } catch let e as ASWebAuthenticationSessionError where e.code == .canceledLogin {
                    guard let n = try? await core.completeAuth(service: service, callback: nil) else {
                        core.cancelAuth()
                        return
                    }
                    name = n
                }
                connected(name, service)
            } catch {
                router.showToast(scrobbleMessage(error))
            }
        }
    }
}

func scrobbleMessage(_ error: Error) -> String {
    if let e = error as? CoreError {
        switch e {
        case .SessionRequired: return "Session expired"
        case .Api(let m), .Network(let m), .Malformed(let m), .Internal(let m): return m
        }
    }
    return error.localizedDescription
}

private struct ScrobbleField: View {
    let label: String
    let placeholder: String
    @Binding var text: String
    var secure = false
    var hint: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label).mono(.labelMedium).foregroundStyle(Mono.muted)
            Group {
                if secure {
                    SecureField("", text: $text, prompt: Text(placeholder).foregroundStyle(Mono.faint))
                } else {
                    TextField("", text: $text, prompt: Text(placeholder).foregroundStyle(Mono.faint))
                }
            }
            .accessibilityLabel(label)
            .font(.system(size: 16))
            .foregroundStyle(Mono.text)
            .tint(Mono.text)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .background(Mono.elevated, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            if let hint {
                Text(hint).mono(.bodySmall).foregroundStyle(Mono.faint)
            }
        }
    }
}

private struct SheetError: View {
    let error: String?

    var body: some View {
        if let error { Text(error).mono(.bodySmall).foregroundStyle(Mono.error) }
    }
}

private struct LastFmLoginSheet: View {
    let onDone: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var username = ""
    @State private var password = ""
    @State private var busy = false
    @State private var error: String?

    var body: some View {
        let canSave = !busy && !username.trimmingCharacters(in: .whitespaces).isEmpty && !password.isEmpty
        EditorScaffold(title: "Last.fm", confirm: busy ? "Signing in…" : "Login", canSave: canSave) { save() } content: {
            Text("Enter your Last.fm credentials. Your password is sent only to Last.fm.").mono(.bodyMedium).foregroundStyle(Mono.muted)
            ScrobbleField(label: "Username", placeholder: "Username", text: $username).textContentType(.username)
            ScrobbleField(label: "Password", placeholder: "Password", text: $password, secure: true).textContentType(.password)
            SheetError(error: error)
        }
        .interactiveDismissDisabled(busy)
    }

    private func save() {
        busy = true
        error = nil
        let core = ScrobbleHook.shared.core
        Task {
            defer { busy = false }
            do {
                let name = try await core.loginLastfm(username: username, password: password)
                onDone(name)
                dismiss()
            } catch {
                self.error = scrobbleMessage(error)
            }
        }
    }
}

private struct LastFmKeysSheet: View {
    let state: ScrobbleState
    let onDone: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var custom = false
    @State private var key = ""
    @State private var secret = ""

    var body: some View {
        EditorScaffold(title: "Custom API credentials", confirm: "Save", canSave: !custom || (!key.isEmpty && !secret.isEmpty)) { save() } content: {
            Toggle(isOn: $custom) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Use custom API credentials").mono(.titleMedium).foregroundStyle(Mono.text)
                    Text("Use your own Last.fm API key and secret").mono(.bodyMedium).foregroundStyle(Mono.muted)
                }
            }
            .toggleStyle(MonoToggleStyle())
            if custom {
                ScrobbleField(label: "API key", placeholder: "API key", text: $key)
                ScrobbleField(label: "API secret", placeholder: "API secret", text: $secret, secure: true, hint: "Reconnect after saving")
            }
        }
        .onAppear {
            custom = state.lastfmCustom
            key = state.lastfmApiKey
            secret = state.lastfmApiSecret
        }
    }

    private func save() {
        ScrobbleHook.shared.core.setLastfmCredentials(custom: custom, apiKey: key, apiSecret: secret)
        onDone()
        dismiss()
    }
}

private struct ListenBrainzSheet: View {
    let state: ScrobbleState
    let onDone: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var token = ""
    @State private var url = ""
    @State private var busy = false
    @State private var error: String?

    var body: some View {
        EditorScaffold(title: "ListenBrainz", confirm: busy ? "Checking…" : "Save", canSave: !busy) { save() } content: {
            Text("Submit listens to ListenBrainz. Leave the token empty to disconnect.").mono(.bodyMedium).foregroundStyle(Mono.muted)
            ScrobbleField(label: "User token", placeholder: "Enter token", text: $token, secure: true, hint: "Found on your ListenBrainz profile page")
            ScrobbleField(label: "Custom API URL", placeholder: "https://api.listenbrainz.org", text: $url, hint: "Optional; leave empty for the official server")
                .keyboardType(.URL)
            SheetError(error: error)
        }
        .interactiveDismissDisabled(busy)
        .onAppear {
            token = state.listenbrainzToken
            url = state.listenbrainzUrl
        }
    }

    private func save() {
        busy = true
        error = nil
        let core = ScrobbleHook.shared.core
        Task {
            defer { busy = false }
            do {
                _ = try await core.setListenbrainz(token: token, url: url)
                onDone()
                dismiss()
            } catch {
                self.error = scrobbleMessage(error)
            }
        }
    }
}

private struct MalojaSheet: View {
    let state: ScrobbleState
    let onDone: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var url = ""
    @State private var key = ""

    var body: some View {
        EditorScaffold(title: "Maloja", confirm: "Save", canSave: true) { save() } content: {
            Text("Submit listens to a self-hosted Maloja server.").mono(.bodyMedium).foregroundStyle(Mono.muted)
            ScrobbleField(label: "Server URL", placeholder: "https://maloja.example.com", text: $url, hint: "Your Maloja instance URL")
                .keyboardType(.URL)
            ScrobbleField(label: "API key", placeholder: "Enter API key", text: $key, secure: true, hint: "Found in your Maloja settings")
        }
        .onAppear {
            url = state.malojaUrl
            key = state.malojaKey
        }
    }

    private func save() {
        ScrobbleHook.shared.core.setMaloja(url: url, apiKey: key)
        onDone()
        dismiss()
    }
}
