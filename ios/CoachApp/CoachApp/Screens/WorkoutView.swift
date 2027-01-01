import SwiftUI
import PhotosUI
import AVKit
import AudioToolbox
import UserNotifications

/// Ports src/screens/Workout.jsx — the guided session: set logging
/// (strength kg×reps · cardio min/km · tick-off), rest timer, superset
/// flow, plate math, last-time hints, cue notes + form photo/clip, the
/// per-exercise ⋯ menu and "make it harder". Every edit goes through
/// AppState (persistToday → Firestore), exactly like the web app.
struct WorkoutView: View {
    @Environment(AppState.self) private var appState
    @Environment(\.openURL) private var openURL

    /// per-exercise ⋯ menu: which exercise, which page of the sheet
    struct SheetState: Identifiable {
        var exI: Int
        var mode: Mode
        enum Mode { case menu, swap, remove }
        var id: Int { exI }
    }

    struct HarderState {
        var loading = false
        var caution: String?
        var options: [Gemini.IntensifyOption] = []
        var applied: Set<Int> = []
        var error: String?
    }

    @State private var sheet: SheetState?
    @State private var swapDraft = ""
    @State private var confirmCancel: String? // "top" | "bottom"
    @State private var platesFor: Int?
    @State private var editingCue: Int?
    @State private var cueDraft = ""
    @State private var harder: HarderState?
    @State private var restTask: Task<Void, Never>?
    @State private var mediaVersion = 0 // bump to re-read thumbnails
    @State private var viewer: MediaStore.Item?
    @State private var picking = false // the photo picker is open
    @State private var pickFor: String? // exercise the picked photo/clip is for
    @State private var pickedItem: PhotosPickerItem?
    @State private var mediaError: String?
    /// exercises whose tip (last time + the coach's note) is open
    @State private var tips: Set<Int> = []

    private static let efforts = ["", "easy", "good", "grind"]

    var body: some View {
        if let t = appState.todayPlan {
            content(t)
        } else {
            Color.clear.coachScreen().onAppear { appState.screen = .home }
        }
    }

    // MARK: - Layout

    private func content(_ t: Session) -> some View {
        let p = t.plan
        return ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if confirmCancel == "top" { cancelConfirm(t).padding(.top, 10) }

                overview(p)

                if !p.concerns.isEmpty {
                    card {
                        HStack(alignment: .top, spacing: 10) {
                            Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Theme.amber)
                            ExpandableText(text: p.concerns, lines: 2)
                        }
                    }
                }
                if !p.warmup.isEmpty {
                    step(ExercisePicture.figure(p.warmup.joined(separator: " "), "cardio"), p.warmup, spoken: "Warm-up")
                }

                exerciseCards(t)

                if let c = p.cardio, !(c.desc.isEmpty && c.duration.isEmpty) {
                    step(ExercisePicture.figure(c.desc, "cardio"), [c.desc, c.duration].filter { !$0.isEmpty }, spoken: "Cardio")
                }
                if !p.cooldown.isEmpty { step("figure.cooldown", p.cooldown, spoken: "Cool-down") }

                harderSection(t)

                Button("Finish session") {
                    appState.fin = FinishInfo()
                    appState.screen = .finish
                }
                .buttonStyle(BigButtonStyle())
                .padding(.top, 18)

