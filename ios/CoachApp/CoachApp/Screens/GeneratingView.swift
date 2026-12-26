import SwiftUI

/// Ports src/screens/Generating.jsx — shown while Gemini builds the
/// plan: a body lighting up, and the model-fallback ladder's live status
/// when it has one (AppState.statusMsg).
struct GeneratingView: View {
    @Environment(AppState.self) private var appState
    @State private var step = 0
    @State private var pulse = false

    /// lit one after the other while the plan is written
    private static let groups = ["Shoulders", "Chest", "Back", "Arms", "Core", "Legs"]

    var body: some View {
        VStack(spacing: 0) {
            Spacer()
            Text("COACH")
                .font(Theme.head(40, weight: .bold))
                .textCase(.uppercase)
                .tracking(14)
                .padding(.leading, 14) // balances trailing tracking
                .foregroundStyle(Theme.amber)
                .opacity(pulse ? 0.45 : 1)

            BodyPair(lit: BodyFigure.colors(MuscleMap.ofGroup(Self.groups[step])), height: 260, label: "Building your session")
                .animation(.easeInOut(duration: 0.3), value: step)
                .padding(.top, 28)

            // only speaks up when there's something to say (a retry, a wait)
            Text(appState.statusMsg)
                .font(Theme.body(14))
                .foregroundStyle(Theme.muted)
                .multilineTextAlignment(.center)
                .frame(minHeight: 40, alignment: .top)
                .padding(.top, 18)
            Spacer()
        }
        .padding(24)
        .frame(maxWidth: .infinity)
        .coachScreen()
        .onAppear {
            withAnimation(.easeInOut(duration: 1.2).repeatForever(autoreverses: true)) { pulse = true }
        }
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 700_000_000)
                step = (step + 1) % Self.groups.count
            }
        }
    }
}

#Preview {
    GeneratingView().environment(AppState())
}
