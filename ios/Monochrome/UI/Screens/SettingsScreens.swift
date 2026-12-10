import AuthenticationServices
import SwiftUI

private struct GroupTitle: View {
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

private struct GroupDivider: View {
    var body: some View {
        Rectangle().fill(Mono.line).frame(height: 1).padding(.top, 12)
    }
}

private struct SettingRow<Trailing: View>: View {
    let title: String
    let subtitle: String
    var danger = false
    var action: (() -> Void)?
    @ViewBuilder var trailing: Trailing

    var body: some View {
        let content = HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).mono(.titleMedium).foregroundStyle(danger ? Mono.error : Mono.text)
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

extension SettingRow where Trailing == EmptyView {
    init(title: String, subtitle: String, danger: Bool = false, action: (() -> Void)? = nil) {
        self.init(title: title, subtitle: subtitle, danger: danger, action: action) { EmptyView() }
    }
}

private struct ScreenBar: View {
    let title: String
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        HStack(spacing: 4) {
            IconButton(icon: "chevron.left", size: 18, frame: 44) { dismiss() }
            Text(title).mono(.titleLarge).foregroundStyle(Mono.text)
            Spacer()
        }
        .padding(.horizontal, 4)
        .padding(.vertical, 4)
    }
}

struct SettingsScreen: View {
    @Environment(LibraryStore.self) private var library
    @Environment(DownloadStore.self) private var downloads
    @Environment(PlayerEngine.self) private var player
    @Environment(AccountStore.self) private var account
    @Environment(Router.self) private var router
    @Environment(\.openURL) private var openURL
    @State private var cacheBytes = -1
    @State private var editingAPI = false
    @State private var removingDownloads = false

