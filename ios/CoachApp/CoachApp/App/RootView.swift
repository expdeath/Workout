import SwiftUI

/// Sign-in and the AI consent screen stand alone; everything else lives in
/// the five native tabs (Navigation.swift).
struct RootView: View {
    @Environment(AppState.self) private var appState

    var body: some View {
        Group {
            switch appState.screen {
            case .loading:
                ProgressView()
                    .tint(Theme.amber)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .coachScreen()
            case .login:
                LoginView()
            case .aiConsent:
                AIConsentView()
            default:
                MainTabs()
            }
        }
        .preferredColorScheme(.dark) // the web app is dark-only; match it
        .animation(.smooth(duration: 0.3), value: appState.screen == .login || appState.screen == .loading)
        .sheet(isPresented: Binding(get: { appState.chatOpen }, set: { appState.chatOpen = $0 })) {
            CoachChatView().environment(appState)
        }
        .sheet(item: Binding(get: { appState.sheet }, set: { appState.sheet = $0 })) { sheet in
            switch sheet {
            case .notifications: NotificationsView().environment(appState)
            case .profile: ProfileView().environment(appState)
            case .search: SearchView().environment(appState)
            case .pro: ProSheet().environment(appState)
            }
        }
    }
}
