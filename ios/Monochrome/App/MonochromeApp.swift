import SwiftUI

@main
struct MonochromeApp: App {
    @State private var model = AppModel(data: CoreData())
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .environment(model.router)
                .environment(model.library)
                .environment(model.player)
                .environment(model.home)
                .environment(model.account)
                .environment(model.session)
                .environment(model.downloads)
                .preferredColorScheme(.dark)
                .tint(Mono.text)
                .task { await model.start() }
                .onOpenURL { url in
                    if url.scheme == AccountStore.callbackScheme {
                        model.account.handleCallback(url)
                    } else {
                        _ = model.router.handle(url)
                    }
                }
                .onChange(of: phase) { _, p in if p == .active { model.account.refreshIfStale() } }
        }
    }
}
