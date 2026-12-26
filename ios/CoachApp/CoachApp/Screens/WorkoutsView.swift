import SwiftUI
import PhotosUI

/// My workouts — ports src/screens/Workouts.jsx: the saved-workout
/// library (yours and your trainer's), the weekday schedule, daily
/// add-ons, and the coach that builds them from a program, a photo of
/// one, or a description. Everything is account state in Firestore
/// (Models/SavedWorkout.swift), shared with the web app.
struct WorkoutsView: View {
    @Environment(AppState.self) private var appState
    let openId: String?

    enum Mode { case list, edit, build, review }
    @State private var mode: Mode = .list
    @State private var draft = SavedWorkout()
    @State private var drafts: [SavedWorkout] = []
    @State private var coachMsg = ""
    @State private var confirmDel: String? = nil

    init(openId: String?) {
        self.openId = openId
        if let id = openId, let w = Workouts.get(id) {
            _mode = State(initialValue: .edit)
            _draft = State(initialValue: w)
        }
    }

    private static func newDraft() -> SavedWorkout {
        SavedWorkout(exercises: [SavedWorkout.Exercise()])
    }

    var body: some View {
        _ = appState.stateTick // re-read the library when another device changes it
        return ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                switch mode {
                case .list: list
                case .edit: WorkoutEditor(draft: $draft, onSave: save, onCancel: { mode = .list })
                case .build: WorkoutBuilder(history: appState.history, onBack: { mode = .list }) { res in
                    drafts = res.workouts
                    coachMsg = res.message
                    mode = .review
                }
                case .review: review
                }
            }
            .padding(.horizontal, 16).padding(.top, 4).padding(.bottom, 32)
        }
        .scrollDismissesKeyboard(.interactively)
        .coachScreen()
        .pushedTitle(title)
        // the library pops back where it came from; the editor, builder and
        // review step back inside this screen first
        .navigationBarBackButtonHidden(mode != .list)
        .toolbar {
            if mode != .list {
                ToolbarItem(placement: .topBarLeading) {
                    Button { back() } label: { Image(systemName: "chevron.backward") }
                        .accessibilityLabel("Back")
                }
            }
        }
    }

    private var title: String {
        switch mode {
        case .list: return "My workouts"
        case .edit: return draft.id.isEmpty ? "New workout" : "Edit workout"
        case .build: return "Build with coach"
        case .review: return "Review"
        }
    }

    private func back() {
        switch mode {
        case .list: appState.screen = appState.workoutsFrom
        case .review: mode = .build
        default: mode = .list
        }
    }

    private func save() {
        let saved = Workouts.save(draft)
        LocalStore.shared.logEvent(type: "workout_saved", data: [
            "id": .string(saved.id), "kind": .string(saved.kind), "source": .string(saved.source),
            "exercises": .number(Double(saved.exercises.count)), "days": .number(Double(saved.days.count)),
        ])
        mode = .list
    }

    // MARK: - Library

    @ViewBuilder private var list: some View {
        let all = Workouts.list()
        HStack(spacing: 8) {
            Button {
                if Cloud.shared.aiReady { mode = .build } else { appState.sheet = .pro }
            } label: { Label("Build with coach", systemImage: "brain.head.profile") }
                .buttonStyle(BigButtonStyle())
            Button { draft = Self.newDraft(); mode = .edit } label: { Label("New", systemImage: "plus").frame(maxHeight: .infinity) }
                .buttonStyle(OutlineButtonStyle())
                .lineLimit(1).fixedSize(horizontal: true, vertical: false)
        }
        .fixedSize(horizontal: false, vertical: true)

        if all.contains(where: { !$0.days.isEmpty || $0.isAddOn }) { WeekPlan(all: all) }

        if all.isEmpty { HowItWorks().padding(.top, 24) }
        ForEach(all) { card($0) } // sessions first, then add-ons
    }

    private func card(_ w: SavedWorkout) -> some View {
        WorkoutCard(name: w.name, exercises: w.exercises.map(\.name), list: w.exercises, color: w.isAddOn ? Theme.green : Theme.amber) {
            if !w.isAddOn || w.source == "trainer" { WorkoutBadges(w: w) }
            DayDots(days: Set(w.isAddOn && w.days.isEmpty ? Workouts.weekOrder : w.days))
        } corner: {
            Menu {
                Button { draft = w; mode = .edit } label: { Label("Edit", systemImage: "pencil") }
                Button(role: .destructive) { confirmDel = w.id } label: { Label("Delete", systemImage: "trash") }
            } label: {
                Image(systemName: "ellipsis").font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.muted)
                    .frame(width: 40, height: 40).contentShape(Rectangle())
            }
            .accessibilityLabel("Options for \(w.name)")
        } actions: {
            if !w.isAddOn {
                RoundIconButton(icon: "play.fill", label: "Start \(w.name)", size: 52) { Task { await appState.startSavedWorkout(w.id) } }
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { draft = w; mode = .edit }
        .confirmationDialog("Delete \(w.name)?", isPresented: Binding(get: { confirmDel == w.id }, set: { if !$0 { confirmDel = nil } }), titleVisibility: .visible) {
            Button("Delete", role: .destructive) { Workouts.delete(w.id); confirmDel = nil }
        }
    }

    // MARK: - Review what the coach built

    @ViewBuilder private var review: some View {
        if !coachMsg.isEmpty {
            HStack(alignment: .top, spacing: 10) {
                IconWell(icon: "brain.head.profile", size: 32)
                Text(coachMsg).font(Theme.body(14)).foregroundStyle(Theme.textBody)
            }
            .padding(12).background(Theme.bgCard).clipShape(RoundedRectangle(cornerRadius: Theme.radius))
        }
        ForEach(drafts.indices, id: \.self) { i in
            CoachCard {
                HStack {
                    TextField("", text: $drafts[i].name).font(Theme.body(16, weight: .semibold)).coachInput()
                    IconButton(icon: "xmark", label: "Remove") { drafts.remove(at: i) }
                }
                KindAndDays(w: $drafts[i])
                ExerciseSummary(exercises: drafts[i].exercises)
            }
        }
        Button(drafts.count > 1 ? "Save all \(drafts.count)" : "Save workout") {
            drafts.forEach { Workouts.save($0) }
            LocalStore.shared.logEvent(type: "workouts_imported", data: ["count": .number(Double(drafts.count)), "source": .string(drafts.first?.source ?? "")])
            drafts = []
            mode = .list
        }
        .buttonStyle(BigButtonStyle())
        .disabled(drafts.isEmpty)
        Button("Start over") { mode = .build }
            .font(Theme.body(14, weight: .medium)).foregroundStyle(Theme.muted)
            .frame(maxWidth: .infinity)
    }
}

