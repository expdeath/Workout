import SwiftUI
import UIKit

/// Ports src/screens/CheckIn.jsx — the pre-session check-in, asked in
/// pictures: a body for what you'll train, faces for how you feel, a body
/// to tap where it's sore. Pre-set for a normal day
/// (AppState.buildDefaultCheckin); submitting hands AppState.ci to the AI
/// via generateWorkout.
struct CheckInView: View {
    @Environment(AppState.self) private var appState
    // auto-open the extras when the Watch inbox pre-filled health data
    @State private var showMore = false
    @State private var autoFilled = false
    @State private var typingHealth = false

    private var ci: Binding<Checkin> {
        Binding(get: { appState.ci }, set: { appState.ci = $0 })
    }

    private var health: Binding<String> {
        Binding(get: { appState.ci.health ?? "" }, set: { appState.ci.health = $0 })
    }

    var body: some View {
        let all = Workouts.list()
        let sessions = all.filter { !$0.isAddOn }
        let picked = sessions.first { $0.id == appState.ci.templateId }
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                // why there is no session — up here, because the screen opens at its top
                if !appState.error.isEmpty { ErrorBox(text: appState.error) }
                if !sessions.isEmpty { workoutStrip(sessions, all) }
                ForEach(all.filter(\.isAddOn)) { addOnRow($0) }
                feel
                moreToggle
                if showMore { moreDetails(picked) }

                ReadinessBar(value: Helpers.quickReadiness(appState.ci), label: "Readiness")
                    .padding(.horizontal, 4).padding(.top, 6)

                Button(picked.map { "Start \($0.name)" } ?? "Build session") {
                    Task { await appState.generateWorkout(appState.ci) }
                }
                .buttonStyle(BigButtonStyle())
            }
            .padding(16)
        }
        .scrollDismissesKeyboard(.interactively)
        .coachScreen()
        .pushedTitle("Check-in")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { appState.openWorkouts(from: .checkIn) } label: { BarIcon(icon: "square.grid.2x2", word: "Library") }
                    .accessibilityLabel("My workouts")
            }
        }
        .onAppear {
            autoFilled = !(appState.ci.health ?? "").isEmpty
            showMore = autoFilled
        }
    }

    // MARK: What you'll train

    /// Today's workout: the coach plans it, or one of the saved ones
    /// (today's scheduled one pre-picked and marked with a calendar).
    private func workoutStrip(_ sessions: [SavedWorkout], _ all: [SavedWorkout]) -> some View {
        let scheduled = Set(Workouts.scheduledFor(Helpers.todayStr(), all).sessions.map(\.id))
        return ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                workoutTile("", "Coach", spoken: "Coach plans it") {
                    Image(systemName: "brain.head.profile").font(.system(size: 42, weight: .light)).foregroundStyle(Theme.amberText)
                }
                // today's first, so it's never off the edge
                ForEach(sessions.filter { scheduled.contains($0.id) } + sessions.filter { !scheduled.contains($0.id) }) { w in
                    workoutTile(w.id, w.name, today: scheduled.contains(w.id), spoken: w.name + (scheduled.contains(w.id) ? ", today" : "")) {
                        BodyPair.works(w.exercises.map(\.name), height: 88)
                    }
                }
            }
        }
        .scrollClipDisabled()
    }

    private func workoutTile(_ id: String, _ name: String, today: Bool = false, spoken: String, @ViewBuilder _ picture: () -> some View) -> some View {
        let on = appState.ci.templateId == id
        return Button { appState.ci.templateId = id } label: {
            VStack(spacing: 10) {
                picture().frame(height: 88)
                Text(name).font(Theme.body(14, weight: on ? .bold : .medium)).lineLimit(1).foregroundStyle(on ? Theme.amberText : Theme.textBody)
            }
            .padding(.horizontal, 8).padding(.vertical, 12)
            .frame(width: 112)
            .background(on ? Theme.amberBg : Theme.bgCard)
            .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(on ? Theme.amber : Theme.border))
            .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
            .overlay(alignment: .topTrailing) {
                if today { Image(systemName: "calendar").font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.amberText).padding(8) }
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(spoken)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    private func addOnRow(_ a: SavedWorkout) -> some View {
        let on = appState.ci.addOnIds.contains(a.id)
        return Button {
            if on { appState.ci.addOnIds.removeAll { $0 == a.id } } else { appState.ci.addOnIds.append(a.id) }
        } label: {
            HStack(spacing: 12) {
                ExercisePicture(name: a.exercises.first?.name ?? a.name, size: 38)
                Text(a.name).font(Theme.body(15, weight: .medium)).foregroundStyle(Theme.text).lineLimit(1)
                Spacer(minLength: 4)
                Image(systemName: on ? "checkmark.circle.fill" : "plus.circle").font(.system(size: 22))
                    .foregroundStyle(on ? Theme.amber : Theme.muted)
            }
            .padding(.horizontal, 10).padding(.vertical, 8)
            .background(on ? Theme.amberBg : Theme.bgCard)
            .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(on ? Theme.amber : Theme.border))
            .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Add-on: \(a.name)")
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    // MARK: How you feel

    private var feel: some View {
        let e = appState.ci.energy
        let tint = Face.color(e >= 7 ? 1 : e >= 4 ? 0 : -1)
        return CoachCard(padding: 12) {
            AskRow(icon: "battery.\(e >= 9 ? 100 : e >= 7 ? 75 : e >= 5 ? 50 : e >= 3 ? 25 : 0)percent", title: "Energy", tint: tint) {
                Slider(value: Binding(get: { Double(appState.ci.energy) }, set: { appState.ci.energy = Int($0) }), in: 1...10, step: 1)
                    .tint(tint)
                    .accessibilityLabel("Energy").accessibilityValue("\(e) of 10")
                Text("\(e)").font(Theme.head(26, weight: .bold)).foregroundStyle(tint).monospacedDigit()
                    .frame(width: 30, alignment: .trailing).accessibilityHidden(true)
            }
            AskRow(icon: "moon.zzz.fill", title: "Sleep") {
                FaceChoice(options: [("Great", 1), ("OK", 0), ("Poor", -1)], value: ci.sleep)
            }
            AskRow(icon: "figure.arms.open", title: "Soreness") {
                FaceChoice(options: [("None", 1), ("Light", 0), ("Very sore", -1)], value: ci.soreness)
            }
            if appState.ci.soreness != "None" {
                BodyPicker(text: ci.soreAreas).padding(.vertical, 6)
            }
            AskRow(icon: "clock", title: "Minutes") {
                SegGroup(options: [("30", "30"), ("45", "45"), ("60", "60"), ("75", "75+")], value: ci.timeAvail)
            }
        }
        .animation(.snappy(duration: 0.25), value: appState.ci.soreness == "None")
    }

    // MARK: More

    private var moreToggle: some View {
        Button {
            withAnimation(.easeOut(duration: 0.2)) { showMore.toggle() }
        } label: {
            HStack(spacing: 8) {
                Text(showMore ? "Less" : "More").capsLabel()
                Image(systemName: "chevron.down").font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.muted)
                    .rotationEffect(.degrees(showMore ? 180 : 0))
            }
            .frame(maxWidth: .infinity).frame(height: 36)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(showMore ? "Fewer details" : "More details")
    }

    private static let focuses: [(value: String, label: String, icon: String)] = [
        ("", "Auto", "brain.head.profile"), ("lift", "Lift", "dumbbell.fill"), ("cardio", "Cardio", "figure.run"),
        ("core", "Core", "figure.core.training"), ("stretch", "Stretch", "figure.flexibility"), ("surprise", "Surprise", "dice.fill"),
    ]

    private func moreDetails(_ picked: SavedWorkout?) -> some View {
        CoachCard(padding: 12) {
            HStack(spacing: 8) {
                let tight = appState.ci.backTight
                bodyToggle("Tight back", on: tight, color: Theme.red, side: .back, spots: [.lowerBack],
                           spoken: tight ? "✓ Lower back tight" : "Lower back tight?") { appState.ci.backTight.toggle() }
                if let gap = appState.muscleGap {
                    let on = !appState.ci.prioritizeMuscle.isEmpty
                    bodyToggle("\(gap.lastDaysAgo) days", on: on, color: Theme.amber, side: gap.group == "Back" ? .back : .front, spots: MuscleMap.ofGroup(gap.group),
                               spoken: on ? "✓ Prioritizing \(gap.group.lowercased())" : "Prioritize \(gap.group.lowercased())? \(gap.lastDaysAgo) days since last trained") {
                        appState.ci.prioritizeMuscle = on ? "" : gap.group
                    }
                }
            }
            if picked == nil { // a saved workout sets its own focus
                AskRow(icon: "scope", title: "Focus") {
                    VStack(spacing: 5) {
                        IconChoice(options: Self.focuses, value: ci.wish)
                        Text(Self.focuses.first { $0.value == appState.ci.wish }?.label ?? "").font(Theme.body(12.5, weight: .medium)).foregroundStyle(Theme.amberText)
                    }
                }
            }
            healthRow
            AskRow(icon: "scalemass.fill", title: "Weight") {
                TextField("", text: ci.bodyKg, prompt: prompt("kg"))
                    .keyboardType(.decimalPad)
                    .onChange(of: appState.ci.bodyKg) { _, v in
                        let clean = String(v.filter { $0.isNumber || $0 == "." }.prefix(6))
                        if clean != v { appState.ci.bodyKg = clean }
                    }
                    .coachInput()
                    .accessibilityLabel("Body weight, kg")
            }
            AskRow(icon: "text.bubble.fill", title: "Note") {
                TextField("", text: ci.notes, prompt: prompt("Anything else?")).coachInput()
            }
        }
    }

    /// A yes/no shown on the body: the spot it's about, lit when it's on.
    private func bodyToggle(_ title: String, on: Bool, color: Color, side: BodyFigure.Side, spots: Set<BodySpot>, spoken: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 10) {
                BodyFigure(side: side, lit: BodyFigure.colors(on ? spots : [], helps: on ? [] : spots, color), crop: CGRect(x: 9, y: 1, width: 82, height: 118))
                    .frame(height: 62)
                VStack(alignment: .leading, spacing: 6) {
                    Text(title).font(Theme.body(14, weight: .medium)).foregroundStyle(on ? color : Theme.textBody).lineLimit(1).minimumScaleFactor(0.8)
                    Image(systemName: on ? "checkmark.circle.fill" : "circle").font(.system(size: 18)).foregroundStyle(on ? color : Theme.dim)
                }
                Spacer(minLength: 0)
            }
            .padding(10)
            .frame(maxWidth: .infinity)
            .background(on ? color.opacity(0.12) : Theme.bgPill)
            .overlay(RoundedRectangle(cornerRadius: Theme.radiusSm).stroke(on ? color : .clear))
            .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(spoken)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    /// Today's Watch numbers as icons; the pencil opens the raw text.
    private var healthRow: some View {
        let text = appState.ci.health ?? ""
        let fromWatch = autoFilled && !text.isEmpty
        return VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 14) {
                VStack(spacing: 5) {
                    Image(systemName: fromWatch ? "applewatch.radiowaves.left.and.right" : "applewatch").font(.system(size: 21, weight: .medium))
                        .foregroundStyle(fromWatch ? Theme.green : Theme.muted).frame(height: 26)
                    Text("Health").capsLabel(Theme.muted, size: 10)
                }
                .frame(width: 60)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(fromWatch ? "Loaded from Watch" : "Health data")
                .accessibilityAddTraits(.isStaticText)
                HealthChips(text: text).frame(maxWidth: .infinity, alignment: .leading)
                HStack(spacing: 0) {
                    IconButton(icon: "doc.on.clipboard", label: "Paste health data", word: "Paste", action: pasteHealth)
                    IconButton(icon: "pencil", label: "Edit health data", color: typingHealth ? Theme.amberText : Theme.muted, word: "Edit") { typingHealth.toggle() }
                }
            }
            if typingHealth {
                TextField("", text: health, prompt: prompt("Sleep, HRV, resting HR…"), axis: .vertical).lineLimit(3...8).coachInput()
            }
        }
        .padding(.vertical, 6)
    }

    // MARK: Helpers

    private func prompt(_ s: String) -> Text {
        Text(s).foregroundStyle(Theme.dim)
    }

    /// Mirrors pasteHealth() + storeTodaysHealth(): today's health row
    /// keeps the raw text so Stats/AI context see it on later plans too.
    private func pasteHealth() {
        guard let text = UIPasteboard.general.string?.trimmingCharacters(in: .whitespacesAndNewlines),
              !text.isEmpty else { return }
        // same as storeTodaysHealth() on the web: today's text + every number it carries
        let t = HealthIngest.storeToday(text)
        LocalStore.shared.logEvent(type: "health_pasted", data: ["chars": .number(Double(t.count))])
        appState.ci.health = t
        autoFilled = true
    }
}

#Preview {
    CheckInView().environment(AppState())
}
