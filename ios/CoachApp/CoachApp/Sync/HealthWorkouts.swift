import Foundation
import HealthKit
import Observation

/// Workouts between Apple Health and COACH, both ways, plus the daily
/// numbers from before COACH was connected (decided 2026-12-26: all of
/// Health's history, everything counts, old COACH workouts included).
///
///  Health → COACH: a workout recorded elsewhere (Apple Watch, Strava…)
///  becomes a session named by its start time, so it can only ever arrive
///  once, and one deleted in COACH stays deleted. One that is really a
///  session you logged in COACH isn't added: its measured energy and heart
///  rate go onto that session instead.
///
///  COACH → Health: finished sessions with a known length that Health
///  doesn't already have. No energy is written: COACH only estimates it,
///  and an estimate would count toward the Move ring.
///
/// The decisions are in `WorkoutMatch` (no HealthKit, unit-tested).
@MainActor
@Observable
final class HealthWorkouts {
    static let shared = HealthWorkouts()

    /// Totals, not what the last run added: a second sync adds nothing.
    struct Result: Codable, Equatable {
        var imported = 0, exported = 0, days = 0
        /// workouts beyond `maxImport`, not added
        var leftOut: Int? = nil
        /// iOS 27: Health was opened to COACH only from this day on
        var from: String? = nil
    }

    private(set) var busy = false
    /// What the last full sync did, for Settings.
    private(set) var last: Result? = Defaults.codable(Result.self, "health-full-result")

    @ObservationIgnored private let store = HKHealthStore()

    /// Turned on for this account on this iPhone (one Health, one account).
    var isOn: Bool {
        get { _ = busy; return Cloud.shared.account != nil && Defaults.string("health-workouts-account") == Cloud.shared.account?.accountId }
        set {
            // another account starts from nothing
            if newValue, Defaults.string("health-workouts-account") != Cloud.shared.account?.accountId {
                last = nil
                Defaults.set(nil, for: "health-full-result")
            }
            Defaults.set(newValue ? Cloud.shared.account?.accountId : nil, for: "health-workouts-account")
        }
    }

    static let readTypes: Set<HKObjectType> = [
        HKObjectType.workoutType(), HKQuantityType(.heartRate), HKQuantityType(.activeEnergyBurned),
        HKQuantityType(.distanceWalkingRunning), HKQuantityType(.distanceCycling), HKQuantityType(.distanceSwimming),
    ]

    /// More than this and the newest are kept: every session is loaded
    /// whenever the app opens.
    static let maxImport = 1500

    // MARK: - Sync

    /// Everything Health has: the daily numbers, then all workouts.
    @discardableResult
    func syncAll() async -> Result {
        guard isOn, HealthKitSync.isAvailable, !busy else { return last ?? Result() }
        busy = true
        defer { busy = false }
        let account = Cloud.shared.account?.accountId
        let rows = await HealthKitSync.shared.readHistory()
        guard Cloud.shared.account?.accountId == account else { return Result() } // signed out meanwhile
        var r = Result()
        r.days = storeHistory(rows)
        let limit = await readableFrom()
        r.from = limit.map { Helpers.isoDay.string(from: $0) }
        let w = await syncWorkouts(since: limit)
        r.imported = w.imported
        r.exported = w.exported
        r.leftOut = w.leftOut > 0 ? w.leftOut : nil
        last = r
        Defaults.setCodable(r, for: "health-full-result")
        LocalStore.shared.logEvent(type: "health_full_sync", data: [
            "days": .number(Double(r.days)), "imported": .number(Double(r.imported)), "exported": .number(Double(r.exported)),
        ])
        return r
    }

    /// Each time the app opens: the last 30 days (or everything, if the
    /// first full sync never finished).
    func sync() async {
        guard isOn, HealthKitSync.isAvailable, !busy else { return }
        if last == nil { await syncAll(); return }
        busy = true
        defer { busy = false }
        let month = Calendar.current.date(byAdding: .day, value: -30, to: Date()) ?? Date()
        let w = await syncWorkouts(since: max(month, await readableFrom() ?? month))
        guard var r = last, w.imported > 0 || w.new > 0 else { return }
        r.imported = w.imported
        r.exported += w.new
        guard r != last else { return }
        last = r
        Defaults.setCodable(r, for: "health-full-result")
    }

