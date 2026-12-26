import SwiftUI

/// Ports src/screens/History.jsx — every logged session, newest first.
/// Tap → detail; ⋯ → edit sets & notes in place, or delete for good.
struct HistoryView: View {
    @Environment(AppState.self) private var appState

    struct SheetState: Identifiable {
        var id: String
        var deleting = false
    }

    @State private var sheet: SheetState?
    @State private var draft: Session?
    @State private var filter = "all"
    @State private var weekOffset = 0
    @State private var day: String? = nil
    @State private var expanded: Set<String>? = nil

    var body: some View {
        let target = Dashboard.weeklyTarget(LocalStore.shared.backup.aiSettings)
        let rev = Array(appState.history.reversed())
        let shown = rev.filter { h in
            (day == nil || h.date == day) && (filter == "all" || (filter == "cardio") == Self.isCardio(h))
        }
        let open = expanded ?? Self.defaultOpen(rev)
        ScrollView {
            // lazy: a year of sessions only builds the cards on screen
            LazyVStack(alignment: .leading, spacing: 12) {
                monthRow
                weekStrip
                weeklyTarget(target)
                HStack(spacing: 8) {
                    filterChip("all", "All", icon: nil)
                    filterChip("strength", "Strength", icon: "dumbbell.fill")
                    filterChip("cardio", "Cardio", icon: "figure.run")
                    Spacer()
                    if day != nil { RoundIconButton(icon: "calendar.badge.minus", label: "Show every day", size: 34, color: Theme.muted) { day = nil } }
                }

                if shown.isEmpty {
                    Text(rev.isEmpty ? "Nothing logged yet." : "No sessions here.")
                        .font(Theme.body(15)).foregroundStyle(Theme.muted)
                        .frame(maxWidth: .infinity).padding(.top, 40)
                }

                ForEach(shown) { h in
                    if draft?.id == h.id, let d = draft {
                        editCard(d)
                    } else if Self.isCardio(h) {
                        cardioCard(h)
                    } else {
                        sessionCard(h, open: open.contains(h.id))
                    }
                }
            }
            .padding(.horizontal, 16).padding(.top, 4).padding(.bottom, 24)
        }
        .scrollDismissesKeyboard(.interactively)
        .coachScreen()
        .tabRoot("Log")
        .sheet(item: $sheet) { s in menu(s) }
    }

    // MARK: - Week strip

    private var weekStart: Date {
        let monday = Helpers.noonDate(Stats.mondayOf(Helpers.todayStr())) ?? Date()
        return monday.addingTimeInterval(Double(weekOffset) * 7 * 86400)
    }

    private var monthRow: some View {
        HStack(alignment: .center) {
            Text(weekStart.formatted(.dateTime.month(.wide).year())).capsLabel(Theme.amberText, size: 15)
            Spacer()
            RoundIconButton(icon: "plus", label: "Add past workout", size: 48, word: "Add") { appState.screen = .addPast }
        }
    }

