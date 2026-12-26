import XCTest
@testable import CoachApp

/// Which Apple Health workouts become sessions, which are the same as one
/// already logged, and what COACH saves back.
@MainActor
final class HealthWorkoutsTests: XCTestCase {
    private let now = Helpers.isoDay.date(from: "2026-12-20")!.addingTimeInterval(20 * 3600)
    private func at(_ day: String, _ h: Double) -> Date { Helpers.isoDay.date(from: day)!.addingTimeInterval(h * 3600) }
    private func item(_ day: String, _ h: Double, _ min: Double, _ type: String = "Run", kcal: Double? = nil, apple: Bool = true, coach: Bool = false, id: String? = nil) -> WorkoutMatch.Item {
        .init(start: at(day, h), end: at(day, h).addingTimeInterval(min * 60), minutes: min, type: type, name: type == "Run" ? "Running" : "Strength training",
              kcal: kcal, heartRate: 121.4, source: apple ? "Apple Watch" : "Strava", fromApple: apple, fromCoach: coach, sessionId: id)
    }
    private func lifted(_ day: String, _ h: Double, min: Int? = 60, finished: Bool = true) -> Session {
        let ms = at(day, h).timeIntervalSince1970 * 1000
        return Session(id: "\(day)#\(Int(ms))", date: day, startedAt: ms, checkin: Checkin(), plan: Plan(sessionType: "Push", exercises: [.init(name: "Bench Press")]),
                       log: [[SetLog(weight: "60", reps: "8", done: true)]], finished: finished, durationMin: min)
    }
    private func plan(_ i: [WorkoutMatch.Item], _ s: [Session], inProgress: Session? = nil, deleted: Set<String> = [], since: Date? = nil) -> WorkoutMatch.Outcome {
        WorkoutMatch.plan(i, sessions: s, inProgress: inProgress, deleted: deleted, since: since, maxImport: 1500, now: now)
    }

    func testAnOutsideWorkoutArrivesOnce() {
        let run = item("2026-12-18", 7, 31, kcal: 320.4)
        let first = plan([run], [])
        XCTAssertEqual(first.add.count, 1)
        let s = first.add[0]
        XCTAssertEqual(s.plan.sessionType, "Run"); XCTAssertEqual(s.durationMin, 31); XCTAssertEqual(s.kcal, 320); XCTAssertEqual(s.avgHr, 121)
        XCTAssertTrue(s.isFromHealth); XCTAssertNil(s.fin, "nobody rated it")
        XCTAssertTrue(first.export.isEmpty, "never sent back to where it came from")
        XCTAssertTrue(plan([run], [s]).add.isEmpty, "already here")
        XCTAssertTrue(plan([run], [], deleted: [s.id]).add.isEmpty, "deleted in COACH stays deleted")
        XCTAssertTrue(plan([run], [s]).export.isEmpty)
    }

    func testTheWatchRecordingOfACoachWorkoutIsNotASecondOne() {
        let push = lifted("2026-12-18", 18)
        let p = plan([item("2026-12-18", 18.1, 55, "Strength", kcal: 410)], [push])
        XCTAssertTrue(p.add.isEmpty); XCTAssertTrue(p.export.isEmpty, "Health has it")
        XCTAssertEqual(p.enrich.map(\.kcal), [410]); XCTAssertEqual(p.enrich.first?.id, push.id)
        XCTAssertEqual(p.enrich.first?.log, push.log)
        // stopped and restarted: two pieces of one session
        let two = plan([item("2026-12-18", 18, 25, "Strength", kcal: 200), item("2026-12-18", 18.5, 25, "Strength", kcal: 180)], [push])
        XCTAssertTrue(two.add.isEmpty); XCTAssertEqual(two.enrich.map(\.kcal), [380])
        // another workout that day is its own
        XCTAssertEqual(plan([item("2026-12-18", 7, 30)], [push]).add.count, 1)
    }

    func testAWorkoutStillGoingInCoachIsNotImported() {
        let going = lifted("2026-12-20", 19, min: nil, finished: false)
        let p = plan([item("2026-12-20", 19, 50, "Strength")], [], inProgress: going)
        XCTAssertTrue(p.add.isEmpty); XCTAssertTrue(p.export.isEmpty)
    }

