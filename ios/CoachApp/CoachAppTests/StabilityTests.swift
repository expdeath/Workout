import XCTest
@testable import CoachApp

/// Things that once made the app stutter, lose typing or drop a workout.
@MainActor
final class StabilityTests: XCTestCase {
    override func setUp() {
        Cloud.shared.offline = true
        LocalStore.shared.wipe()
    }

    /// 120 sessions of five lifts, every other day.
    private func longHistory(_ count: Int = 120) -> [Session] {
        let names = [["Bench Press", "Incline Press", "Lateral Raise", "Triceps Pushdown", "Dip"],
                     ["Row", "Pulldown", "Curl", "Face Pull", "Shrug"], ["Squat", "Leg Press", "Leg Curl", "Calf Raise", "Lunge"]]
        return (0..<count).map { i in
            let day = Helpers.daysAgoStr((count - i) * 2), ex = names[i % 3]
            return Session(id: "\(day)#1", date: day, startedAt: 0, checkin: nil,
                           plan: Plan(sessionType: "Push", exercises: ex.map { Plan.Exercise(name: $0, sets: 4, reps: "8-12") }),
                           log: ex.map { _ in (0..<4).map { SetLog(weight: "\(40 + i / 4)", reps: "\(12 - $0)", done: true) } },
                           finished: true, fin: FinishInfo(rpe: 7), durationMin: 60)
        }
    }

    /// The rules allow 20 lookups a batch and make one per session: a backup
    /// of 40 workouts used to be refused.
    func testSessionsAreWrittenInBatchesTheRulesAccept() {
        XCTAssertTrue((1...18).contains(Cloud.sessionsPerBatch))
    }

    /// The bell's inbox is asked for by five headers on every redraw. It
    /// used to go through the whole log each time (142 ms at 120 sessions).
    func testTheBellIsKeptUntilTheLogChanges() {
        let app = AppState()
        app.history = longHistory()
        let first = app.notifications.map(\.id)
        let t = Date()
        for _ in 0..<200 { _ = app.unreadNotifications }
        XCTAssertLessThan(Date().timeIntervalSince(t), 0.2, "200 redraws of the bell")
        app.history.removeLast(60)
        XCTAssertNotEqual(app.notifications.map(\.id), first, "a changed log is looked at again")
    }

    /// Dates follow the phone to a new time zone although the formatter is kept.
    func testStoredDatesFollowTheTimeZone() {
        func travel(_ zone: String?) {
            if let zone { setenv("TZ", zone, 1) } else { unsetenv("TZ") }
            tzset()
            NSTimeZone.resetSystemTimeZone()
        }
        defer { travel(nil) }
        let moment = Date(timeIntervalSince1970: 1_798_290_000) // 26 Dec 2026, 13:00 UTC
        for (zone, day) in [("Pacific/Auckland", "2026-12-27"), ("Pacific/Honolulu", "2026-12-26"), ("Pacific/Kiritimati", "2026-12-27")] {
            travel(zone)
            XCTAssertEqual(TimeZone.current.identifier, zone)
            XCTAssertEqual(Helpers.isoDay.string(from: moment), day, zone)
        }
    }

    /// A workout still going at midnight stays open; yesterday's finished
    /// or forgotten ones don't come back.
    func testAWorkoutPastMidnightStays() {
        let cal = Calendar.current
        let midnight = cal.startOfDay(for: Date())
        func session(startedHoursBefore h: Double, finished: Bool = false) -> Session {
            let start = midnight.addingTimeInterval(-h * 3600)
            return Session(id: "x", date: Helpers.isoDay.string(from: start), startedAt: start.timeIntervalSince1970 * 1000,
                           checkin: nil, plan: Plan(), log: [], finished: finished)
        }
        let halfPast = midnight.addingTimeInterval(1800)
        XCTAssertTrue(session(startedHoursBefore: 1).isCurrent(now: halfPast), "started at 23:00, now 00:30")
        XCTAssertFalse(session(startedHoursBefore: 1, finished: true).isCurrent(now: halfPast), "finished yesterday")
        XCTAssertFalse(session(startedHoursBefore: 14).isCurrent(now: halfPast), "left open since yesterday morning")
        XCTAssertFalse(session(startedHoursBefore: 72).isCurrent(now: halfPast), "three days ago")
    }

    /// Home's recovery face is an optional; the memo used to answer nil for
    /// it without ever working it out.
    @MainActor func testMemoWorksOutOptionalsOnce() {
        let app = AppState()
        var runs = 0
        func value(_ v: Int?) -> Int? { app.memo("test-\(v ?? -1)") { runs += 1; return v } }
        XCTAssertEqual(value(5), 5)
        XCTAssertEqual(value(5), 5)
        XCTAssertNil(value(nil))
        XCTAssertNil(value(nil))
        XCTAssertEqual(runs, 2)
    }
}