    private func filterChip(_ v: String, _ label: String, icon: String?) -> some View {
        let on = filter == v
        return Button { filter = v } label: {
            Group {
                HStack(spacing: 6) {
                    if let icon { Image(systemName: icon).font(.system(size: 13, weight: .bold)) }
                    Text(label).capsLabel(on ? Theme.onAmber : Theme.textBody, size: 13)
                }
            }
            .foregroundStyle(on ? Theme.onAmber : Theme.textBody)
            .frame(minWidth: 30).frame(height: 32).padding(.horizontal, 10)
            .background(on ? Theme.amber : Theme.bgPill).clipShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    private var weekStrip: some View {
        let dates = appState.history.reduce(into: Set<String>()) { $0.insert($1.date) }
        let today = Helpers.todayStr()
        return HStack(spacing: 2) {
            Button { weekOffset -= 1 } label: { Image(systemName: "chevron.left").frame(width: 22, height: 44) }
                .foregroundStyle(Theme.dim).accessibilityLabel("Previous week")
            ForEach(0..<7, id: \.self) { i in
                let d = weekStart.addingTimeInterval(Double(i) * 86400)
                let iso = Self.iso(d)
                let on = day == iso
                Button { day = on ? nil : iso } label: {
                    VStack(spacing: 5) {
                        Text(d.formatted(.dateTime.weekday(.narrow))).capsLabel(Theme.dim, size: 11)
                        Text(d.formatted(.dateTime.day())).font(Theme.head(18, weight: .bold))
                            .foregroundStyle(on ? Theme.onAmber : (iso == today ? Theme.amberText : Theme.textBody))
                            .frame(width: 32, height: 32)
                            .background(on ? Theme.amber : Color.clear)
                            .overlay(Circle().stroke(iso == today && !on ? Theme.amber.opacity(0.6) : .clear))
                            .clipShape(Circle())
                        Circle().fill(dates.contains(iso) ? Theme.amber : .clear).frame(width: 5, height: 5)
                    }
                    .frame(maxWidth: .infinity)
                }
                .buttonStyle(.plain)
                .disabled(iso > today)
                .opacity(iso > today ? 0.35 : 1)
            }
            Button { weekOffset = min(weekOffset + 1, 0) } label: { Image(systemName: "chevron.right").frame(width: 22, height: 44) }
                .foregroundStyle(weekOffset < 0 ? Theme.dim : .clear).disabled(weekOffset >= 0)
                .accessibilityLabel("Next week")
        }
        .padding(.vertical, 8).padding(.horizontal, 4)
        .background(Theme.bgCard)
        .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
    }

    /// This week against your target: a bar and 2/3.
    private func weeklyTarget(_ target: Int) -> some View {
        let done = Stats.weekStats(appState.history, target: target).thisWeek
        let hit = done >= target
        return HStack(spacing: 12) {
            Image(systemName: hit ? "checkmark.seal.fill" : "target").font(.system(size: 19, weight: .semibold)).foregroundStyle(hit ? Theme.green : Theme.amberText)
            ProgressLine(fraction: Double(done) / Double(max(target, 1)), color: hit ? Theme.green : Theme.amber, height: 7)
            Text("\(done)/\(target)").font(Theme.head(18, weight: .bold)).foregroundStyle(hit ? Theme.green : Theme.text).fixedSize()
            Caption("this week")
        }
        .padding(.horizontal, 4).padding(.vertical, 2)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Weekly target: \(done) of \(target) sessions")
    }

    static func iso(_ d: Date) -> String {
        Helpers.isoDay.string(from: d)
    }

    /// The three newest sessions start expanded; older ones are folded.
    static func defaultOpen(_ newestFirst: [Session]) -> Set<String> {
        Set(newestFirst.prefix(3).map(\.id))
    }

    /// Every exercise in it is logged as time/distance (quick cardio, a run…).
    static func isCardio(_ h: Session) -> Bool {
        !h.plan.exercises.isEmpty && h.plan.exercises.allSatisfy { Stats.logMode($0.name, h.plan.sessionType) == "cardio" }
    }

    // MARK: - Read-only cards

    private func cardHeader(_ h: Session, open: Bool?) -> some View {
        HStack(spacing: 12) {
            SessionPicture(session: h, height: 62)
            VStack(alignment: .leading, spacing: 2) {
                Text(h.plan.sessionType).font(Theme.body(17, weight: .bold)).foregroundStyle(Theme.text).lineLimit(1)
                Wrap(spacing: 8, lineSpacing: 2) {
                    Text(Helpers.fmtDate(h.date)).font(Theme.meta(13)).foregroundStyle(Theme.muted).lineLimit(1)
                    if h.isFromHealth { HStack(spacing: 4) {
                            Image(systemName: "heart.fill").font(.system(size: 12)).foregroundStyle(Theme.red).accessibilityLabel("From Apple Health")
                            Caption("Health").accessibilityHidden(true)
                        }.fixedSize() }
                }
            }
            Spacer()
            if let open {
                Button { toggle(h.id) } label: {
                    Image(systemName: "chevron.down").font(.system(size: 13, weight: .semibold))
                        .rotationEffect(.degrees(open ? 180 : 0)).foregroundStyle(Theme.muted)
                        .frame(width: 30, height: 30).background(Theme.bgHigh).clipShape(Circle())
                }
                .accessibilityLabel(open ? "Collapse" : "Expand")
            }
            Button { sheet = SheetState(id: h.id) } label: {
                Image(systemName: "ellipsis").font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.muted)
                    .frame(width: 30, height: 30)
            }
            .accessibilityLabel("Session options")
        }
    }

    private func toggle(_ id: String) {
        var open = expanded ?? Self.defaultOpen(appState.history.reversed())
        if open.contains(id) { open.remove(id) } else { open.insert(id) }
        withAnimation(.easeOut(duration: 0.2)) { expanded = open }
    }

    private func sessionCard(_ h: Session, open: Bool) -> some View {
        let sets = h.log.flatMap { $0.filter(\.isLogged) }
        return CoachCard {
            cardHeader(h, open: open)
            Wrap(spacing: 16, lineSpacing: 6) {
                if let m = h.durationMin { IconStat(icon: "clock", value: "\(m) min", label: "Time") }
                let volume = Stats.sessionVolume(h)
                if volume > 0 { IconStat(icon: Icon.volume, value: "\(volume.formatted()) kg", label: "Volume", word: "lifted") }
                if sets.count > 1 { IconStat(icon: Icon.sets, value: "\(sets.count)", label: "Sets", word: "sets") } // one line = a run, or a whole session from Health
                if let f = h.fin { IconStat(icon: Icon.effort, value: "\(f.rpe)", label: "RPE", word: "effort", tint: Face.color(EffortSlider.mood(f.rpe))) }
            }
            if open {
                ForEach(Array(h.plan.exercises.enumerated()), id: \.offset) { exI, ex in
                    let logged = (h.log[safe: exI] ?? []).filter(\.isLogged)
                    let all = logged.isEmpty ? "—" : logged.map(\.formatted).joined(separator: "  ")
                    let best = logged.max { (Double($0.weight) ?? 0) < (Double($1.weight) ?? 0) }
                    HStack(spacing: 10) {
                        ExercisePicture(name: ex.name, size: 36)
                        Text(ex.name).font(Theme.body(14.5)).foregroundStyle(Theme.textBody).lineLimit(1)
                        Spacer(minLength: 6)
                        Text(best.map { Self.setShort($0) } ?? "—").font(Theme.head(17, weight: .bold)).foregroundStyle(Theme.amberText)
                    }
                    .padding(.leading, 5).padding(.trailing, 10).padding(.vertical, 5)
                    .background(Theme.bgPill)
                    .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel("\(ex.name): \(all)")
                    .accessibilityAddTraits(.isStaticText)
                }
            }
        }
        .contentShape(Rectangle())
        .onTapGesture {
            appState.detailSession = h
            appState.screen = .historyDetail
        }
    }

    /// 24kg×11 → "24kg × 11"; a tick-off set → "✓"
    static func setShort(_ s: SetLog) -> String {
        if !s.weight.isEmpty || !s.reps.isEmpty { return "\(s.weight.isEmpty ? "—" : s.weight + "kg") × \(s.reps.isEmpty ? "?" : s.reps)" }
        return s.formatted
    }

    private func cardioCard(_ h: Session) -> some View {
        let sets = h.log.flatMap { $0.filter(\.isLogged) }
        let km = sets.compactMap { Double($0.dist) }.reduce(0, +)
        let min = sets.compactMap { Double($0.time) }.reduce(0, +)
        return CoachCard {
            HStack(spacing: 12) {
                IconWell(icon: ExercisePicture.figure(h.plan.exercises.first?.name ?? "", "cardio"), tint: Theme.green, size: 46)
                VStack(alignment: .leading, spacing: 2) {
                    Text(h.plan.exercises.first?.name ?? h.plan.sessionType).font(Theme.body(17, weight: .bold)).lineLimit(1)
                    Wrap(spacing: 12, lineSpacing: 2) {
                        Text(Helpers.fmtDate(h.date)).font(Theme.meta(13)).foregroundStyle(Theme.muted).lineLimit(1)
                        if km > 0 && min > 0 { IconStat(icon: "clock", value: "\(Helpers.fmtKg(min)) min", label: "Time") }
                        if h.isFromHealth { HStack(spacing: 4) {
                            Image(systemName: "heart.fill").font(.system(size: 12)).foregroundStyle(Theme.red).accessibilityLabel("From Apple Health")
                            Caption("Health").accessibilityHidden(true)
                        }.fixedSize() }
                    }
                }
                Spacer(minLength: 0)
                VStack(alignment: .trailing, spacing: 2) {
                    Text(km > 0 ? "\(Helpers.fmtKg(km)) km" : "\(Helpers.fmtKg(min)) min").font(Theme.head(20, weight: .bold)).lineLimit(1).fixedSize()
                    if let f = h.fin { IconStat(icon: Icon.effort, value: "\(f.rpe)", label: "RPE", word: "effort", tint: Face.color(EffortSlider.mood(f.rpe))) }
                }
                Button { sheet = SheetState(id: h.id) } label: {
                    Image(systemName: "ellipsis").font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.muted)
                        .frame(width: 26, height: 30)
                }
                .accessibilityLabel("Session options")
            }
            .contentShape(Rectangle())
            .onTapGesture {
                appState.detailSession = h
                appState.screen = .historyDetail
            }
        }
    }

