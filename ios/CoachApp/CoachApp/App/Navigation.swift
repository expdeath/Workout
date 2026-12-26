import SwiftUI

// Native navigation over AppState.screen. The app still moves by setting
// `appState.screen` (every flow does: check-in → generating → workout →
// finish…); this file only works out which tab that screen belongs to
// and the stack above the tab's root, so the system tab bar and the
// navigation stacks — Liquid Glass bars, swipe-back, push animations —
// follow along. Going back (swipe, back button, re-tapping the tab) sets
// `appState.screen` to whatever is underneath.

enum AppTab: Hashable, CaseIterable {
    case today, log, progress, records, settings

    var root: Screen {
        switch self {
        case .today: return .home
        case .log: return .history
        case .progress: return .progress
        case .records: return .records
        case .settings: return .settings
        }
    }
}

extension AppState {
    /// The tab a screen lives under.
    func tab(of s: Screen) -> AppTab {
        switch s {
        case .history, .historyDetail, .addPast: return .log
        case .progress: return .progress
        case .records: return .records
        case .settings: return .settings
        case .workouts: return tab(of: workoutsFrom)
        default: return .today
        }
    }

    /// The screens stacked above the tab's root on the way to `s`.
    func path(to s: Screen) -> [Screen] {
        switch s {
        case .checkIn, .generating, .workout, .historyDetail, .addPast: return [s]
        case .finish: return [.workout, .finish]
        case .workouts: return (workoutsFrom == .checkIn ? [.checkIn] : []) + [.workouts]
        default: return []
        }
    }
}

/// The five tabs, each a navigation stack, in the system's floating
/// Liquid Glass tab bar (it shrinks while you scroll down a list).
struct MainTabs: View {
    @Environment(AppState.self) private var appState

    var body: some View {
        TabView(selection: selection) {
            Tab("Today", systemImage: "bolt.fill", value: AppTab.today) { TabStack(tab: .today) { HomeView() } }
            Tab("Log", systemImage: "calendar", value: AppTab.log) { TabStack(tab: .log) { HistoryView() } }
            Tab("Progress", systemImage: "chart.bar.xaxis", value: AppTab.progress) { TabStack(tab: .progress) { ProgressScreen() } }
            Tab("Records", systemImage: "trophy.fill", value: AppTab.records) { TabStack(tab: .records) { RecordsView() } }
            Tab("Settings", systemImage: "slider.horizontal.3", value: AppTab.settings) { TabStack(tab: .settings) { SettingsView() } }
        }
        .tabBarMinimizeBehavior(.onScrollDown)
        .tint(Theme.amberText)
    }

    /// Switching tabs keeps where you were in the one you leave (a session
    /// you were reading, a workout you were editing) and returns there.
    private var selection: Binding<AppTab> {
        Binding(
            get: { appState.tab(of: appState.screen) },
            set: { next in
                let current = appState.tab(of: appState.screen)
                guard next != current else { return }
                // the coach writing a plan isn't a place to come back to
                appState.tabScreens[current] = appState.screen == .generating ? nil : appState.screen
                appState.screen = appState.tabScreens[next] ?? next.root
            }
        )
    }
}

/// One tab's navigation stack, driven by AppState.screen.
private struct TabStack<Root: View>: View {
    @Environment(AppState.self) private var appState
    let tab: AppTab
    @ViewBuilder var root: Root

    var body: some View {
        NavigationStack(path: path) {
            root.navigationDestination(for: Screen.self) { PushedScreen(screen: $0) }
        }
    }

    private var path: Binding<[Screen]> {
        Binding(
            get: {
                let shown = appState.tab(of: appState.screen) == tab ? appState.screen : (appState.tabScreens[tab] ?? tab.root)
                return appState.path(to: shown)
            },
            set: { newPath in
                // only the visible tab's stack moves (back swipe, back button,
                // re-tapping the tab pops to its root)
                guard appState.tab(of: appState.screen) == tab else { return }
                appState.screen = newPath.last ?? tab.root
            }
        )
    }
}

/// The screens pushed above a tab's root.
private struct PushedScreen: View {
    @Environment(AppState.self) private var appState
    let screen: Screen

    var body: some View {
        switch screen {
        case .checkIn:
            CheckInView()
        case .generating:
            // no way back while the coach writes the plan
            GeneratingView().navigationBarBackButtonHidden().toolbar(.hidden, for: .tabBar)
        case .workout:
            WorkoutView().toolbar(.hidden, for: .tabBar)
        case .finish:
            FinishView().toolbar(.hidden, for: .tabBar)
        case .historyDetail:
            HistoryDetailView()
        case .addPast:
            AddPastView()
        case .workouts:
            WorkoutsView(openId: appState.workoutsOpenId).id(appState.workoutsOpenId ?? "list")
        default:
            EmptyView()
        }
    }
}

// MARK: - Bars

extension View {
    /// A tab's root: big Barlow title that folds into the glass bar on
    /// scroll, with search, the coach, notifications and the profile.
    func tabRoot(_ title: String) -> some View {
        modifier(TabRootChrome(title: title))
    }

    /// A pushed screen's title (inline, in the glass bar).
    func pushedTitle(_ title: String) -> some View {
        navigationTitle(title.uppercased()).navigationBarTitleDisplayMode(.inline)
    }
}

private struct TabRootChrome: ViewModifier {
    @Environment(AppState.self) private var appState
    let title: String

    func body(content: Content) -> some View {
        content
            .navigationTitle(title.uppercased())
            .navigationBarTitleDisplayMode(.large)
            .toolbar {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button { appState.sheet = .search } label: { BarIcon(icon: "magnifyingglass", word: "Search") }
                        .accessibilityLabel("Search")
                    Button { appState.openCoach() } label: { BarIcon(icon: "bubble.left", word: "Coach") }
                        .accessibilityLabel("Ask the coach")
                    Button { appState.sheet = .notifications } label: {
                        BarIcon(icon: appState.unreadNotifications > 0 ? "bell.badge" : "bell", word: "Alerts")
                            .symbolRenderingMode(.palette)
                            .foregroundStyle(Theme.amber, Theme.text)
                    }
                    .accessibilityLabel(appState.unreadNotifications > 0 ? "Notifications, \(appState.unreadNotifications) new" : "Notifications")
                }
                ToolbarSpacer(.fixed, placement: .topBarTrailing)
                ToolbarItem(placement: .topBarTrailing) {
                    Button { appState.sheet = .profile } label: { Avatar(name: appState.displayName, size: 32) }
                        .accessibilityLabel("Profile")
                }
                .sharedBackgroundVisibility(.hidden)
            }
    }
}

/// A sheet with a glass navigation bar: Barlow title and the system close
/// button. Content scrolls under the bar.
struct CoachSheet<Content: View>: View {
    @Environment(\.dismiss) private var dismiss
    let title: String
    var detents: Set<PresentationDetent> = [.large]
    @ViewBuilder var content: Content

    var body: some View {
        NavigationStack {
            content
                .navigationTitle(title.uppercased())
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button(role: .close) { dismiss() }
                    }
                }
        }
        .foregroundStyle(Theme.text)
        .tint(Theme.amber)
        .presentationDetents(detents)
        .presentationDragIndicator(.visible)
    }
}