    /// iOS 27 asks "past 30 days" or "all recorded data". Older workouts
    /// are then invisible, so COACH's old ones can't be compared with them
    /// and aren't added.
    private func readableFrom() async -> Date? {
        guard #available(iOS 27.0, *) else { return nil }
        let type = HKObjectType.workoutType()
        return await withCheckedContinuation { cont in
            store.getEarliestAuthorizedSampleDate(for: [type]) { dates, _ in cont.resume(returning: dates?[type]) }
        }
    }

    private func syncWorkouts(since: Date?) async -> (imported: Int, exported: Int, leftOut: Int, new: Int) {
        let account = Cloud.shared.account?.accountId
        // nil = Health couldn't be read: change nothing
        guard let found = await workouts(since: since), Cloud.shared.account?.accountId == account else { return (0, 0, 0, 0) }
        let list = found.map(\.item)
        let backup = LocalStore.shared.backup
        let deleted = Set(backup.deletedIds.map(\.id))
        let current: Session? = {
            guard case .object? = Cloud.shared.stateValue("today"), let v = Cloud.shared.stateValue("today"),
                  let d = try? JSONEncoder().encode(v) else { return nil }
            return try? JSONDecoder().decode(Session.self, from: d)
        }()

        let p = WorkoutMatch.plan(list, sessions: backup.sessions, inProgress: current?.finished == false ? current : nil,
                                  deleted: deleted, since: since, maxImport: Self.maxImport)
        LocalStore.shared.add(sessions: p.add)
        for s in p.enrich { LocalStore.shared.upsert(session: s) }
        for id in p.dropImported { LocalStore.shared.hardDelete(sessionId: id) }
        if !p.add.isEmpty || !p.enrich.isEmpty || !p.dropImported.isEmpty { Cloud.shared.onChange?("sessions") }

        let inCoach = LocalStore.shared.backup.sessions.filter(\.isFromHealth).count
        guard store.authorizationStatus(for: .workoutType()) == .sharingAuthorized else { return (inCoach, p.known, p.leftOut, 0) }
        let extra = found.filter { p.removeFromHealth.contains($0.item.uuid) }.map(\.workout)
        if !extra.isEmpty { try? await store.delete(extra) }
        var exported = 0
        for e in p.export where Cloud.shared.account?.accountId == account {
            if await save(e) { exported += 1 }
        }
        return (inCoach, p.known + exported, p.leftOut, exported)
    }

    /// Deleted in COACH: take back the copies COACH put in Health.
    func removeCopies(of sessionIds: [String]) async {
        guard !sessionIds.isEmpty, isOn, HealthKitSync.isAvailable, store.authorizationStatus(for: .workoutType()) == .sharingAuthorized else { return }
        let ours = NSCompoundPredicate(andPredicateWithSubpredicates: [
            HKQuery.predicateForObjects(from: .default()),
            HKQuery.predicateForObjects(withMetadataKey: HKMetadataKeyExternalUUID, allowedValues: sessionIds),
        ])
        _ = try? await store.deleteObjects(of: .workoutType(), predicate: ours)
    }

    // MARK: - Daily numbers

    /// The last year as day rows (what Progress can show); older years as
    /// one compact document each, so opening the app doesn't have to load
    /// thousands of them. Returns how many days were read.
    private func storeHistory(_ rows: [HealthRow]) -> Int {
        let split = Helpers.daysAgoStr(365)
        LocalStore.shared.fillHealth(rows.filter { $0.date >= split && $0.date < Helpers.todayStr() })
        for (year, text) in Self.archives(rows.filter { $0.date < split }) {
            let key = "healthArchive-\(year)"
            if case .string(text)? = Cloud.shared.stateValue(key) { continue }
            Cloud.shared.setState(key, .string(text), notify: false)
        }
        return rows.count
    }

    /// year → its days as JSON text.
    static func archives(_ rows: [HealthRow]) -> [String: String] {
        let e = JSONEncoder()
        e.outputFormatting = .sortedKeys
        return Dictionary(grouping: rows) { String($0.date.prefix(4)) }.compactMapValues { days in
            (try? e.encode(days.sorted { $0.date < $1.date })).flatMap { String(data: $0, encoding: .utf8) }
        }
    }

    // MARK: - HealthKit

    private func workouts(since: Date?) async -> [(workout: HKWorkout, item: WorkoutMatch.Item)]? {
        let pred = since.map { HKQuery.predicateForSamples(withStart: $0, end: nil, options: []) }
        let list: [HKWorkout]? = await withCheckedContinuation { cont in
            store.execute(HKSampleQuery(sampleType: .workoutType(), predicate: pred, limit: HKObjectQueryNoLimit,
                                        sortDescriptors: [NSSortDescriptor(key: HKSampleSortIdentifierStartDate, ascending: true)]) { _, s, _ in
                cont.resume(returning: s as? [HKWorkout])
            })
        }
        return list?.map { ($0, Self.item($0)) }
    }