    var body: some View {
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
        ScrollView {
            VStack(spacing: 0) {
                ScreenBar(title: "Settings")
                GroupTitle(title: "Account")
                Button { router.open(account.user == nil ? .login : .account) } label: {
                    HStack(spacing: 14) {
                        if let u = account.user {
                            Artwork(url: account.profile?.avatarUrl ?? u.image, circle: true, pixels: 132).frame(width: 44, height: 44)
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            Text(account.user.map { account.profile?.displayName ?? $0.name ?? account.profile?.username ?? "Your account" } ?? "Sign in")
                                .mono(.titleMedium).foregroundStyle(Mono.text)
                            Text(account.user.map(\.email) ?? "Sync your library and playlists with monochrome.st")
                                .mono(.bodyMedium).foregroundStyle(Mono.muted)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Mono.faint)
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 10)
                    .contentShape(Rectangle())
                }
                .buttonStyle(RowPressStyle())
                GroupDivider()
                GroupTitle(title: "Streaming quality")
                ForEach(StreamQuality.allCases, id: \.self) { q in
                    SettingRow(title: q.label, subtitle: q.detail, action: { player.setQuality(q) }) {
                        Radio(on: library.state.quality == q)
                    }
                }
                Text("Applies to songs you start after changing it.")
                    .mono(.bodySmall).foregroundStyle(Mono.faint)
                    .padding(.horizontal, 20).padding(.vertical, 4)
                    .frame(maxWidth: .infinity, alignment: .leading)
                GroupDivider()
                GroupTitle(title: "Playback")
                SettingRow(title: "Autoplay", subtitle: "Keep playing similar songs when your queue ends", action: { player.setAutoplay(!library.state.autoplay) }) {
                    Toggle("", isOn: Binding(get: { library.state.autoplay }, set: { player.setAutoplay($0) }))
                        .labelsHidden().toggleStyle(MonoToggleStyle())
                }
                SettingRow(title: "Offline mode", subtitle: "Only play downloaded songs", action: { downloads.setOffline(!downloads.offlineMode) }) {
                    Toggle("", isOn: Binding(get: { downloads.offlineMode }, set: { downloads.setOffline($0) }))
                        .labelsHidden().toggleStyle(MonoToggleStyle())
                }
                GroupDivider()
                GroupTitle(title: "Storage")
                SettingRow(title: "Downloads", subtitle: "\(formatBytes(downloads.content.usedBytes)) · \(plural(downloads.done.count, "song"))") {
                    if !downloads.entries.isEmpty {
                        Button("Remove all") { removingDownloads = true }
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(Mono.error)
                            .padding(8)
                    }
                }
                SettingRow(title: "Download quality", subtitle: downloads.content.quality.map { "\($0.label) · \($0.detail)" } ?? "Same as streaming") {
                    Menu {
                        Picker("Download quality", selection: Binding(get: { downloads.content.quality }, set: { downloads.setQuality($0) })) {
                            Text("Same as streaming").tag(StreamQuality?.none)
                            ForEach(StreamQuality.allCases, id: \.self) { Text($0.label).tag(StreamQuality?.some($0)) }
                        }
                    } label: {
                        Image(systemName: "chevron.up.chevron.down")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(Mono.muted)
                            .frame(width: 40, height: 40)
                            .contentShape(Rectangle())
                    }
                    .accessibilityLabel("Download quality")
                }
                SettingRow(title: "Download liked songs", subtitle: "Keep every liked song available offline", action: { downloads.setDownloadLiked(!downloads.content.downloadLiked) }) {
                    Toggle("", isOn: Binding(get: { downloads.content.downloadLiked }, set: { downloads.setDownloadLiked($0) }))
                        .labelsHidden().toggleStyle(MonoToggleStyle())
                }
                SettingRow(title: "Artwork cache", subtitle: cacheBytes < 0 ? "Calculating…" : String(format: "%.1f MB of 256 MB used", Double(cacheBytes) / 1_048_576)) {
                    Button("Clear") {
                        Task {
                            await ImagePipeline.shared.clear()
                            cacheBytes = await ImagePipeline.shared.diskUsage
                            router.showToast("Cache cleared")
                        }
                    }
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(Mono.text)
                    .padding(8)
                }
                GroupDivider()
                GroupTitle(title: "Advanced")
                SettingRow(title: "API URL", subtitle: library.apiRoot.map { $0.replacingOccurrences(of: "https://", with: "") } ?? "Default") { editingAPI = true }
                GroupDivider()
                GroupTitle(title: "About")
                SettingRow(title: "Monochrome", subtitle: "Version \(version) · monochrome.st") { openURL(URL(string: "https://monochrome.st")!) }
                SettingRow(title: "Support Monochrome", subtitle: "Monochrome is free and runs on donations.") { openURL(URL(string: "https://monochrome.st/donate")!) }
                Color.clear.frame(height: 24)
            }
        }
        .background(Mono.black)
        .hideNavBar()
        .task { cacheBytes = await ImagePipeline.shared.diskUsage }
        .sheet(isPresented: $editingAPI) { APIEditor() }
        .alert("Remove all downloads?", isPresented: $removingDownloads) {
            Button("Cancel", role: .cancel) {}
            Button("Remove all", role: .destructive) {
                downloads.removeAll()
                router.showToast("Downloads removed")
            }
        } message: {
            Text("Downloaded songs will be removed from this device. Your library isn't affected.")
        }
    }
}

private struct Radio: View {
    let on: Bool

    var body: some View {
        ZStack {
            Circle().strokeBorder(on ? Mono.text : Mono.faint, lineWidth: 2)
            Circle().fill(Mono.text).padding(5).scaleEffect(on ? 1 : 0.01).opacity(on ? 1 : 0)
        }
        .frame(width: 22, height: 22)
        .animation(.spring(ratio: 0.6, stiffness: 600), value: on)
        .padding(.horizontal, 10)
    }
}

private struct APIEditor: View {
    @Environment(AppModel.self) private var model
    @Environment(LibraryStore.self) private var library
    @Environment(Router.self) private var router
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @State private var error: String?
    @State private var testing = false

