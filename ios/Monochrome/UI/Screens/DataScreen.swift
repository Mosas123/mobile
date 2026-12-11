import MonochromeCore
import SwiftUI
import UIKit
import UniformTypeIdentifiers

private struct DataGroupTitle: View {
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

private struct DataDivider: View {
    var body: some View {
        Rectangle().fill(Mono.line).frame(height: 1).padding(.top, 12)
    }
}

private struct DataRow<Trailing: View>: View {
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

extension DataRow where Trailing == EmptyView {
    init(title: String, subtitle: String, danger: Bool = false, action: (() -> Void)? = nil) {
        self.init(title: title, subtitle: subtitle, danger: danger, action: action) { EmptyView() }
    }
}

private struct DataRadio: View {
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

private struct SmallButton: View {
    let title: String
    let action: () -> Void

    var body: some View {
        Button(title, action: action)
            .font(.system(size: 14, weight: .semibold))
            .foregroundStyle(Mono.text)
            .padding(8)
    }
}

private enum BackupKind { case library, settings }

struct ExportFiles: Identifiable {
    let id = UUID()
    let urls: [URL]
    let done: String
}

struct DataSettingsScreen: View {
    @Environment(PlayerEngine.self) private var player
    @Environment(AppModel.self) private var model
    @Environment(DownloadStore.self) private var downloads
    @Environment(Router.self) private var router
    @Environment(\.dismiss) private var dismiss
    @State private var settings = DataSettings(format: .original, coverSize: 1280)
    @State private var cacheBytes = -1
    @State private var importing: BackupKind?
    @State private var files: ExportFiles?
    @State private var resetting = false
    @State private var busy = false

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                DataGroupTitle(title: "Playback Diagnostics")
                DataRow(title: "Apolo playback log", subtitle: "Save the current session’s playback events to Files") {
                    SmallButton(title: "Export") { exportPlaybackTrace() }
                }
                DataRow(title: "Dolby Atmos sample", subtitle: "Stream Dolby’s official channel-identification test") {
                    SmallButton(title: "Play") { player.playDolbySample() }
                        .disabled(downloads.offline)
                }
                DataDivider()
                DataGroupTitle(title: "Backups")
                DataRow(title: "Library Backup", subtitle: "Export or import your library and history as JSON") {
                    SmallButton(title: "Export") { backup(.library) }
                    SmallButton(title: "Import") { importing = .library }
                }
                DataRow(title: "Settings Backup", subtitle: "Export or import all app settings as JSON") {
                    SmallButton(title: "Export") { backup(.settings) }
                    SmallButton(title: "Import") { importing = .settings }
                }
                DataDivider()
                DataGroupTitle(title: "Exported files")
                ForEach(DownloadFormat.supported, id: \.self) { f in
                    DataRow(title: f.label, subtitle: f.detail, action: { setFormat(f) }) {
                        DataRadio(on: settings.format == f)
                    }
                }
                Text("Lossless downloads are converted when you export them. Other downloads keep their format.")
                    .mono(.bodySmall).foregroundStyle(Mono.faint)
                    .padding(.horizontal, 20).padding(.vertical, 4)
                    .frame(maxWidth: .infinity, alignment: .leading)
                DataRow(title: "Cover Art Size", subtitle: "\(settings.coverSize)x\(settings.coverSize) · Size of embedded cover art") {
                    Menu {
                        Picker("Cover Art Size", selection: Binding(get: { settings.coverSize }, set: { setCover($0) })) {
                            ForEach(coverSizes, id: \.self) { Text("\($0)x\($0)").tag($0) }
                        }
                    } label: {
                        Image(systemName: "chevron.up.chevron.down")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(Mono.muted)
                            .frame(width: 40, height: 40)
                            .contentShape(Rectangle())
                    }
                    .accessibilityLabel("Cover Art Size")
                }
                DataRow(title: "Export all downloads", subtitle: downloads.done.isEmpty ? "No downloaded songs yet" : "Save \(plural(downloads.done.count, "song")) to Files, one folder per album") {
                    if !downloads.done.isEmpty {
                        SmallButton(title: "Export") { router.export = ExportRequest(ids: downloads.done.map(\.id), folders: true) }
                    }
                }
                DataDivider()
                DataGroupTitle(title: "Storage")
                DataRow(title: "Cache", subtitle: cacheBytes < 0 ? "Artwork and audio · Calculating…" : "Artwork and audio · " + formatBytes(Int64(cacheBytes))) {
                    SmallButton(title: "Clear Cache") { clearCache() }
                }
                DataRow(title: "Reset local data", subtitle: "Clear settings, cache, downloads and library on this device. Cloud-synced data will not be affected.", danger: true) {
                    resetting = true
                }
                Color.clear.frame(height: 24)
            }
        }
        .background(Mono.black)
        .nativeNav("Data")
        .disabled(busy)
        .task {
            if let tools = DataTools(model.data) { settings = tools.settings() }
            await measure()
        }
        .fileImporter(isPresented: Binding(get: { importing != nil }, set: { if !$0 { importing = nil } }), allowedContentTypes: [.json]) { result in
            let kind = importing
            importing = nil
            guard case .success(let url) = result, let kind else { return }
            restore(kind, url)
        }
        .sheet(item: $files) { f in
            DocumentExporter(urls: f.urls) { saved in
                files = nil
                if saved { router.showToast(f.done) }
            }
            .ignoresSafeArea()
        }
        .alert("Reset Local Data", isPresented: $resetting) {
            Button("Cancel", role: .cancel) {}
            Button("Reset", role: .destructive) { reset() }
        } message: {
            Text("This will clear all local data including settings, cache, and library. Cloud-synced data will not be affected.\n\nAre you sure you want to continue?")
        }
    }