    // MARK: - Edit in place

    private func editCard(_ d: Session) -> some View {
        CoachCard {
            HStack {
                Text(d.plan.sessionType).font(Theme.head(18, weight: .bold))
                Spacer()
                Text(Helpers.fmtDate(d.date)).font(Theme.meta(13)).foregroundStyle(Theme.muted)
            }
            ForEach(Array(d.plan.exercises.enumerated()), id: \.offset) { exI, ex in
                HStack(spacing: 10) {
                    ExercisePicture(name: ex.name, size: 36)
                    Text(ex.name).font(Theme.body(15, weight: .semibold)).foregroundStyle(Theme.textBody)
                }
                .padding(.top, 8)
                let mode = Stats.logMode(ex.name, d.plan.sessionType)
                ForEach(Array((d.log[safe: exI] ?? []).enumerated()), id: \.offset) { setI, s in
                    HStack(spacing: 8) {
                        Text("\(setI + 1)").font(Theme.meta(13)).foregroundStyle(Theme.muted).frame(width: 20)
                        switch mode {
                        case "check":
                            Text(s.done ? "Done" : "Skipped").font(Theme.body(13)).foregroundStyle(Theme.muted)
                        case "cardio":
                            SetField(value: s.time, placeholder: "min") { edit(exI, setI) { $0.time = Helpers.cleanTime($1) }($0) }
                            Text("min").font(Theme.meta(13)).foregroundStyle(Theme.muted)
                            SetField(value: s.dist, placeholder: "km") { edit(exI, setI) { $0.dist = Helpers.cleanDist($1) }($0) }
                            Text("km").font(Theme.meta(13)).foregroundStyle(Theme.muted)
                        default:
                            SetField(value: s.weight, placeholder: "kg") { edit(exI, setI) { $0.weight = Helpers.cleanWeight($1) }($0) }
                            Text("×").font(Theme.meta(13)).foregroundStyle(Theme.muted)
                            SetField(value: s.reps, placeholder: "reps", decimal: false) { edit(exI, setI) { $0.reps = Helpers.cleanReps($1) }($0) }
                        }
                        Spacer()
                    }
                }
            }
            EffortSlider(rpe: Binding(get: { draft?.fin?.rpe ?? 7 }, set: { draft?.fin = draft?.fin ?? FinishInfo(); draft?.fin?.rpe = $0 })).padding(.top, 12)
            HStack(spacing: 10) {
                Image(systemName: "bandage.fill").font(.system(size: 18)).foregroundStyle(Theme.muted).frame(width: 30)
                TextField("", text: Binding(get: { draft?.fin?.pain ?? "" }, set: { draft?.fin = draft?.fin ?? FinishInfo(); draft?.fin?.pain = $0 }),
                          prompt: Text("Pain").foregroundStyle(Theme.dim))
                    .coachInput()
            }
            HStack(spacing: 10) {
                Image(systemName: "text.bubble.fill").font(.system(size: 18)).foregroundStyle(Theme.muted).frame(width: 30)
                TextField("", text: Binding(get: { draft?.fin?.feedback ?? "" }, set: { draft?.fin = draft?.fin ?? FinishInfo(); draft?.fin?.feedback = $0 }),
                          prompt: Text("Feedback").foregroundStyle(Theme.dim))
                    .coachInput()
            }
            HStack(spacing: 10) {
                Button("Save changes") {
                    if let d = draft {
                        // only what this form edits (sets + RPE/pain/feedback),
                        // onto the latest copy — a debrief or another device's
                        // change that arrived while editing must survive
                        var latest = LocalStore.shared.backup.sessions.first { $0.id == d.id } ?? d
                        latest.log = d.log
                        latest.fin = d.fin
                        Task { await appState.updateSession(latest) }
                    }
                    draft = nil
                }
                .buttonStyle(BigButtonStyle())
                Button("Cancel") { draft = nil }
                    .font(Theme.head(15, weight: .semibold)).textCase(.uppercase).foregroundStyle(Theme.muted)
            }
            .padding(.top, 12)
        }
    }