/// An empty library: photo or words in, workouts out.
private struct HowItWorks: View {
    var body: some View {
        VStack(spacing: 18) {
            HStack(spacing: 14) {
                IconWell(icon: "camera.fill", size: 58)
                Image(systemName: "arrow.right").foregroundStyle(Theme.dim)
                IconWell(icon: "brain.head.profile", size: 58)
                Image(systemName: "arrow.right").foregroundStyle(Theme.dim)
                IconWell(icon: "dumbbell.fill", tint: Theme.green, size: 58)
            }
            .font(.system(size: 18, weight: .bold))
            Text("A photo of a program becomes your workouts.").font(Theme.body(15)).foregroundStyle(Theme.muted)
        }
        .frame(maxWidth: .infinity)
    }
}

/// Whose it is and whether the coach may change it: a person with a name,
/// and a wand (adapts) or a lock (kept as written).
struct WorkoutBadges: View {
    let w: SavedWorkout
    var body: some View {
        HStack(spacing: 12) {
            if w.source == "trainer" {
                IconStat(icon: "person.fill", value: w.trainer.isEmpty ? "Trainer" : w.trainer, label: "Trainer", tint: Theme.green)
            }
            if !w.isAddOn {
                Image(systemName: w.adapt ? "wand.and.stars" : "lock.fill").font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(w.adapt ? Theme.amberText : Theme.muted)
                    .accessibilityLabel(w.adapt ? "The coach adapts it" : "Kept exactly as written")
            }
        }
    }
}