    private static func item(_ w: HKWorkout) -> WorkoutMatch.Item {
        func sum(_ id: HKQuantityTypeIdentifier, _ u: HKUnit) -> Double? { w.statistics(for: HKQuantityType(id))?.sumQuantity()?.doubleValue(for: u) }
        let km = [HKQuantityTypeIdentifier.distanceWalkingRunning, .distanceCycling, .distanceSwimming]
            .compactMap { sum($0, .meterUnit(with: .kilo)) }.max()
        let kind = WorkoutMatch.kind(w.workoutActivityType)
        let bundle = w.sourceRevision.source.bundleIdentifier
        var ours = bundle.hasPrefix("com.expdeath.CoachApp")
        #if DEBUG
        if w.metadata?["coach-debug-outside"] != nil { ours = false }
        #endif
        return .init(uuid: w.uuid, start: w.startDate, end: w.endDate, minutes: w.duration / 60, type: kind.type, name: kind.name, km: km,
                     kcal: sum(.activeEnergyBurned, .kilocalorie()),
                     heartRate: w.statistics(for: HKQuantityType(.heartRate))?.averageQuantity()?.doubleValue(for: .count().unitDivided(by: .minute())),
                     source: w.sourceRevision.source.name, fromApple: bundle.hasPrefix("com.apple."), fromCoach: ours,
                     sessionId: ours ? w.metadata?[HKMetadataKeyExternalUUID] as? String : nil)
    }

    private func save(_ e: WorkoutMatch.Export) async -> Bool {
        let c = HKWorkoutConfiguration()
        c.activityType = workoutActivityType(e.type)
        let b = HKWorkoutBuilder(healthStore: store, configuration: c, device: nil)
        do {
            try await b.beginCollection(at: e.start)
            try await b.addMetadata([
                HKMetadataKeyExternalUUID: e.sessionId,
                // Health itself refuses a second copy with the same identifier
                HKMetadataKeySyncIdentifier: "coach-\(e.sessionId)", HKMetadataKeySyncVersion: 1,
                HKMetadataKeyWorkoutBrandName: "COACH · \(e.type)",
                HKMetadataKeyWasUserEntered: true,
            ])
            try await b.endCollection(at: e.end)
            return try await b.finishWorkout() != nil
        } catch {
            b.discardWorkout()
            return false
        }
    }

    #if DEBUG
    /// `COACH_DEBUG_HEALTH=1` (simulator): puts workouts "from another app"
    /// into Health, one of them the same as a session logged in COACH.
    static var debugSeeding: Bool { ProcessInfo.processInfo.environment["COACH_DEBUG_HEALTH"] == "1" }

    func debugSeed() async {
        func add(_ t: HKWorkoutActivityType, _ start: Date, _ min: Double) async {
            let c = HKWorkoutConfiguration(); c.activityType = t
            let b = HKWorkoutBuilder(healthStore: store, configuration: c, device: nil)
            try? await b.beginCollection(at: start)
            try? await b.addMetadata(["coach-debug-outside": "1", HKMetadataKeySyncIdentifier: "debug-\(t.rawValue)-\(Helpers.isoDay.string(from: start))", HKMetadataKeySyncVersion: 1])
            try? await b.endCollection(at: start.addingTimeInterval(min * 60))
            _ = try? await b.finishWorkout()
        }
        func day(_ back: Int, _ hour: Double) -> Date { (Helpers.noonDate(Helpers.daysAgoStr(back)) ?? Date()).addingTimeInterval((hour - 12) * 3600) }
        await add(.running, day(2, 7), 31)
        await add(.traditionalStrengthTraining, day(4, 18), 52)
        await add(.swimming, day(400, 9), 40)
        func meta(_ id: String) -> [String: Any] { [HKMetadataKeySyncIdentifier: "debug-\(id)", HKMetadataKeySyncVersion: 1] }
        try? await store.save([
            HKQuantitySample(type: HKQuantityType(.stepCount), quantity: HKQuantity(unit: .count(), doubleValue: 8000), start: day(2, 9), end: day(2, 10), metadata: meta("steps2")),
            HKQuantitySample(type: HKQuantityType(.stepCount), quantity: HKQuantity(unit: .count(), doubleValue: 6000), start: day(500, 9), end: day(500, 10), metadata: meta("steps500")),
            HKCategorySample(type: HKCategoryType(.sleepAnalysis), value: HKCategoryValueSleepAnalysis.asleepCore.rawValue, start: day(3, -1), end: day(3, 6), metadata: meta("sleep3")),
        ])
    }
    #endif
}

