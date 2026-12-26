import XCTest

/// Tries to break the app: rows deleted while they're being typed in,
/// sheets and full-screen covers opened and closed with the keyboard up,
/// screens swapped underneath them, and random tapping. A crash fails the
/// test (`XCUIApplication` is no longer running in the foreground).
final class StabilityUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchEnvironment["COACH_DEBUG_SEED"] = "1"
        app.launchEnvironment["COACH_DEBUG_RICH"] = "1"
        app.launchEnvironment["COACH_DEBUG_WORKOUTS"] = "1"
    }

    private func launch(_ screen: String? = nil, _ extra: [String: String] = [:]) {
        if let screen { app.launchEnvironment["COACH_DEBUG_SCREEN"] = screen }
        for (k, v) in extra { app.launchEnvironment[k] = v }
        app.launch()
    }

    private func button(_ label: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label ==[c] %@", label)).firstMatch
    }

    private func assertAlive(_ what: String, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertEqual(app.state, .runningForeground, "the app went away: \(what)", file: file, line: line)
    }

    private func scrollTo(_ el: XCUIElement, max: Int = 8) {
        for _ in 0..<max where !(el.exists && el.isHittable && el.frame.maxY < app.frame.maxY - 120) { app.swipeUp(velocity: .slow) }
    }

    /// My workouts → New: remove the exercise being typed in, first, last and only.
    func testRemovingExercisesInTheWorkoutEditor() {
        launch("workouts")
        XCTAssertTrue(button("New").waitForExistence(timeout: 15))
        button("New").tap()
        let add = button("Add exercise")
        for _ in 0..<3 { scrollTo(add); add.tap() }
        let names = app.textFields.matching(NSPredicate(format: "placeholderValue == 'Exercise'"))
        XCTAssertEqual(names.count, 4)
        scrollTo(names.element(boundBy: 3))
        names.element(boundBy: 3).tap()
        names.element(boundBy: 3).typeText("Row")
        let removes = app.buttons.matching(NSPredicate(format: "label == 'Remove exercise'"))
        removes.element(boundBy: 3).tap() // the last one, with its field still focused
        assertAlive("removed the last exercise while typing in it")
        XCTAssertEqual(names.count, 3)
        for n in stride(from: 2, through: 0, by: -1) {
            for _ in 0..<4 where !removes.element(boundBy: n).isHittable { app.swipeDown(velocity: .slow) }
            removes.element(boundBy: n).tap()
            assertAlive("removed exercise \(n + 1)")
        }
        XCTAssertEqual(names.count, 0)
    }

    /// Log → past workout: remove sets and exercises while their fields are focused.
    func testRemovingRowsInPastWorkout() {
        launch("history")
        let log = app.buttons.matching(NSPredicate(format: "label ==[c] 'Add past workout'")).firstMatch
        XCTAssertTrue(log.waitForExistence(timeout: 15))
        log.tap()
        let names = app.textFields.matching(NSPredicate(format: "placeholderValue == 'Exercise'"))
        XCTAssertTrue(names.firstMatch.waitForExistence(timeout: 5))
        let add = button("Add exercise")
        scrollTo(add); add.tap()
        scrollTo(names.element(boundBy: 1))
        names.element(boundBy: 1).tap()
        names.element(boundBy: 1).typeText("Squat")
        let kg = app.textFields.matching(NSPredicate(format: "placeholderValue == 'kg'"))
        scrollTo(kg.element(boundBy: kg.count - 1))
        kg.element(boundBy: kg.count - 1).tap() // the last set of the last exercise
        kg.element(boundBy: kg.count - 1).typeText("60")
        let removeSet = app.buttons.matching(NSPredicate(format: "label == 'Remove set'"))
        removeSet.element(boundBy: removeSet.count - 1).tap()
        assertAlive("removed the set being typed in")
        let del = app.buttons.matching(NSPredicate(format: "label == 'Delete'"))
        for _ in 0..<4 where !(del.element(boundBy: del.count - 1).exists && del.element(boundBy: del.count - 1).isHittable) { app.swipeUp(velocity: .slow) }
        del.element(boundBy: del.count - 1).tap()
        assertAlive("removed the last exercise")
        XCTAssertEqual(names.count, 1)
    }

    /// The form photo opens full screen over the set fields — with the
    /// keyboard up, down, and again and again.
    func testFormPhotoOverTheWorkout() {
        launch("workout", ["COACH_DEBUG_PHOTO": "1"])
        let photo = app.buttons["Form reference for Flat Dumbbell Press"]
        XCTAssertTrue(photo.waitForExistence(timeout: 15))
        let weight = app.textFields.element(boundBy: 0)
        for round in 0..<4 {
            if round % 2 == 0 { weight.tap(); weight.typeText("2") }
            photo.tap()
            let close = app.buttons["✕"].exists ? app.buttons["✕"] : app.buttons["Close photo"]
            XCTAssertTrue(close.waitForExistence(timeout: 5), "viewer open, round \(round)")
            assertAlive("photo open, round \(round)")
            close.tap()
            XCTAssertTrue(photo.waitForExistence(timeout: 5))
            assertAlive("photo closed, round \(round)")
        }
    }

    /// The same with a video clip (`TEST_RUNNER_COACH_CLIP=<a .mov on the Mac>`).
    func testFormClipOverTheWorkout() throws {
        guard let clip = ProcessInfo.processInfo.environment["COACH_CLIP"], !clip.isEmpty else { throw XCTSkip("no COACH_CLIP") }
        launch("workout", ["COACH_DEBUG_CLIP": clip])
        let thumb = app.buttons["Form reference for Flat Dumbbell Press"]
        XCTAssertTrue(thumb.waitForExistence(timeout: 15))
        let weight = app.textFields.element(boundBy: 0)
        for round in 0..<3 {
            if round % 2 == 0 { weight.tap(); weight.typeText("2") }
            thumb.tap()
            sleep(2)
            assertAlive("clip open, round \(round)")
            let close = app.buttons["✕"].exists ? app.buttons["✕"] : app.buttons["Close photo"]
            XCTAssertTrue(close.waitForExistence(timeout: 5), "viewer open, round \(round)")
            close.tap()
            sleep(1)
            assertAlive("clip closed, round \(round)")
            XCTAssertTrue(thumb.waitForExistence(timeout: 5))
        }
    }

    /// Note or photo → Add photo, with the note field's keyboard up:
    /// pick a picture, then cancel the picker.
    func testPickingAFormPhotoWithTheKeyboardUp() {
        launch("workout")
        let options = app.buttons["Options for Flat Dumbbell Press"]
        XCTAssertTrue(options.waitForExistence(timeout: 15))
        options.tap()
        button("Note or photo").tap()
        let note = app.textFields.matching(NSPredicate(format: "placeholderValue BEGINSWITH 'Note to self'")).firstMatch
        let noteView = app.textViews.firstMatch
        let field = note.waitForExistence(timeout: 5) ? note : noteView
        field.tap(); field.typeText("seat 4")
        button("Add photo").tap()
        sleep(3)
        assertAlive("photo picker open")
        let shot = app.images.matching(NSPredicate(format: "label BEGINSWITH 'Photo, '")).firstMatch
        XCTAssertTrue(shot.waitForExistence(timeout: 15), "the picker shows the library")
        shot.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap() // iOS 26's picker says it can't be tapped
        sleep(2)
        assertAlive("picked a photo")
        XCTAssertTrue(app.buttons["Form reference for Flat Dumbbell Press"].waitForExistence(timeout: 8) || button("Replace photo").waitForExistence(timeout: 2),
                      "the picked photo shows up")
    }

    /// Settings → Apple Watch & Health → the system's permission screen.
    func testAppleHealthPermission() {
        launch("settings", ["COACH_DEBUG_HEALTH": "1"]) // puts three workouts "from another app" in Health
        let row = app.staticTexts["Apple Watch & Health"]
        XCTAssertTrue(row.waitForExistence(timeout: 15))
        row.tap()
        let connect = app.buttons.matching(NSPredicate(format: "label ==[c] 'Sync with Apple Health' OR label ==[c] 'Sync everything again'")).firstMatch
        XCTAssertTrue(connect.waitForExistence(timeout: 5))
        connect.tap()
        sleep(4)
        assertAlive("Health permission open")
        let all = app.descendants(matching: .any).matching(NSPredicate(format: "label ==[c] 'Turn On All' OR label ==[c] 'Turn All Categories On' OR label BEGINSWITH 'Select All'")).firstMatch
        // (a new simulator prepares its Health database for half a minute first)
        for _ in 0..<60 where !all.exists && !app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH '✓ Synced'")).firstMatch.exists { sleep(1) }
        if all.exists { all.tap(); sleep(1) }
        // (iOS 27: "Continue", which only exists once the end of the list is scrolled to)
        let title = app.descendants(matching: .any).matching(NSPredicate(format: "label ==[c] 'Health Access'")).firstMatch
        let go = app.buttons.matching(NSPredicate(format: "label ==[c] 'Allow' OR label ==[c] 'Continue'")).firstMatch
        let everything = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'All Recorded Data'")).firstMatch
        for _ in 0..<14 {
            if everything.exists { everything.tap(); sleep(1) }
            if go.exists, go.isHittable, go.frame.maxY < app.frame.maxY { go.tap(); sleep(2) } else if title.exists { app.swipeUp() } else { break }
        }
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH '✓ Synced'")).firstMatch.waitForExistence(timeout: 40), app.debugDescription)
        func tile(_ word: String) -> String {
            app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", word + ": ")).firstMatch.label
        }
        let first = [tile("From Health"), tile("In Health"), tile("Days")]
        print("COACH tiles:", first)
        XCTAssertEqual(first[0], "From Health: 3")
        XCTAssertEqual(first[2], "Days: 3", "steps 2 days and 500 days ago, a night 3 days ago")
        let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = "health"; shot.lifetime = .keepAlways; add(shot)
        // again: nothing arrives or leaves twice
        connect.tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH '✓ Synced'")).firstMatch.waitForExistence(timeout: 40))
        XCTAssertEqual([tile("From Health"), tile("In Health"), tile("Days")], first)
        app.buttons["Close"].firstMatch.tap(); sleep(1)
        button("Log").tap()
        XCTAssertTrue(app.images.matching(NSPredicate(format: "label == 'From Apple Health'")).firstMatch.waitForExistence(timeout: 10))
        let log = XCTAttachment(screenshot: app.screenshot()); log.name = "log"; log.lifetime = .keepAlways; add(log)
        assertAlive("workouts in the log")
    }

    /// Records → Share, Settings → export and import: system sheets inside ours.
    func testSharingAndImporting() {
        launch("records")
        let share = button("Share")
        XCTAssertTrue(share.waitForExistence(timeout: 15))
        share.tap(); sleep(2)
        assertAlive("share sheet open")
        for name in ["Close", "Cancel", "header.closeButton"] where app.buttons[name].firstMatch.exists { app.buttons[name].firstMatch.tap(); break }
        if !share.isHittable { app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.06)).tap() }
        sleep(1)
        assertAlive("share sheet closed")
        button("Settings").tap()
        let export = app.staticTexts["Export workout log"]
        for _ in 0..<5 where !(export.exists && export.frame.maxY < app.frame.maxY - 140) { app.swipeUp() }
        export.tap()
        let restore = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'import'")).firstMatch
        if restore.waitForExistence(timeout: 4) {
            restore.tap(); sleep(3)
            assertAlive("file importer open")
            if app.buttons["Cancel"].firstMatch.exists { app.buttons["Cancel"].firstMatch.tap() }
            sleep(1)
        }
        assertAlive("back in Settings")
    }

    /// Login (no demo account): Google's and Apple's sign-in windows, opened
    /// and cancelled. Needs the network; signs in to nothing.
    func testSignInWindowsCancelled() {
        app.launchEnvironment["COACH_DEBUG_SEED"] = nil
        app.launch()
        let google = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Google'")).firstMatch
        XCTAssertTrue(google.waitForExistence(timeout: 25), "Login shows")
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for round in 0..<3 {
            google.tap()
            let go = springboard.buttons["Continue"]
            if go.waitForExistence(timeout: 6) {
                sleep(1) // iOS's alert ignores a tap while it is still appearing
                go.tap()
                if !go.waitForNonExistence(timeout: 3) { go.tap() }
            }
            sleep(5)
            assertAlive("Google's window open, round \(round)")
            let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot()); shot.name = "google-\(round)"; shot.lifetime = .keepAlways; add(shot)
            let email = app.webViews.textFields.firstMatch
            if round > 0, email.waitForExistence(timeout: 5) { email.tap() } // keyboard up inside Google's page
            for name in ["Cancel", "Close", "Done"] where app.buttons[name].firstMatch.exists { app.buttons[name].firstMatch.tap(); break }
            sleep(2)
            assertAlive("Google's window closed, round \(round)")
            XCTAssertTrue(google.waitForExistence(timeout: 10), "back at Login, round \(round)")
        }
    }

    /// Search with the keyboard up, then a result that moves the app
    /// somewhere else while the sheet is still closing.
    func testSearchJumpsWhileClosing() {
        launch()
        for (i, term) in ["Squat", "Leg", "Upper", "Push"].enumerated() {
            let search = app.buttons["Search"]
            XCTAssertTrue(search.waitForExistence(timeout: 15), "round \(i)")
            search.tap()
            let field = app.searchFields.firstMatch
            XCTAssertTrue(field.waitForExistence(timeout: 5))
            if !app.keyboards.firstMatch.waitForExistence(timeout: 2) { field.tap() }
            field.typeText(term)
            let row = app.scrollViews.buttons.element(boundBy: 0)
            XCTAssertTrue(row.waitForExistence(timeout: 5))
            row.tap()
            assertAlive("search result \(term)")
            XCTAssertTrue(field.waitForNonExistence(timeout: 5))
            if !search.exists { // a pushed screen: go back to a tab root
                app.navigationBars.buttons.element(boundBy: 0).tap()
            }
            if !search.waitForExistence(timeout: 3) { button("Today").tap() }
        }
    }

    /// Every sheet, opened and closed quickly, some with the keyboard up.
    func testSheetsInQuickSuccession() {
        launch()
        XCTAssertTrue(app.buttons["Profile"].waitForExistence(timeout: 15))
        for round in 0..<2 {
            app.buttons["Profile"].tap()
            let name = app.textFields.firstMatch
            XCTAssertTrue(name.waitForExistence(timeout: 5))
            name.tap(); name.typeText("x")
            button("Close").tap()
            assertAlive("profile closed with the keyboard up, round \(round)")
            app.buttons["Ask the coach"].tap()
            let ask = app.descendants(matching: .any)["chat-input"]
            XCTAssertTrue(ask.waitForExistence(timeout: 5))
            ask.tap(); ask.typeText("hi")
            button("Close").tap()
            assertAlive("chat closed with the keyboard up, round \(round)")
            app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Notifications'")).firstMatch.tap()
            XCTAssertTrue(button("Close").waitForExistence(timeout: 5))
            button("Close").tap()
            button("Run").tap()
            let min = app.textFields["min"]
            XCTAssertTrue(min.waitForExistence(timeout: 5))
            min.tap(); min.typeText("3")
            app.swipeDown(velocity: .fast)
            assertAlive("quick cardio swiped away, round \(round)")
            // iOS 26 only puts the keyboard away on that swipe: let the sheet settle, then one tap outside must close it
            sleep(2)
            if app.textFields["min"].exists { app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.15)).tap() }
            // Profile exists under the sheet too: wait until the sheet is gone
            XCTAssertTrue(app.textFields["min"].waitForNonExistence(timeout: 5))
            XCTAssertTrue(app.buttons["Profile"].waitForExistence(timeout: 5))
        }
    }

    /// Today's week strip and highlight tiles open what they show.
    func testTodayWeekAndHighlights() {
        launch()
        func starting(_ s: String, _ p: String = "CONTAINS") -> XCUIElement { app.buttons.matching(NSPredicate(format: "label \(p) %@", s)).firstMatch }
        let planned = starting(": planned ")
        XCTAssertTrue(planned.waitForExistence(timeout: 15), "today's workout is on the strip")
        scrollTo(planned); planned.tap()
        XCTAssertTrue(starting("Options for Upper A").waitForExistence(timeout: 5), "a planned day opens My workouts")
        app.navigationBars.buttons.firstMatch.tap() // back; its name differs between iOS versions
        let lift = starting(" in 30 days")
        XCTAssertTrue(lift.waitForExistence(timeout: 5)); scrollTo(lift); lift.tap()
        let oneRM = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH '1RM'")).firstMatch
        XCTAssertTrue(oneRM.waitForExistence(timeout: 5), "the lift opens in Records")
        sleep(2)
        XCTAssertLessThan(oneRM.frame.maxY, app.tabBars.firstMatch.frame.minY, "and is in view, not behind the tab bar")
        app.tabBars.buttons["Today"].tap()
        let day = starting(": trained ")
        if day.waitForExistence(timeout: 3) { // none yet on a Monday
            scrollTo(day); day.tap()
            XCTAssertTrue(app.textFields.matching(NSPredicate(format: "placeholderValue BEGINSWITH 'Ask about'")).firstMatch.waitForExistence(timeout: 5), "a trained day opens its session")
        }
        assertAlive("Today's shortcuts")
    }

    /// No text is squeezed to a column of letters, the way the date of an
    /// imported run once was in the log. Normal and large text.
    func testNoTextIsSqueezed() throws {
        continueAfterFailure = true // name every screen at once
        for size in ["UICTContentSizeCategoryL", "UICTContentSizeCategoryXXXL"] {
            app.launchArguments = ["-UIPreferredContentSizeCategoryName", size]
            for screen in ["home", "history", "progress", "records", "settings", "workouts", "checkIn", "workout", "finish"] {
                launch(screen, ["COACH_DEBUG_IMPORTED": "6"])
                sleep(2)
                var squeezed: [String] = []
                func look(_ e: XCUIElementSnapshot) {
                    if e.elementType == .staticText, e.label.count > 3, e.frame.width > 0, e.frame.height > e.frame.width * 1.6 { squeezed.append("“\(e.label)” \(e.frame.size)") }
                    e.children.forEach(look)
                }
                look(try app.snapshot())
                XCTAssertEqual(squeezed, [], "\(screen), \(size)")
            }
        }
    }

    /// Random taps, swipes and typing for `COACH_MONKEY_SECONDS` (default 40).
    func testRandomTapping() {
        let env = ProcessInfo.processInfo.environment
        let seconds = Double(env["COACH_MONKEY_SECONDS"] ?? "") ?? 40
        var rng = SplitMix(seed: UInt64(env["COACH_MONKEY_SEED"] ?? "") ?? 7)
        launch(env["COACH_MONKEY_SCREEN"], ["COACH_DEBUG_PHOTO": "1"])
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15))
        sleep(2)
        var trail: [String] = []
        let end = Date().addingTimeInterval(seconds)
        while Date() < end {
            let x = Double.random(in: 0.04...0.96, using: &rng), y = Double.random(in: 0.08...0.97, using: &rng)
            let p = app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: y))
            let step: String
            switch Int.random(in: 0..<20, using: &rng) {
            case 0...13: step = String(format: "tap %.2f,%.2f", x, y); p.tap()
            case 14: step = "swipe up"; app.swipeUp(velocity: .fast)
            case 15: step = "swipe down"; app.swipeDown(velocity: .fast)
            case 16: step = "back"; app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5)).press(forDuration: 0.02, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5)))
            case 17: step = "double tap"; p.doubleTap()
            default:
                step = "type"
                if app.keyboards.firstMatch.exists { app.typeText("7") }
            }
            trail.append(step)
            if app.state != .runningForeground {
                // a link that leaves for Safari is fine; the app dying isn't
                if app.state == .notRunning || app.state == .unknown {
                    XCTFail("the app died after \(trail.count) steps, last: \(trail.suffix(12).joined(separator: " → "))")
                    return
                }
                app.activate()
            }
        }
        print("monkey: \(trail.count) steps, app alive")
    }
}

/// Small seeded generator, so a random run can be repeated exactly.
private struct SplitMix: RandomNumberGenerator {
    var state: UInt64
    init(seed: UInt64) { state = seed }
    mutating func next() -> UInt64 {
        state &+= 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return z ^ (z >> 31)
    }
}
