import SwiftUI

/// Ports src/screens/Home.jsx — the Today tab: readiness, this week's
/// numbers, the start button, quick launchers, today's plan and the
/// coach's notes.
struct HomeView: View {
    @Environment(AppState.self) private var appState
    @State private var quickCardioKind: String? = nil
    /// the recovery note: nil = open by itself when it says to go easier
    @State private var noteOpen: Bool? = nil
    @State private var openReviews: Set<String> = []
    /// the readiness notice was dismissed on this day (yyyy-MM-dd)
    /// Dismissing today's recovery notice is account state (`noticeDismissed`,
    /// shared with the web app), so every device hides it.
    private var noticeDismissed: String {
        _ = appState.stateTick
        if case .string(let d)? = Cloud.shared.stateValue("noticeDismissed") { return d }
        return ""
    }

    private var doneToday: Bool { appState.todayPlan?.finished == true }
    private var inProgress: Bool { appState.todayPlan != nil && appState.todayPlan?.finished == false }
    private var settings: AISettings { LocalStore.shared.backup.aiSettings }
    private var health: [HealthRow] { LocalStore.shared.backup.health }

    private var showReview: Bool {
        guard let r = appState.weeklyReview else { return false }
        return Date().timeIntervalSince1970 * 1000 - r.at < 7 * 86400 * 1000
    }
    private var showMonthly: Bool {
        guard let r = appState.monthlyReport else { return false }
        return Date().timeIntervalSince1970 * 1000 - r.at < 10 * 86400 * 1000
    }

    var body: some View {
        let target = Dashboard.weeklyTarget(settings)
        // health rows change in place (today's row fills in), so they're part of the key
        let healthKey = "\(Helpers.todayStr())|\(health.count)|\(health.last.map { "\($0)" } ?? "")"
        let week = appState.memo("home-week|\(target)|\(Helpers.todayStr())") { Stats.weekStats(appState.history, target: target) }
        let kcal = appState.memo("home-kcal|\(healthKey)") { Calories.stats(appState.history, bodyKg: Calories.latestBodyWeightKg(health)).thisWeek }
        let readiness = appState.memo("home-readiness|\(healthKey)") { Dashboard.readiness(appState.history, health) }

        ScrollView {
            VStack(alignment: .leading, spacing: 11) {
                VStack(spacing: 8) {
                    glance(readiness, sessions: week.thisWeek, target: target, streak: week.streak, kcal: kcal)
                    if let r = readiness, isNoteOpen(r) { note(r) }
                }
                HStack(spacing: 10) {
                    startButton
                    if !inProgress {
                        RoundIconButton(icon: "forward.fill", label: "Quick start, skipping the check-in", size: 56, word: "Quick") { quickStart() }
                    }
                }
                activities
                focus
                weekStrip
                highlights
                if showMonthly, let r = appState.monthlyReport { review("Monthly report", icon: "calendar", count: r.sum.count, text: r.text) }
                if showReview, let r = appState.weeklyReview { review("Weekly review", icon: "text.magnifyingglass", count: r.count, text: r.text) }
                // sync status lives in Settings; Today only speaks up when it fails
                if let sync = appState.syncInfo, sync.state == "error" {
                    Label("Sync error — \(sync.message ?? "")", systemImage: "exclamationmark.icloud").font(Theme.meta(12.5)).foregroundStyle(Theme.red)
                }
            }
            .padding(.horizontal, 16).padding(.top, 4).padding(.bottom, 24)
        }
        .coachScreen()
        .tabRoot("Today")
        .sheet(item: $quickCardioKind) { kind in
            QuickCardioSheet(kind: kind) { kind, time, dist, rpe, date in
                Task { await appState.logQuickCardio(kind: kind, time: time, dist: dist, rpe: rpe, date: date) }
            }
        }
        .onAppear { appState.maybeSyncOnForeground() }
    }

    // MARK: At a glance