struct ExerciseSummary: View {
    let exercises: [SavedWorkout.Exercise]
    var body: some View {
        VStack(spacing: 4) {
            ForEach(Array(exercises.enumerated()), id: \.offset) { _, e in
                HStack(spacing: 10) {
                    ExercisePicture(name: e.name, size: 36)
                    Text(e.name).font(Theme.body(14)).lineLimit(1)
                    Spacer(minLength: 4)
                    Text("\(e.sets) × \(e.reps)\(e.weight.isEmpty ? "" : " · \(e.weight)")").capsLabel(Theme.amberText, size: 13)
                }
                .padding(.leading, 5).padding(.trailing, 10).padding(.vertical, 5)
                .background(Theme.bgPill).clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
            }
        }
    }
}

/// Mon–Sun: the muscles each day works (add-ons as a green dot).
struct WeekPlan: View {
    let all: [SavedWorkout]
    var body: some View {
        let today = Calendar.current.component(.weekday, from: Date()) - 1
        HStack(alignment: .top, spacing: 2) {
            ForEach(Workouts.weekOrder, id: \.self) { d in
                let s = all.filter { !$0.isAddOn && $0.days.contains(d) }
                let a = all.filter { $0.isAddOn && ($0.days.isEmpty || $0.days.contains(d)) }
                VStack(spacing: 6) {
                    Text(Workouts.weekdays[d].prefix(1)).capsLabel(d == today ? Theme.amberText : Theme.muted, size: 12)
                    dayBody(s)
                    Circle().fill(a.isEmpty ? .clear : Theme.green).frame(width: 6, height: 6)
                }
                .frame(maxWidth: .infinity).padding(.vertical, 8)
                .background(d == today ? Theme.amberBg : Color.clear)
                .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(Workouts.weekdays[d]): \((s + a).map(\.name).joined(separator: ", "))\(s.isEmpty && a.isEmpty ? "rest" : "")")
            }
        }
        .padding(6)
        .background(Theme.bgCard)
        .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.border))
        .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
    }

    /// The side that shows more of what the day works.
    private func dayBody(_ sessions: [SavedWorkout]) -> some View {
        let m = MuscleMap.ofSession(sessions.flatMap { $0.exercises.map(\.name) })
        let front = Set(BodyFigure.front.compactMap(\.spot))
        let side: BodyFigure.Side = m.main.filter { !front.contains($0) }.count > m.main.filter(front.contains).count ? .back : .front
        return BodyFigure(side: side, lit: BodyFigure.colors(m.main, helps: m.helps)).frame(height: 68).opacity(sessions.isEmpty ? 0.35 : 1)
    }
}

/// Workout / daily add-on, and the weekdays it's on.
struct KindAndDays: View {
    @Binding var w: SavedWorkout
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 4) {
                SegGroup(options: [("session", "Workout"), ("addon", "Add-on")], value: $w.kind)
                InfoButton(text: "A workout shows up on Today on its days, or start it whenever you like. An add-on, like daily core, joins your session on its days — no days picked means every session.", label: "Workout or add-on?")
            }
            HStack(spacing: 0) {
                ForEach(Workouts.weekOrder, id: \.self) { d in
                    let on = w.days.contains(d)
                    Button {
                        if let i = w.days.firstIndex(of: d) { w.days.remove(at: i) } else { w.days.append(d) }
                    } label: {
                        Text(Workouts.weekdays[d].prefix(1)).font(Theme.head(16, weight: .bold))
                            .foregroundStyle(on ? Theme.onAmber : Theme.textBody)
                            .frame(width: 38, height: 38).background(on ? Theme.amber : Theme.bgPill).clipShape(Circle())
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(Workouts.weekdays[d])
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
            }
            .padding(.vertical, 4)
        }
    }
}

struct WorkoutEditor: View {
    @Binding var draft: SavedWorkout
    let onSave: () -> Void
    let onCancel: () -> Void