    private func setFormat(_ f: DownloadFormat) {
        DataTools(model.data)?.setFormat(f)
        settings.format = f
    }

    private func setCover(_ s: Int32) {
        DataTools(model.data)?.setCoverSize(s)
        settings.coverSize = s
    }

    private func measure() async {
        cacheBytes = await ImagePipeline.shared.diskUsage + URLCache.shared.currentDiskUsage
    }

    private func exportPlaybackTrace() {
        do {
            files = ExportFiles(urls: [try player.exportPlaybackTrace()], done: "Playback log exported")
        } catch {
            router.showToast("Couldn’t export the playback log")
        }
    }

    private func backup(_ kind: BackupKind) {
        guard let tools = DataTools(model.data) else { return }
        do {
            let url = try kind == .library ? tools.libraryBackup() : tools.settingsBackup()
            files = ExportFiles(urls: [url], done: kind == .library ? "Library exported" : "Settings exported")
        } catch {
            router.showToast("Couldn't create the backup")
        }
    }

    private func restore(_ kind: BackupKind, _ url: URL) {
        guard let tools = DataTools(model.data) else { return }
        switch kind {
        case .library:
            do {
                _ = try tools.importLibrary(url)
                router.showToast("Library imported successfully!")
            } catch {
                router.showToast("Failed to import library. Please check the file format.")
            }
        case .settings:
            do {
                _ = try tools.importSettings(url)
                settings = tools.settings()
                router.showToast("Settings imported successfully!")
            } catch {
                router.showToast("Failed to import settings. Please check the file format.")
            }
        }
    }

    private func clearCache() {
        guard let tools = DataTools(model.data) else { return }
        Task {
            await tools.clearCaches()
            await measure()
            router.showToast("Cache cleared")
        }
    }

    private func reset() {
        guard let tools = DataTools(model.data) else { return }
        busy = true
        Task {
            await tools.reset()
            settings = tools.settings()
            await measure()
            busy = false
            router.showToast("Local data reset")
        }
    }
}

struct DocumentExporter: UIViewControllerRepresentable {
    let urls: [URL]
    let onDone: @MainActor (Bool) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(onDone: onDone) }

    func makeUIViewController(context: Context) -> UIDocumentPickerViewController {
        let vc = UIDocumentPickerViewController(forExporting: urls, asCopy: true)
        vc.delegate = context.coordinator
        return vc
    }

    func updateUIViewController(_ vc: UIDocumentPickerViewController, context: Context) {}

    @MainActor
    final class Coordinator: NSObject, UIDocumentPickerDelegate {
        let onDone: @MainActor (Bool) -> Void

        init(onDone: @escaping @MainActor (Bool) -> Void) { self.onDone = onDone }

        func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) { onDone(true) }
        func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) { onDone(false) }
    }
}

private struct ExportHost: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(Router.self) private var router
    @State private var progress: Double?
    @State private var files: ExportFiles?

    func body(content: Content) -> some View {
        content
            .overlay(alignment: .top) {
                if let progress {
                    HStack(spacing: 8) {
                        ProgressRing(value: progress, lineWidth: 2).frame(width: 14, height: 14)
                        Text("Preparing export · \(Int(progress * 100))%").mono(.labelMedium)
                    }
                    .foregroundStyle(Mono.text)
                    .padding(.horizontal, 12)
                    .frame(height: 32)
                    .background(Mono.elevated, in: Capsule())
                    .padding(.top, 8)
                    .transition(.opacity.combined(with: .move(edge: .top)))
                }
            }
            .animation(.spring(ratio: 0.9, stiffness: 300), value: progress == nil)
            .onChange(of: router.export) { _, request in
                guard let request else { return }
                router.export = nil
                run(request)
            }
            .sheet(item: $files) { f in
                DocumentExporter(urls: f.urls) { saved in
                    files = nil
                    if saved { router.showToast(f.done) }
                }
                .ignoresSafeArea()
            }
    }

    private func run(_ request: ExportRequest) {
        guard progress == nil, let tools = DataTools(model.data) else { return }
        progress = 0
        let started = Date.now
        Task {
            do {
                let urls = try await tools.export(request) { progress = $0 }
                let wait = 0.45 - Date.now.timeIntervalSince(started)
                if wait > 0 { try? await Task.sleep(for: .seconds(wait)) }
                progress = nil
                files = ExportFiles(urls: urls, done: request.ids.count == 1 ? "Song exported" : "Exported \(plural(request.ids.count, "song"))")
            } catch {
                progress = nil
                router.showToast("Couldn't export downloads")
            }
        }
    }
}

extension View {
    func exportHost() -> some View { modifier(ExportHost()) }
}