    func testTypedInRunMatchesByDayAndLength() {
        var typed = Session(id: "2026-12-18#1", date: "2026-12-18", startedAt: at("2026-12-18", 21).timeIntervalSince1970 * 1000, checkin: nil,
                            plan: Plan(sessionType: "Run", exercises: [.init(name: "Running")]), log: [[SetLog(done: true, time: "30")]], finished: true, durationMin: 30)
        let run = item("2026-12-18", 7, 32)
        XCTAssertTrue(plan([run], [typed]).add.isEmpty)
        // imported first, typed in later: the typed one stays
        let imported = plan([run], []).add[0]
        XCTAssertEqual(plan([run], [imported, typed]).dropImported, [imported.id])
        typed.durationMin = 90
        XCTAssertEqual(plan([run], [typed]).add.count, 1, "a much longer run is another run")
    }

    func testATypedCardioStandsForOneWorkoutNotAll() {
        let typed = Session(id: "2026-12-18#1", date: "2026-12-18", startedAt: 0, checkin: nil,
                            plan: Plan(sessionType: "Cardio", title: "Outdoor walk", exercises: [.init(name: "Outdoor Walk")]), log: [], finished: true, durationMin: 30)
        XCTAssertEqual(plan([item("2026-12-18", 7, 30, "Walk"), item("2026-12-18", 17, 31, "Walk")], [typed]).add.count, 1)
        XCTAssertEqual(plan([item("2026-12-18", 7, 30)], [typed]).add.count, 1, "a run isn't that walk")
        // Strava's copy of the matched walk isn't a new one either
        XCTAssertTrue(plan([item("2026-12-18", 7, 30, "Walk"), item("2026-12-18", 7.01, 30, "Walk", apple: false)], [typed]).add.isEmpty)
    }

    func testTwoRecordingsOfOneTrainingDontDoubleTheEnergy() {
        let p = plan([item("2026-12-18", 18, 55, "Strength", kcal: 400), item("2026-12-18", 18, 54, "Strength", kcal: 390, apple: false)], [lifted("2026-12-18", 18)])
        XCTAssertEqual(p.enrich.map(\.kcal), [400])
    }

    func testOnlyTheNewestWhenThereAreTooMany() {
        let items = (1...9).map { item("2026-12-0\($0)", 7, 30) }
        let p = WorkoutMatch.plan(items, sessions: [], inProgress: nil, deleted: [], since: nil, maxImport: 4, now: now)
        XCTAssertEqual(p.add.map(\.date), ["2026-12-06", "2026-12-07", "2026-12-08", "2026-12-09"]); XCTAssertEqual(p.leftOut, 5)
        let again = WorkoutMatch.plan(items, sessions: p.add, inProgress: nil, deleted: [], since: nil, maxImport: 4, now: now)
        XCTAssertTrue(again.add.isEmpty, "a second sync doesn't add the older ones after all")
    }

    func testTwoAppsRecordingTheSameRunCountOnce() {
        let p = plan([item("2026-12-18", 7, 30, apple: false), item("2026-12-18", 7.02, 31)], [])
        XCTAssertEqual(p.add.count, 1); XCTAssertEqual(p.add[0].originName, "Apple Watch")
        XCTAssertTrue(plan([item("2026-12-18", 7, 2)], []).add.isEmpty, "two minutes isn't a workout")
    }

    /// An iPhone and an Android phone on one account: the run Health Connect
    /// brought in is the one Apple Health has, a few seconds apart.
    func testAWorkoutTheOtherPhoneImportedIsNotASecondOne() {
        let there = plan([item("2026-12-18", 7, 31)], []).add[0]
        let here = item("2026-12-18", 7.004, 31)
        XCTAssertTrue(plan([here], [there]).add.isEmpty)
        XCTAssertTrue(plan([here], [there]).dropImported.isEmpty, "and it stays")
        XCTAssertEqual(plan([item("2026-12-18", 19, 31)], [there]).add.count, 1, "a run that evening is another one")
    }

