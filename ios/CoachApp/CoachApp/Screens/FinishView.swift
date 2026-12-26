import SwiftUI

/// Ports src/screens/Finish.jsx — 20-second post-session log: session
/// RPE (a face), pain (tap the body), too easy/hard, with a PR celebration
/// when today beat an all-time record. Save → AppState.finishSession (Firestore + debrief).
struct FinishView: View {
    @Environment(AppState.self) private var appState
    @State private var confetti = false
    @State private var saving = false

    private var fin: Binding<FinishInfo> {
        Binding(get: { appState.fin }, set: { appState.fin = $0 })
    }

    /// all-time records beaten today, vs everything before this session
    private var prs: [PRRecord] {
        guard let t = appState.todayPlan else { return [] }
        return Stats.detectPRs(t, appState.history.filter { $0.id != t.id })
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if !prs.isEmpty { records.padding(.bottom, 16) }

                CoachCard {
                    EffortSlider(rpe: fin.rpe)
                    Rectangle().fill(Theme.border).frame(height: 1).padding(.vertical, 6)
                    HStack(spacing: 10) {
                        Image(systemName: "bandage.fill").font(.system(size: 20)).foregroundStyle(appState.fin.pain.isEmpty ? Theme.muted : Theme.red)
                        Text("Pain?").font(Theme.body(15, weight: .medium)).foregroundStyle(Theme.textBody)
                        Spacer()
                        if !appState.fin.pain.isEmpty { IconButton(icon: "xmark.circle.fill", label: "No pain") { appState.fin.pain = "" }.frame(height: 24) }
                    }
                    BodyPicker(text: fin.pain, height: 230)
                }
                HStack(spacing: 10) {
                    Image(systemName: "text.bubble.fill").font(.system(size: 18)).foregroundStyle(Theme.muted).frame(width: 30)
                    TextField("", text: fin.feedback, prompt: Text("Too easy? Too hard?").foregroundStyle(Theme.dim)).coachInput()
                }
                .padding(.top, 14)

                Button(saving ? "Saving…" : "Save session") {
                    saving = true
                    Task { await appState.finishSession() }
                }
                .buttonStyle(BigButtonStyle())
                .disabled(saving)
                .padding(.top, 22)
            }
            .padding(16)
        }
        .scrollDismissesKeyboard(.interactively)
        .coachScreen()
        .pushedTitle("How did it go?")
        .overlay { if confetti { ConfettiBurst().allowsHitTesting(false) } }
        .onAppear {
            guard !prs.isEmpty else { return }
            confetti = true
            UINotificationFeedbackGenerator().notificationOccurred(.success)
            DispatchQueue.main.asyncAfter(deadline: .now() + 3.2) { confetti = false }
        }
    }
}

private extension FinishView {
    /// The records beaten today: what, and from → to.
    var records: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label("New record\(prs.count > 1 ? "s" : "")", systemImage: "trophy.fill")
                .font(Theme.head(19, weight: .bold)).textCase(.uppercase).tracking(0.8).foregroundStyle(Theme.amberText)
                .accessibilityLabel("🏆 New record\(prs.count > 1 ? "s" : "")")
            ForEach(prs, id: \.self) { p in
                HStack(spacing: 12) {
                    ExercisePicture(name: p.name, size: 44)
                    Text(p.name).font(Theme.body(15, weight: .medium)).lineLimit(2)
                    Spacer(minLength: 4)
                    HStack(spacing: 5) {
                        Text(Helpers.fmtKg(p.from)).foregroundStyle(Theme.muted)
                        Image(systemName: "arrow.right").font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.muted)
                        Text("\(Helpers.fmtKg(p.to)) kg").foregroundStyle(Theme.amberText)
                        if p.kind != "weight" { Text("1RM").capsLabel(Theme.muted, size: 11) }
                    }
                    .font(Theme.head(19, weight: .bold))
                }
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.amberBg)
        .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.amber))
        .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
    }
}

extension PRRecord: Hashable {
    func hash(into h: inout Hasher) { h.combine(name); h.combine(kind) }
}

/// One burst of falling pieces — the web app's .confetti-burst.
private struct ConfettiBurst: View {
    private static let colors: [Color] = [Theme.amber, Theme.green, Theme.red, Color(hex: 0x7EA6F5), Color(hex: 0xE4C1F9)]
    @State private var fall = false

    var body: some View {
        GeometryReader { geo in
            ForEach(0..<28, id: \.self) { i in
                RoundedRectangle(cornerRadius: 2)
                    .fill(Self.colors[i % Self.colors.count])
                    .frame(width: 8, height: 12)
                    .rotationEffect(.degrees(fall ? Double(i * 47 % 360) + 360 : 0))
                    .position(x: geo.size.width * CGFloat((i * 37 + 13) % 100) / 100,
                              y: fall ? geo.size.height + 20 : -20)
                    .animation(.easeIn(duration: 2 + Double((i * 13) % 10) / 10).delay(Double(i % 7) * 0.12), value: fall)
            }
        }
        .ignoresSafeArea()
        .onAppear { fall = true }
    }
}