    var body: some View {
        CoachCard {
            TextField("", text: $draft.name, prompt: Text("Name, e.g. Leg day").foregroundStyle(Theme.dim)).coachInput()
            KindAndDays(w: $draft).padding(.top, 4)
            HStack(spacing: 10) {
                Image(systemName: "person.fill").font(.system(size: 18)).foregroundStyle(Theme.muted).frame(width: 26).accessibilityLabel("Who wrote it?")
                SegGroup(options: [("me", "Me"), ("trainer", "My trainer")], value: $draft.source)
            }
            .padding(.top, 4)
            if draft.source == "trainer" {
                TextField("", text: $draft.trainer, prompt: Text("Trainer's name").foregroundStyle(Theme.dim)).coachInput()
            }
            if !draft.isAddOn {
                HStack(spacing: 10) {
                    Image(systemName: draft.adapt ? "wand.and.stars" : "lock.fill").font(.system(size: 18))
                        .foregroundStyle(draft.adapt ? Theme.amberText : Theme.muted).frame(width: 26)
                    Toggle(isOn: $draft.adapt) {
                        HStack(spacing: 0) {
                            Text("Coach adapts it").font(Theme.body(15, weight: .medium))
                            InfoButton(text: "On: on a tired or sore day the coach may ease or trim it, and tells you what changed.\n\nOff: kept exactly as written — the coach only fills in weights and flags recovery.", label: "What adapting means")
                        }
                    }
                    .tint(Theme.amber)
                }
            }
            TextField("", text: $draft.notes, prompt: Text("Notes").foregroundStyle(Theme.dim), axis: .vertical)
                .lineLimit(1...5).coachInput()
        }
        CoachCard {
            ForEach(draft.exercises.indices, id: \.self) { i in
                if i > 0 { Divider().overlay(Theme.border).padding(.vertical, 4) }
                exerciseRow(i)
            }
            Button { draft.exercises.append(SavedWorkout.Exercise()) } label: { Label("Add exercise", systemImage: "plus").frame(maxWidth: .infinity) }
                .buttonStyle(OutlineButtonStyle()).padding(.top, 6)
        }
        Button("Save workout", action: onSave)
            .buttonStyle(BigButtonStyle())
            .disabled(draft.name.trimmingCharacters(in: .whitespaces).isEmpty || !draft.exercises.contains { !$0.name.trimmingCharacters(in: .whitespaces).isEmpty })
    }

    private func exerciseRow(_ i: Int) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 2) {
                ExercisePicture(name: draft.exercises[i].name, size: 40).padding(.trailing, 6)
                TextField("", text: $draft.exercises[i].name, prompt: Text("Exercise").foregroundStyle(Theme.dim)).coachInput()
                IconButton(icon: "chevron.up", label: "Move up") { move(i, -1) }.disabled(i == 0).frame(width: 30)
                IconButton(icon: "chevron.down", label: "Move down") { move(i, 1) }.disabled(i == draft.exercises.count - 1).frame(width: 30)
                IconButton(icon: "xmark", label: "Remove exercise") { draft.exercises.remove(at: i) }.frame(width: 30)
            }
            HStack(spacing: 6) {
                small("Sets", Binding(get: { String(draft.exercises[i].sets) }, set: { draft.exercises[i].sets = Int($0.filter(\.isNumber).prefix(2)) ?? 3 }), "3", numeric: true)
                small("Reps", $draft.exercises[i].reps, "8-10")
                small("Weight", $draft.exercises[i].weight, "auto")
                small("Rest", $draft.exercises[i].rest, "90s")
            }
            TextField("", text: $draft.exercises[i].notes, prompt: Text("Cue").foregroundStyle(Theme.dim))
                .font(Theme.body(14)).padding(.horizontal, 10).padding(.vertical, 8)
                .background(Theme.bgInput).clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
        }
    }

    private func small(_ label: String, _ text: Binding<String>, _ placeholder: String, numeric: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(label).capsLabel(Theme.dim, size: 10.5)
            TextField("", text: text, prompt: Text(placeholder).foregroundStyle(Theme.dim))
                .keyboardType(numeric ? .numberPad : .default)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
                .font(Theme.body(14)).padding(.horizontal, 10).padding(.vertical, 8)
                .background(Theme.bgInput).clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
        }
    }

    private func move(_ i: Int, _ dir: Int) {
        let j = i + dir
        guard draft.exercises.indices.contains(j) else { return }
        draft.exercises.swapAt(i, j)
    }
}