    var body: some View {
        let custom = library.apiRoot != nil
        EditorScaffold(title: "Custom API URL", confirm: "Save", canSave: !testing) { save() } content: {
            Text("Point the app at your own Monochrome-compatible API. Search, albums, artists and streaming will use it.")
                .mono(.bodyMedium).foregroundStyle(Mono.muted)
            EditorField(label: "https://your-api.example.com", text: Binding(get: { text }, set: { text = $0; error = nil }), keyboard: .URL, error: error != nil, hint: error ?? (testing ? "Checking…" : nil))
                .disabled(testing)
            if custom {
                Button("Reset to default") {
                    library.setAPIRoot(nil)
                    router.showToast("Using default API")
                    dismiss()
                }
                .font(.system(size: 15, weight: .medium))
                .foregroundStyle(Mono.muted)
                .disabled(testing)
            }
        }
        .onAppear { text = library.apiRoot ?? "" }
        .interactiveDismissDisabled(testing)
    }

    private func save() {
        guard let root = model.data.normalizeAPIRoot(text) else {
            if text.trimmingCharacters(in: .whitespaces).isEmpty {
                library.setAPIRoot(nil)
                dismiss()
            } else {
                error = "Enter a valid URL"
            }
            return
        }
        testing = true
        Task {
            let ok = await model.data.validateAPI(root)
            testing = false
            if ok {
                library.setAPIRoot(root)
                router.showToast("API URL saved")
                dismiss()
            } else {
                error = "Couldn't reach a compatible API at that URL"
            }
        }
    }
}

private enum LoginMode { case signIn, signUp, reset }

struct LoginScreen: View {
    @Environment(AccountStore.self) private var account
    @Environment(Router.self) private var router
    @Environment(\.dismiss) private var dismiss
    @State private var mode = LoginMode.signIn
    @State private var email = ""
    @State private var password = ""
    @State private var showPassword = false
    @State private var busy = false
    @State private var error: String?
    @State private var notice: String?
    @FocusState private var focus: Field?

    private enum Field { case email, password }