/// Which workouts are the same one, and what to do about the rest.
nonisolated enum WorkoutMatch {
    struct Item: Equatable {
        var uuid = UUID()
        var start: Date, end: Date
        var minutes: Double
        var type: String, name: String
        var km: Double? = nil, kcal: Double? = nil, heartRate: Double? = nil
        var source = ""
        var fromApple = false
        /// saved by COACH itself (iPhone or Watch app)
        var fromCoach = false
        /// the session the iPhone app saved it for
        var sessionId: String? = nil
    }

    struct Export: Equatable { var sessionId: String; var type: String; var start: Date; var end: Date }

    struct Outcome {
        var add: [Session] = []
        var enrich: [Session] = []
        /// imported earlier, then logged by hand as well: the hand-made one stays
        var dropImported: [String] = []
        var removeFromHealth: Set<UUID> = []
        var export: [Export] = []
        var leftOut = 0
        /// COACH sessions that are in Health already
        var known = 0
    }

    static func plan(_ items: [Item], sessions: [Session], inProgress: Session?, deleted: Set<String>, since: Date?,
                     maxImport: Int, now: Date = Date()) -> Outcome {
        var out = Outcome()
        let own = sessions.filter { !$0.isFromHealth && $0.id != inProgress?.id } + [inProgress].compactMap { $0 }
        let ownByDay = Dictionary(grouping: own) { $0.date }
        let ids = Set(sessions.map(\.id))
        let importedIds = Set(sessions.filter(\.isFromHealth).map(\.id))
        /// sessions near a workout (either may cross midnight)
        func near(_ i: Item) -> [Session] {
            Set([i.start.addingTimeInterval(-86400), i.start, i.end].map { Helpers.isoDay.string(from: $0) }).sorted().flatMap { ownByDay[$0] ?? [] }
        }

        // ── in: workouts COACH didn't record ──
        let outside = items.filter { $0.sessionId == nil } // the Watch app's own file stands for its session, too
        // imported on the person's other phone, or here before its app moved the start
        let here = Set(outside.map(sessionId))
        let elsewhere = Dictionary(grouping: sessions.filter { $0.isFromHealth && !here.contains($0.id) }) { $0.date }
        func importedElsewhere(_ i: Item) -> Bool {
            Set([i.start.addingTimeInterval(-86400), i.start, i.end].map { Helpers.isoDay.string(from: $0) }).contains { day in
                (elsewhere[day] ?? []).contains { s in
                    let start = Date(timeIntervalSince1970: s.startedAt / 1000)
                    return overlap(start, start.addingTimeInterval(Double(s.durationMin ?? 0) * 60), i.start, i.end) >= 0.5
                }
            }
        }
        var settled: [String: [Item]] = [:] // by start day: already matched or taken
        var settledIds = Set<String>()
        var taken: [Item] = []
        var matched = Set<String>() // sessions Health has a real recording of
        var enriched: [String: Session] = [:]
        func settle(_ i: Item) {
            settled[Helpers.isoDay.string(from: i.start), default: []].append(i)
            settledIds.insert(sessionId(i))
        }
        for i in outside.sorted(by: { ($0.fromApple || $0.fromCoach ? 0 : 1, $0.start) < ($1.fromApple || $1.fromCoach ? 0 : 1, $1.start) }) {
            let id = sessionId(i)
            // the same outing recorded by two apps: Apple's copy came first
            let days = Set([-86400.0, 0, 86400].map { Helpers.isoDay.string(from: i.start.addingTimeInterval($0)) })
            if days.contains(where: { (settled[$0] ?? []).contains { overlap($0.start, $0.end, i.start, i.end) >= 0.5 } }) {
                if importedIds.contains(id), !settledIds.contains(id) { out.dropImported.append(id) }
                continue
            }
            // (a session known only by its day stands for one workout, not for every walk that day)
            if let s = near(i).first(where: { same(i, $0, now: now) && (isTimed($0) || !matched.contains($0.id)) }) {
                if s.finished, s.kcal == nil, let k = i.kcal, k >= 1 {
                    var e = enriched[s.id] ?? s
                    // one training recorded in two pieces adds up
                    e.kcal = (e.kcal ?? 0) + Int(k.rounded())
                    e.avgHr = e.avgHr ?? i.heartRate.map { Int($0.rounded()) }
                    enriched[s.id] = e
                }
                matched.insert(s.id)
                settle(i)
                if importedIds.contains(id) { out.dropImported.append(id) }
                continue
            }
            // COACH's own file without its session (deleted, or not synced yet) · a moment's accidental recording
            if i.fromCoach || i.minutes < 5 || importedElsewhere(i) { continue }
            settle(i)
            taken.append(i)
        }
        let newest = taken.sorted { $0.start < $1.start }.suffix(maxImport)
        out.leftOut = taken.count - newest.count
        out.add = newest.filter { !ids.contains(sessionId($0)) && !deleted.contains(sessionId($0)) }.map(session)
        out.enrich = enriched.values.sorted { $0.id < $1.id }

        // ── out: sessions Health doesn't have ──
        var inHealth = Set<String>()
        for i in items {
            guard let sid = i.sessionId else { continue }
            if inHealth.contains(sid) || deleted.contains(sid) || matched.contains(sid) {
                out.removeFromHealth.insert(i.uuid) // deleted in COACH, or the real recording arrived after ours
            } else {
                inHealth.insert(sid)
            }
        }
        out.known = inHealth.union(matched).count
        for s in own where s.finished && !inHealth.contains(s.id) && !matched.contains(s.id) && !deleted.contains(s.id) {
            guard let t = times(s, now: now), t.end <= now else { continue }
            // older than what was read: can't tell whether Health has it
            if let since, t.start < since.addingTimeInterval(86400) { continue }
            // a Watch's own recording can take a while to reach the iPhone
            if isTimed(s), now.timeIntervalSince(t.end) < 15 * 60 { continue }
            out.export.append(Export(sessionId: s.id, type: s.plan.sessionType, start: t.start, end: t.end))
        }
        return out
    }

    /// `startedAt` is when it began — not when it was typed in afterwards
    /// (quick cardio and past workouts).
    static func isTimed(_ s: Session) -> Bool {
        s.startedAt > 0 && s.backfilled != true && !(s.checkin == nil && family(s.plan.sessionType) != "strength" && s.plan.exercises.count == 1)
            && Helpers.isoDay.string(from: Date(timeIntervalSince1970: s.startedAt / 1000)) == s.date
    }

    static func same(_ i: Item, _ s: Session, now: Date = Date()) -> Bool {
        if isTimed(s) {
            let start = Date(timeIntervalSince1970: s.startedAt / 1000)
            let end = s.finished ? start.addingTimeInterval(Double(s.durationMin ?? 60) * 60) : max(now, start.addingTimeInterval(60))
            return overlap(i.start, i.end, start, end) >= 0.5
        }
        // only the day is known: the same kind of training, about as long
        guard Helpers.isoDay.string(from: i.start) == s.date, alike(family(i.type), family(s)) else { return false }
        guard let m = s.durationMin else { return true }
        return abs(Double(m) - i.minutes) <= max(10, i.minutes * 0.25)
    }

    /// Shared time as a part of the shorter one.
    static func overlap(_ a0: Date, _ a1: Date, _ b0: Date, _ b1: Date) -> Double {
        let shared = min(a1, b1).timeIntervalSince(max(a0, b0))
        let shorter = min(a1.timeIntervalSince(a0), b1.timeIntervalSince(b0))
        return shared <= 0 || shorter <= 0 ? 0 : shared / shorter
    }

    /// "Cardio" may be any kind of cardio.
    static func alike(_ a: String, _ b: String) -> Bool {
        let cardio: Set = ["run", "cycle", "walk", "hike", "cardio"]
        return a == b || (cardio.isSuperset(of: [a, b]) && (a == "cardio" || b == "cardio"))
    }

    /// A session typed as just "Cardio" often says which in its name.
    static func family(_ s: Session) -> String {
        let f = family(s.plan.sessionType)
        guard f == "cardio" else { return f }
        let name = (s.plan.exercises.map(\.name) + [s.plan.title]).joined(separator: " ").lowercased()
        for (word, kind) in [("walk", "walk"), ("run", "run"), ("jog", "run"), ("cycl", "cycle"), ("bike", "cycle"), ("hik", "hike")] where name.contains(word) { return kind }
        return f
    }

    static func family(_ type: String) -> String {
        switch type.lowercased() {
        case "run", "cycle", "walk", "hike", "cardio": return type.lowercased()
        case "stretch & mobility", "active recovery": return "stretch"
        default: return "strength"
        }
    }

    /// When it happened, for Health. No known length → nil (not guessed).
    static func times(_ s: Session, now: Date = Date()) -> (start: Date, end: Date)? {
        guard s.plan.sessionType != "Rest Day", !s.plan.sessionType.isEmpty, let m = s.durationMin, m > 0 else { return nil }
        let length = Double(m) * 60
        let at = Date(timeIntervalSince1970: s.startedAt / 1000)
        if isTimed(s) { return (at, at.addingTimeInterval(length)) }
        // logged the same day, right after: it ended then
        if s.startedAt > 0, Helpers.isoDay.string(from: at) == s.date { return (at.addingTimeInterval(-length), at) }
        // only the day is known: noon
        guard let noon = Helpers.noonDate(s.date) else { return nil }
        return noon.addingTimeInterval(length) <= now ? (noon, noon.addingTimeInterval(length)) : (now.addingTimeInterval(-length), now)
    }

    static func sessionId(_ i: Item) -> String {
        "\(Helpers.isoDay.string(from: i.start))#\(Int64((i.start.timeIntervalSince1970 * 1000).rounded()))"
    }

    static func session(_ i: Item) -> Session {
        let min = max(Int(i.minutes.rounded()), 1)
        let dist = i.km.flatMap { $0 >= 0.05 ? Helpers.fmtKg(($0 * 100).rounded() / 100) : nil } ?? ""
        var plan = Plan(sessionType: i.type, title: dist.isEmpty ? i.name : "\(dist)km \(i.type.lowercased())",
                        reasoning: "Recorded by \(i.source.isEmpty ? "another app" : i.source), from Apple Health.",
                        exercises: [Plan.Exercise(name: i.name, sets: 1)], estTimeMin: min)
        plan.recoveryScore = nil
        var s = Session(id: sessionId(i), date: Helpers.isoDay.string(from: i.start), startedAt: (i.start.timeIntervalSince1970 * 1000).rounded(),
                        checkin: nil, plan: plan, log: [[SetLog(done: true, time: String(min), dist: dist)]], finished: true, durationMin: min)
        s.origin = Session.fromHealth
        s.originName = i.source
        s.kcal = i.kcal.flatMap { $0 >= 1 ? Int($0.rounded()) : nil }
        s.avgHr = i.heartRate.map { Int($0.rounded()) }
        return s
    }

    /// COACH's session type, and a name both apps recognise as cardio
    /// where it is (Stats.isCardio reads the name).
    static func kind(_ t: HKWorkoutActivityType) -> (type: String, name: String) {
        switch t {
        case .running: return ("Run", "Running")
        case .cycling: return ("Cycle", "Cycling")
        case .walking: return ("Walk", "Walking (cardio)")
        case .hiking: return ("Hike", "Hike")
        case .traditionalStrengthTraining, .functionalStrengthTraining: return ("Strength", "Strength training")
        case .coreTraining: return ("Core", "Core training")
        case .yoga: return ("Stretch & Mobility", "Yoga")
        case .pilates: return ("Stretch & Mobility", "Pilates")
        case .flexibility, .cooldown, .preparationAndRecovery, .mindAndBody, .taiChi: return ("Stretch & Mobility", "Stretching")
        case .swimming: return ("Cardio", "Swimming")
        case .elliptical: return ("Cardio", "Elliptical")
        case .rowing: return ("Cardio", "Rowing (cardio)")
        case .stairClimbing, .stairs, .stepTraining: return ("Cardio", "Stairs (cardio)")
        case .jumpRope: return ("Cardio", "Jump rope")
        case .highIntensityIntervalTraining: return ("Cardio", "HIIT (cardio)")
        case .crossTraining: return ("Cardio", "Cross training (cardio)")
        case .cardioDance, .socialDance: return ("Cardio", "Dance (cardio)")
        case .boxing, .kickboxing, .martialArts: return ("Cardio", "Martial arts (cardio)")
        case .tennis, .badminton, .squash, .tableTennis, .pickleball, .racquetball: return ("Cardio", "Racket sport (cardio)")
        case .soccer: return ("Cardio", "Football (cardio)")
        case .basketball: return ("Cardio", "Basketball (cardio)")
        case .cricket: return ("Cardio", "Cricket (cardio)")
        default: return ("Cardio", "Other cardio")
        }
    }
}