/// Paste a program, add a photo of it, or describe what you want.
struct WorkoutBuilder: View {
    let history: [Session]
    let onBack: () -> Void
    let onBuilt: ((workouts: [SavedWorkout], message: String)) -> Void

    @State private var source = "trainer"
    @State private var trainer = ""
    @State private var text = ""
    @State private var pick: PhotosPickerItem? = nil
    @State private var photo: UIImage? = nil
    @State private var busy = false
    @State private var error = ""

    var body: some View {
        CoachCard {
            HStack(spacing: 4) {
                SegGroup(options: [("trainer", "Copy a program"), ("me", "Describe it")], value: $source)
                InfoButton(text: source == "trainer"
                           ? "The coach copies the program exactly — every exercise, set and rep — and splits a multi-day plan into separate workouts."
                           : "The coach builds it around your goals, equipment and history.", label: "How it works")
            }
            if source == "trainer" {
                TextField("", text: $trainer, prompt: Text("Trainer's name").foregroundStyle(Theme.dim)).coachInput()
            }
            TextField("", text: $text, prompt: Text(source == "trainer" ? "Day A — Mon\nBench press 4x6 @ 70kg, rest 2 min\n…" : "Upper body with dumbbells, 45 min, Mon and Thu").foregroundStyle(Theme.dim), axis: .vertical)
                .lineLimit(5...12).coachInput()
            HStack(spacing: 10) {
                PhotosPicker(selection: $pick, matching: .images) {
                    Label(photo == nil ? "Photo" : "Change", systemImage: "camera.fill")
                }
                .buttonStyle(OutlineButtonStyle())
                if let photo {
                    Image(uiImage: photo).resizable().scaledToFill().frame(width: 44, height: 44)
                        .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
                    Button("Remove") { self.photo = nil; pick = nil }.font(Theme.body(13.5)).foregroundStyle(Theme.muted)
                }
            }
            if photo != nil { Label("Read by the coach, not stored", systemImage: "lock.fill").font(Theme.meta(12)).foregroundStyle(Theme.dim) }
            if !error.isEmpty { ErrorBox(text: error) }
            Button(busy ? "The coach is reading it…" : "Build my workouts") { Task { await build() } }
                .buttonStyle(BigButtonStyle())
                .disabled(busy || (text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && photo == nil))
                .opacity(busy ? 0.6 : 1)
        }
        .onChange(of: pick) { _, item in
            Task {
                guard let item, let data = try? await item.loadTransferable(type: Data.self), let img = UIImage(data: data) else { return }
                photo = img
            }
        }
    }

    /// ≤1600px JPEG — only sent to Gemini to read, never stored.
    private func jpeg(_ img: UIImage) -> Data? {
        let scale = min(1, 1600 / max(img.size.width, img.size.height))
        let size = CGSize(width: (img.size.width * scale).rounded(), height: (img.size.height * scale).rounded())
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = 1
        return UIGraphicsImageRenderer(size: size, format: fmt).image { _ in img.draw(in: CGRect(origin: .zero, size: size)) }
            .jpegData(compressionQuality: 0.85)
    }

    private func build() async {
        busy = true
        error = ""
        do {
            var res = try await Gemini.buildWorkouts(text: text, imageJPEG: photo.flatMap(jpeg), source: source, history: history)
            res.workouts = res.workouts.map { var w = $0; w.source = source; w.trainer = source == "trainer" ? trainer : ""; return w }
            onBuilt(res)
        } catch {
            self.error = error.localizedDescription.isEmpty ? "The coach couldn't build that — try again." : error.localizedDescription
        }
        busy = false
    }
}