    var body: some View {
        let trimmed = email.trimmingCharacters(in: .whitespaces)
        let emailValid = trimmed.count >= 3 && trimmed.contains("@") && (trimmed.split(separator: "@").last?.contains(".") ?? false)
        let canSubmit = !busy && emailValid && {
            switch mode {
            case .signIn: !password.isEmpty
            case .signUp: password.count >= 8
            case .reset: true
            }
        }()
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                IconButton(icon: "chevron.left", size: 18, frame: 44) { dismiss() }
                    .padding(.leading, -20)
                    .padding(.bottom, 4)
                Text(mode == .signIn ? "Sign in" : mode == .signUp ? "Create account" : "Reset password")
                    .mono(.headlineLarge).foregroundStyle(Mono.text)
                    .contentTransition(.opacity)
                Text(mode == .reset ? "Enter your email and we'll send you a link to set a new password." : "Your liked songs, albums, artists, history and playlists stay in sync with monochrome.st.")
                    .mono(.bodyMedium).foregroundStyle(Mono.muted)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.bottom, 4)
                if mode != .reset {
                    Button { discord() } label: {
                        Text("Continue with Discord").mono(.titleSmall).foregroundStyle(Mono.text)
                            .frame(maxWidth: .infinity).frame(height: 50)
                            .background(Mono.elevated, in: Capsule())
                    }
                    .buttonStyle(PressStyle(scale: 0.97))
                    .disabled(busy)
                    HStack(spacing: 12) {
                        Rectangle().fill(Mono.line).frame(height: 1)
                        Text("or").mono(.labelMedium).foregroundStyle(Mono.faint)
                        Rectangle().fill(Mono.line).frame(height: 1)
                    }
                    .padding(.vertical, 4)
                }
                LoginField(placeholder: "Email", text: Binding(get: { email }, set: { email = $0.trimmingCharacters(in: .whitespaces) }), secure: false, reveal: .constant(false))
                    .keyboardType(.emailAddress)
                    .textContentType(.username)
                    .focused($focus, equals: .email)
                    .submitLabel(mode == .reset ? .done : .next)
                    .onSubmit { if mode == .reset { submit(canSubmit) } else { focus = .password } }
                if mode != .reset {
                    LoginField(placeholder: "Password", text: $password, secure: !showPassword, reveal: $showPassword)
                        .textContentType(mode == .signUp ? .newPassword : .password)
                        .focused($focus, equals: .password)
                        .submitLabel(.done)
                        .onSubmit { submit(canSubmit) }
                    if mode == .signUp {
                        Text("At least 8 characters").mono(.bodySmall).foregroundStyle(Mono.faint).padding(.leading, 4)
                    }
                }
                if let error { Text(error).mono(.bodyMedium).foregroundStyle(Mono.error) }
                if let notice { Text(notice).mono(.bodyMedium).foregroundStyle(Mono.text) }
                Button { submit(canSubmit) } label: {
                    ZStack {
                        if busy {
                            Spinner(color: Mono.muted, lineWidth: 2).frame(width: 22, height: 22)
                        } else {
                            Text(mode == .signIn ? "Sign in" : mode == .signUp ? "Create account" : "Send reset link")
                                .mono(.titleSmall)
                                .foregroundStyle(canSubmit ? .black : Mono.faint)
                        }
                    }
                    .frame(maxWidth: .infinity).frame(height: 50)
                    .background(canSubmit ? Mono.text : Mono.elevated, in: Capsule())
                }
                .buttonStyle(PressStyle(scale: 0.97))
                .disabled(!canSubmit)
                VStack(spacing: 4) {
                    switch mode {
                    case .signIn:
                        Button("Forgot password?") { switchMode(.reset) }.foregroundStyle(Mono.muted)
                        Button("New here? Create an account") { switchMode(.signUp); notice = nil }.foregroundStyle(Mono.text)
                    case .signUp, .reset:
                        Button("Already have an account? Sign in") { switchMode(.signIn) }.foregroundStyle(Mono.text)
                    }
                }
                .font(.system(size: 14, weight: .medium))
                .buttonStyle(.plain)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 6)
                Text("Your password is sent only to api.monochrome.st.")
                    .mono(.bodySmall).foregroundStyle(Mono.faint)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
                    .padding(.bottom, 24)
            }
            .padding(.horizontal, 24)
            .padding(.top, 4)
            .animation(.spring(ratio: 0.9, stiffness: 400), value: mode)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(Mono.black)
        .hideNavBar()
        .onChange(of: account.authSerial) {
            if case .signedIn = account.lastAuth { dismiss() }
        }
    }

    private func switchMode(_ m: LoginMode) {
        mode = m
        error = nil
    }

    private func run(_ block: @escaping @MainActor () async throws -> Void) {
        guard !busy else { return }
        focus = nil
        busy = true
        error = nil
        notice = nil
        Task {
            do { try await block() } catch {
                if (error as? ASWebAuthenticationSessionError)?.code != .canceledLogin { self.error = error.localizedDescription }
            }
            busy = false
        }
    }

    private func submit(_ canSubmit: Bool) {
        guard canSubmit else { return }
        switch mode {
        case .signIn:
            run { try await account.signIn(email: email, password: password) }
        case .signUp:
            run {
                if try await !account.signUp(email: email, password: password) {
                    notice = "Check your inbox to verify your email, then sign in."
                    mode = .signIn
                }
            }
        case .reset:
            run {
                try await account.resetPassword(email: email)
                notice = "If an account exists for that email, a reset link is on its way."
                mode = .signIn
            }
        }
    }

    private func discord() {
        run { try await account.signInWithDiscord() }
    }
}

private struct LoginField: View {
    let placeholder: String
    @Binding var text: String
    let secure: Bool
    @Binding var reveal: Bool