    /// How you are and how the week is going, as pictures. The face opens
    /// the reason behind it.
    private func glance(_ r: Dashboard.Readiness?, sessions: Int, target: Int, streak: Int, kcal: Int) -> some View {
        HStack(spacing: 8) {
            if let r {
                Button { withAnimation(.snappy(duration: 0.25)) { setNote(r, open: !isNoteOpen(r)) } } label: {
                    glanceTile(r.label, "Recovery", "Recovery", color: tone(r.tone)) { Face(mood: mood(r.tone), size: 40) }
                }
                .buttonStyle(.plain)
                .accessibilityHint("Shows why")
            }
            glanceTile("\(sessions)/\(target)", "Sessions this week", "This week", color: sessions >= target ? Theme.green : Theme.text) {
                Ring(fraction: Double(sessions) / Double(max(target, 1)), color: sessions >= target ? Theme.green : Theme.amber, size: 42) {
                    Image(systemName: "dumbbell.fill").font(.system(size: 14, weight: .semibold)).foregroundStyle(sessions >= target ? Theme.green : Theme.amberText)
                }
            }
            glanceTile("\(streak) wk", "Streak", "Streak", color: Theme.text) {
                Image(systemName: "flame.fill").font(.system(size: 28)).foregroundStyle(streak > 0 ? Theme.amber : Theme.dim)
            }
            glanceTile(kcal >= 10000 ? "\(kcal / 1000)k" : "\(kcal)", "Active calories this week", "Calories", color: Theme.text) {
                Image(systemName: "bolt.heart.fill").font(.system(size: 26)).foregroundStyle(kcal > 0 ? Theme.green : Theme.dim)
            }
        }
    }

