import SwiftUI

/// Ports src/screens/HistoryDetail.jsx — one logged session in full,
/// with a coach chat scoped to just it (ephemeral, like the web app's).
struct HistoryDetailView: View {
    @Environment(AppState.self) private var appState
    @State private var messages: [Gemini.ChatMessage] = []
    @State private var input = ""
    @State private var busy = false
    @State private var error = ""

    var body: some View {
        if let s = appState.detailSession {
            content(s)
        } else {
            Color.clear.coachScreen().onAppear { appState.screen = .history }
        }
    }

    private func content(_ s: Session) -> some View {
        let health = LocalStore.shared.backup.health
        let kcal = Calories.estimate(s, bodyKg: Calories.latestBodyWeightKg(health))
        let exercises = s.plan.exercises.enumerated().compactMap { exI, ex -> (String, [SetLog])? in
            let sets = (s.log[safe: exI] ?? []).filter(\.isLogged)
            return sets.isEmpty ? nil : (ex.name, sets)
        }
        return ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 18) {
                        BodyPair.works(s.plan.exercises.map(\.name), height: 128)
                        VStack(alignment: .leading, spacing: 9) {
                            IconStat(icon: "calendar", value: Helpers.fmtDate(s.date), label: "Date", size: 15)
                            if let m = s.durationMin { IconStat(icon: "clock", value: "\(m) min", label: "Time", size: 15) }
                            if kcal > 0 { IconStat(icon: "bolt.heart.fill", value: "\(kcal.formatted()) cal", label: "Calories, estimated", size: 15) }
                            if let hr = s.avgHr { IconStat(icon: "heart.fill", value: "\(hr)", label: "Average heart rate", word: "avg bpm", size: 15) }
                            if s.isFromHealth { IconStat(icon: "applewatch", value: s.originName ?? "Apple Health", label: "Recorded by", size: 15) }
                            if let f = s.fin { IconStat(icon: Icon.effort, value: "\(f.rpe)", label: "RPE", word: "effort", tint: Face.color(EffortSlider.mood(f.rpe)), size: 15) }
                        }
                    }
                    .padding(.vertical, 4)
                    if let pain = s.fin?.pain, !pain.isEmpty {
                        Label(pain, systemImage: "bandage.fill").font(Theme.body(14)).foregroundStyle(Theme.red)
                    }

                    // every exercise in one card: name, then its sets on one line
                    if !exercises.isEmpty {
                        CoachCard {
                            ForEach(Array(exercises.enumerated()), id: \.offset) { i, e in
                                if i > 0 { Divider().overlay(Theme.border).padding(.vertical, 2) }
                                HStack(spacing: 12) {
                                    ExercisePicture(name: e.0, sessionType: s.plan.sessionType, size: 44)
                                    VStack(alignment: .leading, spacing: 3) {
                                        Text(e.0).font(Theme.body(15, weight: .semibold))
                                        Text(e.1.map(\.formatted).joined(separator: "  ·  ")).font(Theme.meta(13.5)).foregroundStyle(Theme.muted)
                                    }
                                }
                            }
                        }
                    }
                    if exercises.isEmpty {
                        Text(s.fin?.feedback.isEmpty == false ? s.fin!.feedback : "No sets were logged for this session.")
                            .font(Theme.body(13.5)).foregroundStyle(Theme.muted)
                    } else if let fb = s.fin?.feedback, !fb.isEmpty {
                        Label(fb, systemImage: "text.bubble.fill").font(Theme.body(13.5)).foregroundStyle(Theme.muted)
                    }

                    if let d = s.debrief, !d.isEmpty {
                        CoachCard {
                            HStack(alignment: .top, spacing: 12) {
                                IconWell(icon: "brain.head.profile", size: 34).accessibilityElement().accessibilityLabel("Coach debrief").accessibilityAddTraits(.isStaticText)
                                ExpandableText(text: d, lines: 3)
                            }
                        }
                    }

                    Spacer().frame(height: 6)
                    ForEach(Array(messages.enumerated()), id: \.offset) { _, m in
                        ChatBubble(text: m.text, user: m.role == "user")
                    }
                    if busy { ChatBubble(text: "…") }
                    if !error.isEmpty { ErrorBox(text: error) }

                    ChatInputRow(text: $input, placeholder: "Ask about this session…", busy: busy) { send(s) }
                        .padding(.top, 4)
                        .id("input")
                    Spacer().frame(height: 24)
                }
                .padding(16)
            }
            .scrollDismissesKeyboard(.interactively)
            .onChange(of: messages.count) { _, _ in withAnimation { proxy.scrollTo("input", anchor: .bottom) } }
        }
        .coachScreen()
        .pushedTitle(s.plan.sessionType)
    }

    private func send(_ s: Session) {
        let text = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, !busy else { return }
        let next = messages + [Gemini.ChatMessage(role: "user", text: text)]
        messages = next
        input = ""
        error = ""
        busy = true
        Task {
            do {
                let reply = try await Gemini.askCoach(messages: next, history: appState.history,
                                                      healthLog: LocalStore.shared.backup.health, focusSession: s)
                messages = next + [Gemini.ChatMessage(role: "coach", text: reply)]
            } catch {
                self.error = Self.chatError(error)
            }
            busy = false
        }
    }

    /// Same wording as the web chats.
    static func chatError(_ e: Error) -> String {
        let m = e.localizedDescription
        return m.range(of: "status|empty", options: [.regularExpression, .caseInsensitive]) != nil
            ? "The coach didn’t answer — check your API key in Settings, then try again."
            : (m.isEmpty ? "The coach is unreachable — try again." : m)
    }
}