    func testCoachWorkoutsGoToHealthOnce() {
        let push = lifted("2026-12-18", 18)
        let p = plan([], [push])
        XCTAssertEqual(p.export, [.init(sessionId: push.id, type: "Push", start: at("2026-12-18", 18), end: at("2026-12-18", 19))])
        let copy = item("2026-12-18", 18, 60, "Strength", coach: true, id: push.id)
        let again = plan([copy], [push])
        XCTAssertTrue(again.export.isEmpty); XCTAssertEqual(again.known, 1); XCTAssertTrue(again.add.isEmpty); XCTAssertTrue(again.removeFromHealth.isEmpty)
        XCTAssertEqual(plan([copy], [], deleted: [push.id]).removeFromHealth, [copy.uuid], "deleted in COACH")
        XCTAssertTrue(plan([copy], []).removeFromHealth.isEmpty, "not loaded here isn't the same as deleted")
        // the Watch's recording arrives after ours: ours goes
        let watch = item("2026-12-18", 18, 58, "Strength")
        XCTAssertEqual(plan([copy, watch], [push]).removeFromHealth, [copy.uuid])
    }

    func testNothingIsGuessedForHealth() {
        XCTAssertTrue(plan([], [lifted("2026-12-18", 18, min: nil)]).export.isEmpty, "unknown length")
        XCTAssertTrue(plan([], [lifted("2026-12-20", 18.9)]).export.isEmpty, "just finished: the Watch's copy may be on its way")
        XCTAssertTrue(plan([], [lifted("2026-10-01", 18)], since: at("2026-11-20", 0)).export.isEmpty, "older than what was read")
        XCTAssertEqual(plan([], [lifted("2026-10-01", 18)]).export.count, 1)
    }

    func testCardioNamesAreRecognised() {
        for t in [.running, .cycling, .walking, .hiking, .swimming, .elliptical, .rowing, .stairs, .jumpRope, .tennis, .other, .highIntensityIntervalTraining] as [HKType] {
            XCTAssertTrue(Stats.isCardio(WorkoutMatch.kind(t).name), "\(WorkoutMatch.kind(t).name)")
        }
        XCTAssertFalse(Stats.isCardio(WorkoutMatch.kind(.traditionalStrengthTraining).name))
    }

    func testSessionSurvivesTheRoundTripAndMeasuredEnergyWins() throws {
        let s = plan([item("2026-12-18", 7, 31, kcal: 320)], []).add[0]
        let back = try JSONDecoder().decode(Session.self, from: JSONEncoder().encode(s))
        XCTAssertTrue(back.isFromHealth); XCTAssertEqual(back.kcal, 320); XCTAssertEqual(back.originName, "Apple Watch")
        XCTAssertEqual(Calories.estimate(back), 320)
        XCTAssertEqual(Stats.weekStats([s]).thisWeek, Stats.weekStats([lifted("2026-12-18", 7)]).thisWeek, "counts like any other")
        var walk = s; walk.plan.sessionType = "Walk"
        XCTAssertEqual([s, walk].forCoach.count, 1)
    }

    func testNightsAndYears() {
        let n = HealthKitSync.nights([DateInterval(start: at("2026-12-17", 23), end: at("2026-12-18", 3)), DateInterval(start: at("2026-12-18", 2), end: at("2026-12-18", 7)),
                                      DateInterval(start: at("2026-12-18", 16), end: at("2026-12-18", 17))])
        XCTAssertEqual(n, ["2026-12-18": 8], "one night, overlap once, no afternoon nap")
        let a = HealthWorkouts.archives([HealthRow(date: "2023-05-02", steps: 9000), HealthRow(date: "2023-05-01", hrv: 50), HealthRow(date: "2024-01-01", rhr: 55)])
        XCTAssertEqual(a.keys.sorted(), ["2023", "2024"])
        let back = try? JSONDecoder().decode([HealthRow].self, from: Data((a["2023"] ?? "").utf8))
        XCTAssertEqual(back?.map(\.date), ["2023-05-01", "2023-05-02"])
    }

    func testFillingHealthNeverOverwrites() {
        LocalStore.shared.wipe()
        defer { LocalStore.shared.wipe() }
        LocalStore.shared.mergeHealth(HealthRow(date: "2026-05-01", hrv: 48))
        LocalStore.shared.fillHealth([HealthRow(date: "2026-05-01", hrv: 99, steps: 8000), HealthRow(date: "2026-04-30", rhr: 57)])
        let h = LocalStore.shared.backup.health
        XCTAssertEqual(h.map(\.date), ["2026-04-30", "2026-05-01"])
        XCTAssertEqual(h[1].hrv, 48); XCTAssertEqual(h[1].steps, 8000)
    }
}

import HealthKit
private typealias HKType = HKWorkoutActivityType