                Spacer().frame(height: appState.rest == nil ? 24 : 96)
            }
            .padding(16)
        }
        .scrollDismissesKeyboard(.interactively)
        .coachScreen()
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { toolbar(t) }
        .overlay(alignment: .bottom) { restBar }
        .animation(.snappy(duration: 0.3), value: appState.rest != nil)
        .sheet(item: $sheet) { s in actionSheet(s, t) }
        .fullScreenCover(item: Binding(get: { viewer.map { ViewerItem(item: $0) } }, set: { viewer = $0?.item })) { v in
            FormMediaViewer(item: v.item)
        }
        // (the picker closes before it hands over the pick, so closing it
        // must not forget which exercise it was for)
        .photosPicker(isPresented: $picking, selection: $pickedItem, matching: .any(of: [.images, .videos]))
        .onChange(of: pickedItem) { _, item in
            guard let item, let name = pickFor else { return }
            Task { await savePicked(item, for: name) }
        }
        .onChange(of: appState.rest, initial: true) { _, rest in restChanged(rest) }
        .onDisappear { restChanged(nil) } // leaving the screen stops the alerts, not the timer
        .alert(mediaError ?? "", isPresented: Binding(get: { mediaError != nil }, set: { if !$0 { mediaError = nil } })) {
            Button("OK", role: .cancel) {}
        }
    }

    /// What today is: its name, the muscles it works, how long and how
    /// recovered you are. The coach's reasoning waits behind the brain.
    private func overview(_ p: Plan) -> some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 6) {
                Text(p.sessionType.uppercased())
                    .font(Theme.head(40, weight: .bold)).foregroundStyle(Theme.amber).lineLimit(2).minimumScaleFactor(0.6)
                Wrap(spacing: 11, lineSpacing: 0) {
                    if let score = p.recoveryScore { IconStat(icon: "heart.fill", value: "\(score)", label: "Recovery", word: "recovery", tint: scoreColor(score), color: scoreColor(score), size: 15) }
                    if p.estTimeMin > 0 { IconStat(icon: "clock", value: "\(p.estTimeMin)", label: "Minutes", word: "min", size: 15) }
                    if !p.reasoning.isEmpty {
                        InfoButton(text: p.reasoning, label: "Why this session", icon: "brain.head.profile", color: Theme.amberText, word: "why")
                    }
                }
            }
            Spacer(minLength: 0)
            BodyPair.works(p.exercises.map(\.name), height: 124)
        }
        .padding(.top, 2)
    }

    private func scoreColor(_ v: Int) -> Color { v >= 70 ? Theme.green : v >= 45 ? Theme.amberText : Theme.red }

    /// Warm-up, cardio, cool-down: a figure doing it and what to do.
    private func step(_ figure: String, _ lines: [String], spoken: String) -> some View {
        card {
            HStack(spacing: 12) {
                IconWell(icon: figure, tint: Theme.green, size: 40)
                Text(lines.joined(separator: " · ")).font(Theme.body(14.5)).foregroundStyle(Theme.textBody)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(spoken): \(lines.joined(separator: ", "))")
        }
    }

    /// Glass bar: back to Today (the session keeps going), sets done, the
    /// coach and cancel.
    @ToolbarContentBuilder
    private func toolbar(_ t: Session) -> some ToolbarContent {
        let total = t.log.reduce(0) { $0 + $1.count }
        let done = t.log.reduce(0) { $0 + $1.filter(\.done).count }
        ToolbarItem(placement: .principal) {
            Text("\(done)/\(total) sets").capsLabel(done == total && total > 0 ? Theme.green : Theme.text, size: 16)
                .contentTransition(.numericText())
                .animation(.snappy, value: done)
        }
        ToolbarItemGroup(placement: .topBarTrailing) {
            Button { appState.openCoach() } label: { BarIcon(icon: "bubble.left", word: "Coach") }
                .accessibilityLabel("Ask the coach")
            Button { withAnimation(.snappy) { confirmCancel = confirmCancel == "top" ? nil : "top" } } label: { BarIcon(icon: "xmark", word: "Cancel") }
                .accessibilityLabel("Cancel this session")
        }
    }

    private func cancelConfirm(_ t: Session) -> some View {
        let anyLogged = t.log.contains { $0.contains(where: \.isLogged) }
        return HStack(spacing: 10) {
            Text(anyLogged ? "Discard it, with the sets you logged?" : "Discard this session?")
                .font(Theme.body(13.5)).foregroundStyle(Theme.textBody)
            Spacer(minLength: 4)
            Button("Discard") { appState.cancelSession() }
                .font(Theme.head(14, weight: .bold)).foregroundStyle(Theme.red)
            Button("Keep") { confirmCancel = nil }
                .font(Theme.head(14, weight: .bold)).foregroundStyle(Theme.muted)
        }
        .padding(12)
        .background(Theme.redBg)
        .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
    }

    // MARK: - Exercises

    /// Per-exercise context: logging mode, last time, suggestion, plate target.
    private struct ExMeta {
        var ex: Plan.Exercise
        var exI: Int
        var mode: String
        var lastPerf: Stats.LastPerformance?
        var suggest: Double?
        var plateTarget: Double?
        /// every set ticked: its picture turns green
        var done: Bool
    }

    private func exMeta(_ t: Session, _ exI: Int) -> ExMeta {
        let ex = t.plan.exercises[exI]
        let mode = Stats.logMode(ex.name, t.plan.sessionType)
        let lastPerf = Stats.lastPerformance(appState.history, ex.name)
        let suggest = mode != "strength" ? nil : Stats.suggestNextWeight(lastPerf, ex.reps)
        let typed = t.log[safe: exI]?.reversed().compactMap { Double($0.weight) }.first { $0 > 0 }
        let plateTarget = mode != "strength" ? nil : (typed ?? suggest ?? leadingNumber(ex.suggestedWeight))
        let sets = t.log[safe: exI] ?? []
        return ExMeta(ex: ex, exI: exI, mode: mode, lastPerf: lastPerf, suggest: suggest, plateTarget: plateTarget,
                      done: !sets.isEmpty && sets.allSatisfy(\.done))
    }

    /// parseFloat("24kg") → 24, like JS.
    private func leadingNumber(_ s: String) -> Double? {
        guard let g = Stats.firstMatch(#"^\s*(\d+(?:\.\d+)?)"#, in: s), let n = g[safe: 1] ?? nil else { return nil }
        return Double(n)
    }

    /// Superset flow: two exercises sharing a letter merge into one card
    /// with rows interleaved A1 B1 A2 B2 — tick straight down.
    @ViewBuilder
    private func exerciseCards(_ t: Session) -> some View {
        let groups = groupedExercises(t.plan.exercises)
        ForEach(groups, id: \.self) { g in
            if g.count == 2 {
                let a = exMeta(t, g[0]), b = exMeta(t, g[1])
                exCard {
                    exHeader(a, dot: Theme.green, paired: true)
                    HStack(spacing: 8) { // the two are done back to back
                        Rectangle().fill(Theme.border).frame(height: 1)
                        Image(systemName: "link").font(.system(size: 13, weight: .bold)).foregroundStyle(Theme.green)
                        Caption("superset", color: Theme.green)
                        Rectangle().fill(Theme.border).frame(height: 1)
                    }
                    .padding(.vertical, 4)
                    .accessibilityElement().accessibilityLabel("Superset \(a.ex.superset)")
                    exHeader(b, dot: Theme.amber, paired: true)
                    let rounds = max(t.log[safe: a.exI]?.count ?? 0, t.log[safe: b.exI]?.count ?? 0)
                    VStack(spacing: 8) {
                        ForEach(0..<rounds, id: \.self) { r in
                            setRow(t, a, r, dot: Theme.green)
                            setRow(t, b, r, dot: Theme.amber)
                        }
                    }
                    .padding(.top, 10)
                }
            } else {
                let m = exMeta(t, g[0])
                exCard {
                    exHeader(m, dot: nil, paired: false)
                    VStack(spacing: 8) {
                        ForEach(0..<(t.log[safe: m.exI]?.count ?? 0), id: \.self) { setRow(t, m, $0, dot: nil) }
                    }
                    .padding(.top, 10)
                }
            }
        }
    }

    /// [[i]] or [[i, partner]] in plan order — like the web's renderedIdx walk.
    private func groupedExercises(_ exs: [Plan.Exercise]) -> [[Int]] {
        var seen = Set<Int>(), out: [[Int]] = []
        for (i, ex) in exs.enumerated() where !seen.contains(i) {
            let partner = ex.superset.isEmpty ? nil
                : exs.indices.first { $0 != i && exs[$0].superset == ex.superset }
            if let partner, partner > i {
                seen.formUnion([i, partner]); out.append([i, partner])
            } else {
                seen.insert(i); out.append([i])
            }
        }
        return out
    }

    private func exHeader(_ m: ExMeta, dot: Color?, paired: Bool) -> some View {
        let ex = m.ex
        let key = cueKey(ex.name)
        let cue = LocalStore.shared.backup.aiSettings.cueNotes[key]
        let media = mediaVersion >= 0 ? MediaStore.get(key) : nil
        let tryWeight = m.suggest.map { "\(Helpers.fmtKg($0))kg" } ?? (m.mode == "strength" && !ex.suggestedWeight.isEmpty ? ex.suggestedWeight : nil)
        let lastSets = m.lastPerf.map { $0.sets.map(\.formatted).joined(separator: "  ") }
        let hasTip = lastSets != nil || !ex.notes.isEmpty
        // the muscles it works (or your own form photo), what to do, and the
        // weight to try; last time and the coach's note open with the ⓘ
        return VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 12) {
                if let media, editingCue != m.exI {
                    Button {
                        Diagnostics.note("form viewer")
                        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                        viewer = media
                    } label: { mediaThumb(media) }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Form reference for \(ex.name)")
                } else {
                    ExercisePicture(name: ex.name, sessionType: m.mode == "check" ? "stretch" : nil, size: 60, done: m.done)
                }
                VStack(alignment: .leading, spacing: 7) {
                    HStack(alignment: .firstTextBaseline, spacing: 6) {
                        if let dot { Circle().fill(dot).frame(width: 8, height: 8) }
                        Text(ex.name).font(Theme.head(20, weight: .bold)).lineLimit(2)
                        Spacer(minLength: 2)
                        Button { sheet = SheetState(exI: m.exI, mode: .menu) } label: {
                            Image(systemName: "ellipsis").font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.muted)
                                .frame(width: 32, height: 24)
                        }
                        .accessibilityLabel("Options for \(ex.name)")
                    }
                    Wrap(spacing: 12, lineSpacing: 8) {
                        Text("\(ex.sets) × \(ex.reps)").font(Theme.head(18, weight: .bold)).foregroundStyle(Theme.text)
                        if let tryWeight {
                            HStack(spacing: 3) {
                                if m.suggest != nil && m.lastPerf != nil { Image(systemName: "arrow.up").font(.system(size: 11, weight: .bold)) }
                                Text(tryWeight).font(Theme.head(16, weight: .bold))
                            }
                            .foregroundStyle(Theme.amberText)
                            .padding(.horizontal, 8).padding(.vertical, 2)
                            .background(Theme.amberBg).clipShape(Capsule())
                            .accessibilityElement(children: .ignore).accessibilityLabel("Try \(tryWeight)")
                        }
                        if !ex.rest.isEmpty, Int(ex.rest.prefix(while: \.isNumber)) != 0 { IconStat(icon: Icon.rest, value: ex.rest, label: "Rest", word: "rest") }
                        if !ex.rpe.isEmpty { IconStat(icon: Icon.effort, value: ex.rpe, label: "RPE", word: "effort") }
                        if let target = m.plateTarget {
                            smallIcon("scalemass", "plates", on: platesFor == m.exI, label: "Plate breakdown for \(Helpers.fmtKg(target))kg") {
                                platesFor = platesFor == m.exI ? nil : m.exI
                            }
                        }
                        if hasTip {
                            smallIcon("info.circle", "tips", on: tips.contains(m.exI), label: "Tip for \(ex.name)") {
                                if tips.contains(m.exI) { tips.remove(m.exI) } else { tips.insert(m.exI) }
                            }
                        }
                    }
                }
            }
            if platesFor == m.exI, let target = m.plateTarget { plateLine(target) }
            if tips.contains(m.exI) {
                VStack(alignment: .leading, spacing: 6) {
                    if let lastSets {
                        Label(lastSets, systemImage: "clock.arrow.circlepath").font(Theme.meta(13.5)).foregroundStyle(Theme.muted)
                            .accessibilityLabel("Last time: \(lastSets)")
                    }
                    if !ex.notes.isEmpty { Label(ex.notes, systemImage: "brain.head.profile").font(Theme.body(13.5)).foregroundStyle(Theme.textBody) }
                    if !paired && !ex.superset.isEmpty { Label("Superset \(ex.superset)", systemImage: "link").font(Theme.meta(13)).foregroundStyle(Theme.green) }
                }
            }
            if editingCue == m.exI {
                cueEditor(ex.name, hasMedia: media != nil)
            } else if let cue {
                Label(cue, systemImage: "pencil").font(Theme.body(13.5)).foregroundStyle(Theme.amber)
                    .onTapGesture { cueDraft = cue; editingCue = m.exI }
            }
        }
    }

    private func smallIcon(_ icon: String, _ word: String, on: Bool, label: String, _ action: @escaping () -> Void) -> some View {
        Button { withAnimation(.snappy(duration: 0.2)) { action() } } label: {
            HStack(spacing: 4) {
                Image(systemName: icon).font(.system(size: 15, weight: .medium)).foregroundStyle(on ? Theme.amber : Theme.muted)
                Caption(word, color: on ? Theme.amber : Theme.muted, size: 12)
            }
                .frame(height: 24).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }

    private func plateLine(_ target: Double) -> some View {
        let gym = LocalStore.shared.backup.aiSettings
        let bar = gym.barKg ?? Helpers.defaultBarKg
        let plates = Helpers.parsePlates(gym.plates) ?? Helpers.defaultPlates
        guard let info = Helpers.plateBreakdown(target, barKg: bar, plates: plates) else { return Text("") }
        let kg = Helpers.fmtKg
        var s = info.perSide.isEmpty
            ? "\(kg(target))kg → bar only (\(kg(info.bar))kg\(target < info.bar ? " — lighter than the bar" : ""))"
            : "\(kg(target))kg → \(kg(info.bar))kg bar + \(info.perSide.map(kg).joined(separator: " + ")) per side"
        if !info.perSide.isEmpty && !info.exact { s += " · closest load \(kg(info.loaded))kg" }
        return Text(s).font(Theme.meta(13)).foregroundStyle(Theme.amber)
    }

    private func setRow(_ t: Session, _ m: ExMeta, _ setI: Int, dot: Color?) -> some View {
        let set = t.log[safe: m.exI]?[safe: setI] ?? SetLog()
        let last = m.lastPerf?.sets[safe: setI]
        let exists = t.log[safe: m.exI]?[safe: setI] != nil
        return HStack(spacing: 8) {
            if let dot { Circle().fill(dot).frame(width: 8, height: 8) }
            Button { toggleSet(t, m.exI, setI, set) } label: {
                Text(set.done ? "✓" : "\(setI + 1)")
                    .font(Theme.meta(14, weight: .medium))
                    .frame(width: 34, height: 34)
                    .foregroundStyle(set.done ? Theme.bg : Theme.text)
                    .background(set.done ? Theme.green : Theme.bgPill)
                    .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
            }
            .accessibilityLabel(set.done ? "Set \(setI + 1) done" : "Set \(setI + 1)")
            switch m.mode {
            case "check":
                Text(m.ex.reps)
                    .font(Theme.body(13.5)).foregroundStyle(Theme.textBody)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(Rectangle())
                    .onTapGesture { toggleSet(t, m.exI, setI, set) }
            case "cardio":
                numField(set.time, last?.time.nonEmpty ?? "min") { appState.updateSet(m.exI, setI, time: $0) }
                Text("min").font(Theme.meta(13)).foregroundStyle(Theme.muted)
                numField(set.dist, last?.dist.nonEmpty ?? "km") { appState.updateSet(m.exI, setI, dist: $0) }
                Text("km").font(Theme.meta(13)).foregroundStyle(Theme.muted)
            default:
                numField(set.weight, m.suggest.map(Helpers.fmtKg) ?? last?.weight.nonEmpty ?? "kg") { appState.updateSet(m.exI, setI, weight: $0) }
                Text("×").font(Theme.meta(13)).foregroundStyle(Theme.muted)
                numField(set.reps, last?.reps.nonEmpty ?? "reps", decimal: false) { appState.updateSet(m.exI, setI, reps: $0) }
            }
            if m.mode != "check" {
                // how it felt, as a face (easy · good · grind), once the set is
                // ticked — its space stays reserved
                let showEffort = set.done || !set.effort.isEmpty
                Button {
                    let i = Self.efforts.firstIndex(of: set.effort) ?? 0
                    appState.updateSet(m.exI, setI, effort: Self.efforts[(i + 1) % Self.efforts.count])
                } label: {
                    Face(mood: set.effort == "easy" ? 1 : set.effort == "grind" ? -1 : 0, size: 28, blank: set.effort.isEmpty)
                        .frame(width: 44, height: 34).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .opacity(showEffort ? 1 : 0)
                .disabled(!showEffort)
                .accessibilityHidden(!showEffort)
                .accessibilityLabel("Effort for set \(setI + 1): \(set.effort.isEmpty ? "not rated" : set.effort)")
            }
        }
        .opacity(exists ? 1 : 0)
    }

    private func numField(_ value: String, _ placeholder: String, decimal: Bool = true, set: @escaping (String) -> Void) -> some View {
        TextField("", text: Binding(get: { value }, set: set), prompt: Text(placeholder).foregroundStyle(Theme.dim))
            .keyboardType(decimal ? .decimalPad : .numberPad)
            .multilineTextAlignment(.center)
            .font(Theme.data(15))
            .frame(maxWidth: 76)
            .padding(.vertical, 8)
            .background(Theme.bgInput)
            .overlay(RoundedRectangle(cornerRadius: Theme.radiusSm).stroke(Theme.borderDim))
            .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
    }

    // MARK: - Cue notes + form media

    private func cueKey(_ name: String) -> String { name.trimmingCharacters(in: .whitespaces).lowercased() }

    private func cueEditor(_ name: String, hasMedia: Bool) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            TextField("", text: $cueDraft, prompt: Text("Note to self, e.g. seat height 4").foregroundStyle(Theme.dim), axis: .vertical)
                .lineLimit(2...5)
                .coachInput()
            HStack(spacing: 8) {
                chip("Save", on: true) { saveCue(name) }
                chip(hasMedia ? "Replace photo" : "Add photo") {
                    Diagnostics.note("photo picker")
                    pickFor = name; picking = true
                }
                if hasMedia { chip("Remove photo") { MediaStore.remove(cueKey(name)); mediaVersion += 1 } }
                chip("Cancel") { editingCue = nil }
            }
            Label("Stays on this iPhone", systemImage: "lock.fill").font(Theme.meta(12)).foregroundStyle(Theme.dim)
        }
        .padding(.top, 6)
    }

    private func saveCue(_ name: String) {
        let text = String(cueDraft.trimmingCharacters(in: .whitespacesAndNewlines).prefix(200))
        let key = cueKey(name)
        LocalStore.shared.updateAISettings { s in
            if text.isEmpty { s.cueNotes[key] = nil } else { s.cueNotes[key] = text }
        }
        editingCue = nil
    }

    private func savePicked(_ item: PhotosPickerItem, for name: String) async {
        defer { pickedItem = nil; pickFor = nil }
        let key = cueKey(name)
        var saved = false
        if item.supportedContentTypes.contains(where: { $0.conforms(to: .movie) }),
           let movie = try? await item.loadTransferable(type: PickedMovie.self) {
            let size = (try? FileManager.default.attributesOfItem(atPath: movie.url.path)[.size] as? Int) ?? 0
            if size > 60 * 1024 * 1024 {
                try? FileManager.default.removeItem(at: movie.url)
                mediaError = "That file is over 60MB — record a shorter clip."
                return
            }
            saved = (try? MediaStore.put(key, movieAt: movie.url)) != nil
            try? FileManager.default.removeItem(at: movie.url)
        } else if let data = try? await item.loadTransferable(type: Data.self),
                  let img = UIImage(data: data), let jpg = img.jpegData(compressionQuality: 0.85) {
            saved = (try? MediaStore.put(key, imageData: jpg)) != nil
        }
        if !saved { mediaError = "Couldn't open that one — try another." }
        mediaVersion += 1
    }

    private func mediaThumb(_ m: MediaStore.Item) -> some View {
        ZStack {
            if !m.isVideo, let img = UIImage(contentsOfFile: m.url.path) {
                Image(uiImage: img).resizable().scaledToFill()
            } else {
                Theme.bgPill
            }
            if m.isVideo { Image(systemName: "play.fill").font(.system(size: 18)).foregroundStyle(.white).shadow(radius: 3) }
        }
        .frame(width: 60, height: 60)
        .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
    }

    private struct ViewerItem: Identifiable { let item: MediaStore.Item; var id: URL { item.url } }

    // MARK: - ⋯ menu (bottom sheet)

    @ViewBuilder
    private func actionSheet(_ s: SheetState, _ t: Session) -> some View {
        let ex = t.plan.exercises[safe: s.exI]
        let rows = t.log[safe: s.exI] ?? []
        let canDrop = rows.count > 1 && !(rows.last?.isLogged ?? true)
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 12) {
                ExercisePicture(name: ex?.name ?? "", size: 44)
                Text(ex?.name ?? "").font(Theme.head(20, weight: .bold))
            }
            .padding(.bottom, 8)
            switch s.mode {
            case .menu:
                if let ex, !ex.alt.isEmpty {
                    sheetItem("Swap to \(ex.alt)", icon: "arrow.left.arrow.right", color: Theme.green) { sheet = nil; appState.swapExercise(s.exI) }
                }
                sheetItem("Did something else…", icon: "pencil.line", color: Theme.green) { swapDraft = ""; sheet = SheetState(exI: s.exI, mode: .swap) }
                sheetItem("How-to video", icon: "play.rectangle") {
                    sheet = nil
                    let q = "how to \(ex?.name ?? "") proper form".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? ""
                    if let url = URL(string: "https://www.youtube.com/results?search_query=\(q)") { openURL(url) }
                }
                sheetItem("Add set", icon: "plus") { sheet = nil; appState.adjustSets(s.exI, +1) }
                sheetItem("Remove set", icon: "minus", enabled: canDrop) { sheet = nil; appState.adjustSets(s.exI, -1) }
                let cue = LocalStore.shared.backup.aiSettings.cueNotes[cueKey(ex?.name ?? "")]
                sheetItem(cue == nil ? "Note or photo" : "Edit note", icon: "note.text") {
                    cueDraft = cue ?? ""; editingCue = s.exI; sheet = nil
                }
                sheetItem("Remove exercise", icon: "trash", color: Theme.red) { sheet = SheetState(exI: s.exI, mode: .remove) }
            case .swap:
                TextField("", text: Binding(get: { swapDraft }, set: { swapDraft = String($0.prefix(60)) }),
                          prompt: Text("What did you do instead?").foregroundStyle(Theme.dim))
                    .coachInput()
                    .onSubmit { saveSwap(s.exI) }
                Button("Swap it in") { saveSwap(s.exI) }
                    .buttonStyle(BigButtonStyle())
                    .disabled(swapDraft.trimmingCharacters(in: .whitespaces).isEmpty)
                    .padding(.top, 8)
            case .remove:
                if rows.contains(where: \.isLogged) {
                    Label("Its logged sets go too.", systemImage: "exclamationmark.triangle").font(Theme.body(14)).foregroundStyle(Theme.muted)
                }
                Button("Remove exercise") { sheet = nil; appState.removeExercise(s.exI) }
                    .buttonStyle(BigButtonStyle(danger: true))
                    .padding(.top, 8)
            }
            Spacer(minLength: 0)
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .coachSheet()
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
    }

    private func saveSwap(_ exI: Int) {
        let name = swapDraft.trimmingCharacters(in: .whitespaces)
        if !name.isEmpty { appState.renameExercise(exI, name) }
        sheet = nil
    }

    private func sheetItem(_ title: String, icon: String, color: Color = Theme.text, enabled: Bool = true, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Label { Text(title) } icon: { Image(systemName: icon).frame(width: 24) }
                .font(Theme.body(16)).foregroundStyle(enabled ? color : Theme.dim)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.vertical, 11)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }

    // MARK: - Make it harder

    @ViewBuilder
    private func harderSection(_ t: Session) -> some View {
        if let h = harder {
            card {
                HStack {
                    Image(systemName: "flame.fill").font(.system(size: 18)).foregroundStyle(Theme.amber).accessibilityLabel("Push harder")
                    Spacer()
                    IconButton(icon: "xmark", label: "Close") { harder = nil }.frame(height: 24)
                }
                if let c = h.caution { Text(c).font(Theme.body(13.5)).foregroundStyle(Theme.amber) }
                if h.loading { ProgressView().tint(Theme.amber).frame(maxWidth: .infinity).accessibilityLabel("Picking upgrades") }
                if let e = h.error { Text(e).font(Theme.body(14)).foregroundStyle(Theme.amber) }
                ForEach(Array(h.options.enumerated()), id: \.offset) { i, o in
                    let applied = h.applied.contains(i)
                    HStack(alignment: .top, spacing: 10) {
                        ExercisePicture(name: o.exercise?.name ?? o.target, size: 40)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(harderLabel(o)).font(Theme.body(14.5))
                            if !o.why.isEmpty { Text(o.why).font(Theme.meta(12)).foregroundStyle(Theme.muted) }
                        }
                        Spacer()
                        Button {
                            if appState.applyHarder(o) { harder?.applied.insert(i) }
                        } label: {
                            Image(systemName: applied ? "checkmark.circle.fill" : "plus.circle").font(.system(size: 24))
                                .foregroundStyle(applied ? Theme.muted : Theme.green).frame(width: 40, height: 36)
                        }
                        .disabled(applied)
                        .accessibilityLabel(applied ? "Added" : "Add it")
                    }
                    .padding(.top, 6)
                }
                if !h.loading && h.error == nil && h.options.isEmpty {
                    Text("Nothing to add today — finish strong.").font(Theme.body(14)).foregroundStyle(Theme.muted)
                }
            }
        } else {
            Button { Task { await openHarder(t) } } label: { Label("Harder", systemImage: "flame.fill") }
                .accessibilityLabel("Make it harder")
                .font(Theme.head(16, weight: .semibold))
                .foregroundStyle(Theme.amber)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 14)
                .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.amber.opacity(0.5), style: StrokeStyle(lineWidth: 1, dash: [5])))
                .padding(.top, 14)
        }
    }

    private func openHarder(_ t: Session) async {
        let health = LocalStore.shared.backup.health
        // gentle data-driven reminder, shown instantly while the AI thinks
        let caution = Stats.recoveryCaution(t.checkin, appState.history, health)
        harder = HarderState(loading: true, caution: caution)
        do {
            let res = try await Gemini.intensifyWorkout(today: t, history: appState.history, healthLog: health)
            harder = HarderState(caution: caution ?? (res.note.isEmpty ? nil : res.note), options: res.options)
        } catch Gemini.GeminiError.server(let refusal) {
            harder = HarderState(caution: caution, error: refusal)
        } catch {
            harder = HarderState(caution: caution, error: "Couldn’t reach the coach — try again in a moment.")
        }
    }

    private func harderLabel(_ o: Gemini.IntensifyOption) -> String {
        let w = { (ex: Plan.Exercise) in ex.suggestedWeight.isEmpty ? "" : " @ \(ex.suggestedWeight)" }
        switch o.kind {
        case "add": return o.exercise.map { "Add \($0.name) — \($0.sets)×\($0.reps)\(w($0))" } ?? "Add an exercise"
        case "extraSet": return "One more set of \(o.target)"
        default: return o.exercise.map { "Swap \(o.target) → \($0.name) — \($0.sets)×\($0.reps)\(w($0))" } ?? "Swap \(o.target)"
        }
    }

    // MARK: - Rest timer

    /// "90s" → 90 · "2min" → 120 · "1-2min" → 120 · fallback 90 (parseRestSeconds).
    static func parseRestSeconds(_ rest: String) -> Double {
        guard let g = Stats.firstMatch(#"(\d+)(?:\s*-\s*(\d+))?\s*(s|sec|m|min)?"#, in: rest),
              let first = g[safe: 1] ?? nil, let n = Double((g[safe: 2] ?? nil) ?? first) else { return 90 }
        let unit = ((g[safe: 3] ?? nil) ?? "s").lowercased()
        let secs = unit.hasPrefix("m") ? n * 60 : n
        return min(max(secs, 15), 600)
    }

    private func toggleSet(_ t: Session, _ exI: Int, _ setI: Int, _ set: SetLog) {
        let turningOn = !set.done
        appState.updateSet(exI, setI, done: turningOn)
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        guard turningOn, let ex = t.plan.exercises[safe: exI] else { return }
        appState.startRest(seconds: Self.parseRestSeconds(ex.rest), exName: ex.name)
    }

    /// The rest timer lives in AppState (a set ticked on the Watch starts
    /// it too); this view does the iPhone's part: screen on, notification,
    /// buzz.
    private func restChanged(_ rest: AppState.RestTimer?) {
        restTask?.cancel()
        restTask = nil
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ["rest-timer"])
        guard let rest else { UIApplication.shared.isIdleTimerDisabled = false; return }
        // Settings → Alerts & reports decides which of these happen; a set
        // logged on the Watch is the Watch's to announce — it taps the wrist
        let phone = !rest.fromWatch
        let sound = Prefs.isOn("restSound"), buzz = Prefs.isOn("restVibrate")
        if phone && Prefs.isOn("keepAwake") { UIApplication.shared.isIdleTimerDisabled = true } // screen stays on while resting
        let left = rest.endsAt.timeIntervalSinceNow
        // a real notification: fires even with the phone locked or in another
        // app — unless the COACH Watch app is in use, which buzzes for itself
        // (a locked iPhone would mirror this one to the Watch: two alerts)
        if phone, Prefs.isOn("restNotify"), !WatchSync.shared.watchActive, left > 0 {
            let center = UNUserNotificationCenter.current()
            let exName = rest.exName
            center.requestAuthorization(options: [.alert, .sound]) { granted, _ in
                guard granted else { return }
                let content = UNMutableNotificationContent()
                content.title = "⏱ Rest over — GO"
                content.body = "Next set: \(exName)"
                content.sound = sound ? .default : nil
                center.add(UNNotificationRequest(identifier: "rest-timer", content: content,
                                                 trigger: UNTimeIntervalNotificationTrigger(timeInterval: left, repeats: false)))
            }
        }
        restTask = Task { @MainActor in
            if left > 0 {
                try? await Task.sleep(nanoseconds: UInt64(left * 1_000_000_000))
                guard !Task.isCancelled else { return }
                if phone && buzz { UINotificationFeedbackGenerator().notificationOccurred(.success) }
                if phone && sound { AudioServicesPlaySystemSound(1005) }
            }
            try? await Task.sleep(nanoseconds: 4_000_000_000)
            guard !Task.isCancelled else { return }
            UIApplication.shared.isIdleTimerDisabled = false
            if appState.rest == rest { appState.stopRest() }
        }
    }

    /// The rest timer floats over the session as a glass capsule; the
    /// amber fill drains as the rest runs out and turns green at GO.
    @ViewBuilder
    private var restBar: some View {
        if let timer = appState.rest {
            TimelineView(.periodic(from: .now, by: 0.25)) { ctx in
                let remaining = Int(ceil(timer.endsAt.timeIntervalSince(ctx.date)))
                let frac = max(0, min(1, Double(remaining) / timer.total))
                let over = remaining <= 0
                HStack(spacing: 12) {
                    Text(over ? "GO" : String(format: "%d:%02d", max(remaining, 0) / 60, max(remaining, 0) % 60))
                        .font(Theme.data(24))
                        .foregroundStyle(over ? Theme.green : Theme.text)
                        .contentTransition(.numericText(countsDown: true))
                    Text(over ? "Next set · \(timer.exName)" : timer.exName)
                        .font(Theme.body(14)).foregroundStyle(Theme.textBody).lineLimit(1)
                    Spacer(minLength: 4)
                    Button("Skip") { appState.stopRest() }
                        .font(Theme.head(15, weight: .semibold)).textCase(.uppercase)
                        .foregroundStyle(Theme.text)
                        .padding(.horizontal, 14).padding(.vertical, 8)
                        .glassEffect(.regular.interactive(), in: .capsule)
                }
                .padding(.leading, 22).padding(.trailing, 8)
                .frame(height: 60)
                .background(alignment: .leading) {
                    GeometryReader { geo in
                        Capsule().fill((over ? Theme.green : Theme.amber).opacity(0.3))
                            .frame(width: max(60, geo.size.width * (over ? 1 : frac)))
                    }
                }
                .glassEffect(.regular, in: .capsule)
                .animation(.linear(duration: 0.25), value: frac)
            }
            .padding(.horizontal, 12).padding(.bottom, 6)
            .transition(.move(edge: .bottom).combined(with: .opacity))
            .accessibilityIdentifier("rest-bar")
        }
    }

    // MARK: - Small pieces

    private func card(@ViewBuilder _ content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 6) { content() }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.bgCard)
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(Theme.border))
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .padding(.top, 12)
    }

    private func exCard(@ViewBuilder _ content: () -> some View) -> some View {
        card(content)
    }

    private func chip(_ title: String, on: Bool = false, action: @escaping () -> Void) -> some View {
        Button(title, action: action)
            .font(Theme.body(13, weight: on ? .semibold : .regular))
            .foregroundStyle(on ? Theme.bg : Theme.text)
            .padding(.horizontal, 11).padding(.vertical, 7)
            .background(on ? Theme.green : Theme.bgPill)
            .clipShape(Capsule())
    }
}

private extension String {
    var nonEmpty: String? { isEmpty ? nil : self }
}

/// The form photo or clip, full screen. A view of its own so the player is
/// made once — the workout underneath redraws (rest timer, Watch) and would
/// otherwise restart the clip.
private struct FormMediaViewer: View {
    @Environment(\.dismiss) private var dismiss
    let item: MediaStore.Item
    @State private var player: AVPlayer?

    var body: some View {
        ZStack(alignment: .topTrailing) {
            Color.black.ignoresSafeArea()
            if item.isVideo {
                VideoPlayer(player: player)
            } else if let img = UIImage(contentsOfFile: item.url.path) {
                Image(uiImage: img).resizable().scaledToFit().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            Button { dismiss() } label: {
                Image(systemName: "xmark").font(.system(size: 17, weight: .semibold)).foregroundStyle(.white).frame(width: 44, height: 44)
            }
            .glassEffect(.regular.interactive(), in: .circle)
            .padding(16)
            .accessibilityLabel("Close photo")
        }
        .onAppear { if item.isVideo { player = AVPlayer(url: item.url) } }
        .onDisappear { player?.pause() }
    }
}