    /// Returns a setter that edits one set of the draft.
    private func edit(_ exI: Int, _ setI: Int, _ apply: @escaping (inout SetLog, String) -> Void) -> (String) -> Void {
        { v in
            guard var d = draft, exI < d.log.count, setI < d.log[exI].count else { return }
            apply(&d.log[exI][setI], v)
            draft = d
        }
    }

    // MARK: - ⋯ sheet

    @ViewBuilder
    private func menu(_ s: SheetState) -> some View {
        let h = appState.history.first { $0.id == s.id }
        VStack(alignment: .leading, spacing: 4) {
            Text("\(h?.plan.sessionType ?? "Session") · \(Helpers.fmtDate(h?.date ?? ""))")
                .font(Theme.head(20, weight: .bold)).padding(.bottom, 8)
            if !s.deleting {
                sheetButton("Edit", icon: "pencil") { draft = h; sheet = nil }
                sheetButton("Delete", icon: "trash", color: Theme.red) { sheet = SheetState(id: s.id, deleting: true) }
            } else {
                Text("Gone from your log and stats, for good.").font(Theme.body(14)).foregroundStyle(Theme.muted)
                Button("Delete") {
                    sheet = nil
                    if let h { Task { await appState.deleteSession(h) } }
                }
                .buttonStyle(BigButtonStyle(danger: true))
                .padding(.top, 8)
            }
            Spacer(minLength: 0)
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .coachSheet()
        .presentationDetents([.height(260)])
        .presentationDragIndicator(.visible)
    }

    private func sheetButton(_ title: String, icon: String, color: Color = Theme.text, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Label { Text(title) } icon: { Image(systemName: icon).frame(width: 24) }
                .font(Theme.body(16)).foregroundStyle(color)
                .frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 11).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