    var body: some View {
        HStack(spacing: 0) {
            Group {
                if secure {
                    SecureField("", text: $text, prompt: Text(placeholder).foregroundStyle(Mono.faint))
                } else {
                    TextField("", text: $text, prompt: Text(placeholder).foregroundStyle(Mono.faint))
                }
            }
            .font(.system(size: 16))
            .foregroundStyle(Mono.text)
            .tint(Mono.text)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .frame(height: 52)
            if placeholder == "Password" {
                Button { reveal.toggle() } label: {
                    Image(systemName: reveal ? "eye.slash" : "eye").font(.system(size: 16)).foregroundStyle(Mono.muted).frame(width: 44, height: 44)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.leading, 16)
        .padding(.trailing, 4)
        .background(Mono.elevated, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

private enum AccountDialog: Identifiable {
    case edit, signOut, clear
    var id: Self { self }
}

struct AccountScreen: View {
    @Environment(AccountStore.self) private var account
    @Environment(Router.self) private var router
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var dialog: AccountDialog?
    @State private var alsoLocal = false

    var body: some View {
        Group {
            if let u = account.user {
                let profile = account.profile
                ScrollView {
                    VStack(spacing: 0) {
                        ScreenBar(title: "Account")
                        VStack(spacing: 0) {
                            Artwork(url: profile?.avatarUrl ?? u.image, circle: true, pixels: 336).frame(width: 112, height: 112).padding(.bottom, 16)
                            Text(profile?.displayName ?? u.name ?? profile?.username ?? "Your account").mono(.headlineMedium).foregroundStyle(Mono.text)
                            if let h = profile?.username { Text("@\(h)").mono(.bodyLarge).foregroundStyle(Mono.muted) }
                            Text(u.email).mono(.bodyMedium).foregroundStyle(Mono.faint).padding(.top, 2)
                        }
                        .padding(.vertical, 16)
                        GroupTitle(title: "Profile")
                        SettingRow(title: "Edit profile", subtitle: "Display name, username and avatar") { dialog = .edit }
                        if let h = profile?.username {
                            SettingRow(title: "View profile on the web", subtitle: "monochrome.st/user/@\(h)") {
                                let enc = h.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? h
                                if let url = URL(string: "https://monochrome.st/user/@" + enc) { openURL(url) }
                            }
                        }
                        GroupDivider()
                        GroupTitle(title: "Sync")
                        SettingRow(title: "Sync now", subtitle: syncText, action: account.sync.syncing ? nil : { account.syncNow() }) {
                            if account.sync.syncing { Spinner(color: Mono.muted, lineWidth: 2).frame(width: 20, height: 20) }
                        }
                        SettingRow(title: "Clear cloud data", subtitle: "Remove your synced library, history and playlists from the server", danger: true) {
                            alsoLocal = false
                            dialog = .clear
                        }
                        GroupDivider()
                        GroupTitle(title: "Session")
                        SettingRow(title: "Sign out", subtitle: "Your library stays on this device") { dialog = .signOut }
                        Color.clear.frame(height: 24)
                    }
                }
            } else {
                Color.clear.onAppear { dismiss() }
            }
        }
        .background(Mono.black)
        .hideNavBar()
        .sheet(isPresented: Binding(get: { dialog == .edit }, set: { if !$0 { dialog = nil } })) { ProfileEditor() }
        .alert("Sign out?", isPresented: Binding(get: { dialog == .signOut }, set: { if !$0 { dialog = nil } })) {
            Button("Cancel", role: .cancel) {}
            Button("Sign out") {
                Task {
                    await account.signOut()
                }
            }
        } message: {
            Text("Your library and playlists stay on this device but stop syncing until you sign in again.")
        }
        .sheet(isPresented: Binding(get: { dialog == .clear }, set: { if !$0 { dialog = nil } })) {
            ClearCloudSheet(alsoLocal: $alsoLocal) {
                dialog = nil
                let local = alsoLocal
                Task {
                    do {
                        try await account.clearCloud(alsoLocal: local)
                        await account.signOut()
                        router.showToast("Cloud data cleared")
                    } catch {
                        router.showToast(error.localizedDescription)
                    }
                }
            }
        }
    }

    private var syncText: String {
        let s = account.sync
        if s.syncing { return "Syncing…" }
        if let e = s.error { return e }
        if let d = s.lastSynced { return "Last synced " + d.formatted(.relative(presentation: .named)) }
        return "Library, history and playlists sync automatically"
    }
}

private struct ClearCloudSheet: View {
    @Binding var alsoLocal: Bool
    let onConfirm: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Clear cloud data?").mono(.titleLarge).foregroundStyle(Mono.text)
            Text("This permanently removes your liked songs, albums, artists, history, playlists and folders from your Monochrome account, then signs you out. This can't be undone.")
                .mono(.bodyMedium).foregroundStyle(Mono.muted).fixedSize(horizontal: false, vertical: true)
            Button { alsoLocal.toggle() } label: {
                HStack(spacing: 12) {
                    RoundedRectangle(cornerRadius: 5).strokeBorder(alsoLocal ? Mono.text : Mono.faint, lineWidth: 2)
                        .background(RoundedRectangle(cornerRadius: 5).fill(alsoLocal ? Mono.text : .clear))
                        .overlay { if alsoLocal { Image(systemName: "checkmark").font(.system(size: 12, weight: .bold)).foregroundStyle(.black) } }
                        .frame(width: 22, height: 22)
                    Text("Also clear this device").mono(.bodyMedium).foregroundStyle(Mono.text)
                }
            }
            .buttonStyle(.plain)
            HStack(spacing: 10) {
                Spacer()
                Button("Cancel") { dismiss() }.foregroundStyle(Mono.muted).padding(.horizontal, 14).frame(height: 40)
                Button("Clear", action: onConfirm).foregroundStyle(Mono.error).fontWeight(.semibold).padding(.horizontal, 14).frame(height: 40)
            }
            .font(.system(size: 15, weight: .medium))
        }
        .padding(24)
        .sizedSheet()
    }
}

private struct ProfileEditor: View {
    @Environment(AccountStore.self) private var account
    @Environment(Router.self) private var router
    @Environment(\.dismiss) private var dismiss
    @State private var displayName = ""
    @State private var username = ""
    @State private var avatar = ""
    @State private var usernameError: String?
    @State private var error: String?
    @State private var busy = false

    var body: some View {
        let avatarInvalid = !avatar.trimmingCharacters(in: .whitespaces).isEmpty && !isImageURL(avatar)
        let canSave = !busy && !username.trimmingCharacters(in: .whitespaces).isEmpty && !avatarInvalid
        EditorScaffold(title: "Edit profile", confirm: busy ? "Saving…" : "Save", canSave: canSave) { save() } content: {
            EditorField(label: "Display name", text: Binding(get: { displayName }, set: { displayName = String($0.prefix(64)) }))
            EditorField(label: "Username", text: Binding(get: { username }, set: { username = String($0.replacingOccurrences(of: " ", with: "").prefix(32)); usernameError = nil }), keyboard: .asciiCapable, error: usernameError != nil, hint: usernameError ?? (username.isEmpty ? "Username cannot be empty" : nil))
            EditorField(label: "Avatar image URL", text: $avatar, keyboard: .URL, error: avatarInvalid, hint: avatarInvalid ? "Use an https:// image link" : nil)
            if let error { Text(error).mono(.bodySmall).foregroundStyle(Mono.error) }
        }
        .interactiveDismissDisabled(busy)
        .onAppear {
            displayName = account.profile?.displayName ?? account.user?.name ?? ""
            username = account.profile?.username ?? ""
            avatar = account.profile?.avatarUrl ?? ""
        }
    }

    private func save() {
        let newName = username.trimmingCharacters(in: .whitespaces)
        busy = true
        error = nil
        usernameError = nil
        Task {
            defer { busy = false }
            do {
                if newName != account.profile?.username, try await account.isUsernameTaken(newName) {
                    usernameError = "Username is already taken"
                    return
                }
                try await account.updateProfile(
                    username: newName,
                    displayName: displayName.trimmingCharacters(in: .whitespaces),
                    avatar: avatar.trimmingCharacters(in: .whitespaces)
                )
                router.showToast("Profile saved")
                dismiss()
            } catch {
                self.error = error.localizedDescription
            }
        }
    }
}