    private func glanceTile(_ value: String, _ label: String, _ word: String, color: Color, @ViewBuilder _ picture: () -> some View) -> some View {
        VStack(spacing: 3) {
            picture().frame(height: 42).padding(.bottom, 2)
            Text(value).font(Theme.head(17, weight: .bold)).tracking(0.4).foregroundStyle(color).lineLimit(1).minimumScaleFactor(0.7)
            Caption(word)
        }
        .frame(maxWidth: .infinity).padding(.vertical, 9).padding(.horizontal, 4)
        .background(Theme.bgCard)
        .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.border))
        .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(label): \(value)")
    }

    private func mood(_ t: Dashboard.Tone) -> Double {
        switch t {
        case .good: return 1
        case .ok: return 0
        case .low: return -1
        }
    }

    private func tone(_ t: Dashboard.Tone) -> Color {
        switch t {
        case .good: return Theme.green
        case .ok: return Theme.amberText
        case .low: return Theme.red
        }
    }

    // MARK: Start

    private var startButton: some View {
        Button {
            if inProgress {
                appState.screen = .workout
            } else if !Cloud.shared.aiReady && !Workouts.list().contains(where: { !$0.isAddOn }) {
                // nothing to run without the coach yet: offer it
                appState.sheet = .pro
            } else {
                Task {
                    appState.ci = await appState.prepareCheckin()
                    appState.error = ""
                    appState.screen = .checkIn
                }
            }
        } label: {
            Text(inProgress ? "Resume \(appState.todayPlan?.plan.sessionType ?? "")" : (doneToday ? "Plan another session" : "Start workout"))
                .lineLimit(1).minimumScaleFactor(0.7)
        }
        .buttonStyle(BigButtonStyle(icon: "play.fill"))
    }

    /// Straight to a plan, assuming a normal day.
    private func quickStart() {
        Task {
            let checkin = await appState.prepareCheckin()
            appState.ci = checkin
            LocalStore.shared.logEvent(type: "quick_start")
            var c = checkin
            c.notes = "Quick start — assumed a normal day."
            await appState.generateWorkout(c)
        }
    }

    /// Log something you did, in a few taps; + is any past workout.
    private var activities: some View {
        HStack(spacing: 8) {
            ForEach([("run", "figure.run", "Run"), ("cycle", "figure.outdoor.cycle", "Ride"), ("walk", "figure.walk", "Walk"), ("hike", "figure.hiking", "Hike")], id: \.0) { kind, icon, label in
                LaunchTile(icon: icon, label: label, tint: Theme.green) { quickCardioKind = kind }
            }
            LaunchTile(icon: "plus", label: "Log a past workout", word: "Log past") { appState.screen = .addPast }
        }
    }

    // MARK: Today's workout

    @ViewBuilder
    private var focus: some View {
        if let t = appState.todayPlan { planCard(t) }
        else if let w = scheduled.sessions.first { savedCard(w, addOns: scheduled.addOns) }
        else { weekCard }
    }

    private var libraryButton: some View {
        Button { appState.openWorkouts(from: .home) } label: {
            VStack(spacing: 3) {
                Image(systemName: "square.grid.2x2").font(.system(size: 17, weight: .medium)).foregroundStyle(Theme.muted)
                Caption("Library", size: 10.5)
            }
            .frame(width: 46, height: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("My workouts")
    }

    private func planCard(_ t: Session) -> some View {
        let p = t.plan
        let total = t.log.reduce(0) { $0 + $1.count }
        let done = t.log.reduce(0) { $0 + $1.filter(\.done).count }
        return WorkoutCard(name: p.title.isEmpty ? p.sessionType : p.title, session: t,
                           color: t.finished ? Theme.green : Theme.amber) {
            if t.finished {
                // what you really did, not what was planned
                let d = Dashboard.done(t)
                if d.min > 0 { IconStat(icon: "clock", value: Helpers.fmtKg(d.min), label: "Minutes", word: "min") }
                if d.km > 0 { IconStat(icon: "point.bottomleft.forward.to.point.topright.scurvepath", value: Helpers.fmtKg(d.km), label: "Distance", word: "km") }
                if d.kg > 0 { IconStat(icon: Icon.volume, value: "\(Self.kgShort(d.kg)) kg", label: "Lifted", word: "lifted") }
                if d.rpe > 0 { IconStat(icon: Icon.effort, value: "\(d.rpe)", label: "RPE", word: "effort", tint: Face.color(EffortSlider.mood(d.rpe))) }
            } else {
                let load = Dashboard.projectedLoad(p, appState.history)
                if p.estTimeMin > 0 { IconStat(icon: "clock", value: "\(p.estTimeMin)", label: "Minutes", word: "min") }
                if load > 0 { IconStat(icon: Icon.volume, value: "\(Self.kgShort(load)) kg", label: "Target load", word: "load") }
                if let rpe = Dashboard.averageRPE(p) { IconStat(icon: Icon.effort, value: Helpers.fmtKg(rpe), label: "RPE", word: "effort") }
            }
        } corner: {
            libraryButton
        } actions: {
            if t.finished {
                Image(systemName: "checkmark.seal.fill").font(.system(size: 34)).foregroundStyle(Theme.green)
                    .accessibilityElement().accessibilityLabel("Completed").accessibilityAddTraits(.isStaticText)
            } else {
                Ring(fraction: total > 0 ? Double(done) / Double(total) : 0, size: 60, line: 4) {
                    RoundIconButton(icon: "play.fill", label: done > 0 ? "Resume, \(done) of \(total) sets done" : "Open today's workout", size: 48, word: "Open") { appState.screen = .workout }
                }
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { if !t.finished { appState.screen = .workout } }
    }

    private var scheduled: (sessions: [SavedWorkout], addOns: [SavedWorkout]) {
        _ = appState.stateTick
        return Workouts.scheduledFor()
    }

    /// No plan yet, but the library has a workout on today's weekday.
    private func savedCard(_ w: SavedWorkout, addOns: [SavedWorkout]) -> some View {
        WorkoutCard(name: w.name, exercises: w.exercises.map(\.name) + addOns.flatMap { $0.exercises.map(\.name) }, list: w.exercises) {
            WorkoutBadges(w: w)
            ForEach(addOns) { IconStat(icon: "plus.circle", value: $0.name, label: "Plus") }
        } corner: {
            libraryButton
        } actions: {
            RoundIconButton(icon: "play.fill", label: "Start \(w.name)", size: 52, word: "Start") { Task { await appState.startSavedWorkout(w.id) } }
        }
    }

    /// Nothing planned: the muscles you've trained in the last 7 days.
    private var weekCard: some View {
        let names = appState.memo("home-trained|\(Helpers.todayStr())") {
            let from = Helpers.daysAgoStr(6)
            return appState.history.filter { $0.date >= from }.flatMap { s in
                s.plan.exercises.enumerated().filter { (s.log[safe: $0.offset] ?? []).contains(where: \.isLogged) }.map(\.element.name)
            }
        }
        return WorkoutCard(name: "Last 7 days", exercises: names, color: Theme.green) {
            EmptyView()
        } corner: {
            libraryButton
        } actions: { EmptyView() }
    }

    // MARK: This week, day by day

    /// Mon–Sun: green is what you trained, amber what's planned from today
    /// on. A trained day opens its session, a planned one your workouts.
    @ViewBuilder
    private var weekStrip: some View {
        let _ = appState.stateTick
        let saved = Workouts.list()
        if !appState.history.isEmpty || saved.contains(where: { !$0.isAddOn && !$0.days.isEmpty }) {
            let today = Helpers.todayStr()
            let monday = Helpers.noonDate(Stats.mondayOf(today)) ?? Date()
            HStack(alignment: .top, spacing: 2) {
                ForEach(0..<7, id: \.self) { i in
                    let date = Calendar.current.date(byAdding: .day, value: i, to: monday) ?? monday
                    let iso = Helpers.isoDay.string(from: date)
                    weekDay(date, isToday: iso == today, trained: appState.history.filter { $0.date == iso },
                            planned: iso >= today ? Workouts.scheduledFor(iso, saved).sessions : [])
                }
            }
            .padding(6)
            .background(Theme.bgCard)
            .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.border))
            .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
        }
    }

    private func weekDay(_ date: Date, isToday: Bool, trained: [Session], planned: [SavedWorkout]) -> some View {
        let done = !trained.isEmpty
        let names = done ? trained.flatMap(Dashboard.trained) : planned.flatMap { $0.exercises.map(\.name) }
        let color = done ? Theme.green : Theme.amber
        let what = done ? "trained " + trained.map(\.plan.sessionType).joined(separator: ", ")
            : planned.isEmpty ? "nothing planned" : "planned " + planned.map(\.name).joined(separator: ", ")
        return Button {
            if let s = trained.last { appState.detailSession = s; appState.screen = .historyDetail }
            else { appState.openWorkouts(from: .home) }
        } label: {
            VStack(spacing: 6) {
                Text(date.formatted(.dateTime.weekday(.narrow))).capsLabel(isToday ? Theme.amberText : Theme.muted, size: 12)
                Group {
                    if !names.isEmpty, MuscleMap.ofSession(names).main.isEmpty {
                        // a run or a stretch lights no muscles: show the activity
                        Image(systemName: ExercisePicture.figure(names[0], trained.first?.plan.sessionType))
                            .font(.system(size: 24, weight: .medium)).foregroundStyle(color)
                    } else {
                        DayBody(names: names, color: color)
                    }
                }
                .frame(height: 56)
                Caption(done ? (trained.last?.plan.sessionType ?? "") : planned.first?.name ?? (date < Date() || isToday ? "–" : "Rest"),
                        color: done ? Theme.green : planned.isEmpty ? Theme.dim : Theme.amberText, size: 10.5)
            }
            .frame(maxWidth: .infinity).padding(.vertical, 6)
            .background(isToday ? Theme.amberBg : Color.clear)
            .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(names.isEmpty)
        .accessibilityLabel("\(date.formatted(.dateTime.weekday(.wide))): \(what)")
    }

    // MARK: Highlights

    /// The lift that went up most in the last 30 days, and the milestone
    /// closest to done. Each opens its place in Records.
    @ViewBuilder
    private var highlights: some View {
        let best = appState.memo("home-best|\(Helpers.todayStr())") { () -> (lift: Stats.ProgressionEntry, trend: [Double])? in
            guard let p = Stats.progressions(appState.history, days: 30).first else { return nil }
            let points = Stats.exerciseSeries(appState.history).first { $0.name == p.name }?.points ?? []
            return (p, points.suffix(12).map(\.w))
        }
        let next = appState.memo("home-next") { Dashboard.nextBenchmark(appState.history) }
        if !appState.history.isEmpty, best != nil || next != nil {
            HStack(spacing: 8) {
                if let best {
                    let gain = "+\(Helpers.fmtKg(best.lift.to - best.lift.from)) kg"
                    highlight("\(best.lift.name): up \(gain) in 30 days") {
                        appState.openRecord(best.lift.name)
                    } content: {
                        HStack(spacing: 10) {
                            ExercisePicture(name: best.lift.name, size: 46)
                            Sparkline(values: best.trend).frame(height: 40)
                        }
                        HStack(alignment: .firstTextBaseline, spacing: 5) {
                            Text(gain).font(Theme.head(20, weight: .bold)).foregroundStyle(Theme.green).lineLimit(1).fixedSize()
                            Caption("in 30 days")
                        }
                        Text(best.lift.name).font(Theme.meta(12.5)).foregroundStyle(Theme.muted).lineLimit(1)
                    }
                }
                if let next {
                    highlight("Next milestone, \(next.title): \(next.value) of \(next.goal)") { appState.screen = .records } content: {
                        let ring = Ring(fraction: Double(next.value) / Double(max(next.goal, 1)), size: 46) {
                            Image(systemName: next.icon).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.amberText)
                        }
                        let count = Text("\(next.value)/\(next.goal)").font(Theme.head(20, weight: .bold)).foregroundStyle(Theme.amberText)
                        let title = Text(next.title).font(Theme.meta(12.5)).foregroundStyle(Theme.muted).lineLimit(1)
                        if best != nil {
                            HStack(spacing: 10) { ring; Caption("Next medal", size: 13) }
                            count; title
                        } else { // on its own: one line across
                            HStack(spacing: 12) { ring; title; Spacer(minLength: 0); count }
                        }
                    }
                }
            }
        }
    }

    private func highlight(_ spoken: String, action: @escaping () -> Void, @ViewBuilder content: () -> some View) -> some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 4) { content() }
                .padding(12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Theme.bgCard)
                .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.border))
                .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(spoken)
    }

    /// 12400 → "12.4k"
    static func kgShort(_ kg: Int) -> String {
        kg >= 1000 ? String(format: "%.1fk", Double(kg) / 1000).replacingOccurrences(of: ".0k", with: "k") : "\(kg)"
    }

    // MARK: Notes + reviews

    private func isNoteOpen(_ r: Dashboard.Readiness) -> Bool {
        noteOpen ?? (r.tone == .low && noticeDismissed != Helpers.todayStr())
    }

    private func setNote(_ r: Dashboard.Readiness, open: Bool) {
        noteOpen = open
        if !open, r.tone == .low, noticeDismissed != Helpers.todayStr() {
            Cloud.shared.setState("noticeDismissed", .string(Helpers.todayStr()))
            appState.stateTick += 1
        }
    }

    private func note(_ r: Dashboard.Readiness) -> some View {
        HStack(alignment: .top, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                if r.tone == .low { Text("Go easier today").capsLabel(tone(r.tone), size: 12) }
                Text(r.note).font(Theme.body(14)).foregroundStyle(Theme.textBody)
            }
            Spacer(minLength: 0)
            Button { withAnimation(.snappy(duration: 0.25)) { setNote(r, open: false) } } label: {
                Image(systemName: "xmark").font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.muted)
                    .frame(width: 28, height: 28)
            }
            .accessibilityLabel("Dismiss")
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(tone(r.tone).opacity(0.1))
        .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
        .transition(.opacity)
    }

    /// The coach's report, folded to one line until you want to read it.
    private func review(_ title: String, icon: String, count: Int, text: String) -> some View {
        let open = openReviews.contains(title)
        return CoachCard(padding: 12) {
            Button {
                withAnimation(.snappy(duration: 0.25)) { if open { openReviews.remove(title) } else { openReviews.insert(title) } }
            } label: {
                HStack(spacing: 12) {
                    IconWell(icon: icon)
                    Text(title).font(Theme.body(16, weight: .medium)).foregroundStyle(Theme.text).lineLimit(1).minimumScaleFactor(0.7)
                    Spacer(minLength: 4)
                    IconStat(icon: "dumbbell.fill", value: "\(count)", label: "Sessions", word: "sessions")
                    Image(systemName: "chevron.down").font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.dim)
                        .rotationEffect(.degrees(open ? 180 : 0))
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            if open { Text(text).font(Theme.body(14.5)).foregroundStyle(Theme.textBody).textSelection(.enabled) }
        }
    }
}

extension String: @retroactive Identifiable {
    public var id: String { self }
}

#Preview {
    HomeView().environment(AppState())
}
