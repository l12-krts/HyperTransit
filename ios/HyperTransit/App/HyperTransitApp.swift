import SwiftUI

@main
struct HyperTransitApp: App {
    @State private var model = AppModel()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .task { await model.bootstrap() }
        }
    }
}

/// The whole app is behind sign-in (whitelisted Google accounts only).
struct RootView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        ZStack {
            switch model.auth {
            case .checking:
                LaunchView()
            case .signedOut:
                SignInView()
                    .transition(.opacity.combined(with: .scale(scale: 1.02)))
            case .signedIn:
                HomeView()
                    .transition(.opacity)
            }
        }
        .animation(.smooth(duration: 0.45), value: model.auth)
    }
}

private struct LaunchView: View {
    var body: some View {
        Wordmark(size: 34)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Color(.systemBackground))
    }
}
