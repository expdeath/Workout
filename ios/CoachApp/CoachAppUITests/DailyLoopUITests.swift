import XCTest

/// Drives the real UI in the simulator. Every launch uses DebugSeed
/// (COACH_DEBUG_SEED=1): a wiped store, a fake account + Gemini key, one
/// old Push session, and today's Watch health row.
final class DailyLoopUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchEnvironment["COACH_DEBUG_SEED"] = "1"
        app.launch()
    }

    private func button(_ label: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label ==[c] %@", label)).firstMatch
    }

    private func text(_ label: String) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label ==[c] %@", label)).firstMatch
    }

    /// The native navigation bar's back button (labelled with the screen
    /// underneath, e.g. "TODAY", not "Back").
    private func back() {
        app.navigationBars.buttons.element(boundBy: 0).tap()
    }

    private var readiness: String? {
        app.descendants(matching: .any)["readiness"].value as? String
    }

    func testCheckInUpdatesReadinessAndSurfacesAIError() {
        XCTAssertTrue(button("Start workout").waitForExistence(timeout: 10))
        button("Start workout").tap()
        XCTAssertTrue(text("Check-in").waitForExistence(timeout: 5))

        // normal day: 50 + energy 7 (+10) + OK sleep (+5) + no soreness (+10)
        XCTAssertEqual(readiness, "75")
        // seeded Watch row → details open with the loaded note
        XCTAssertTrue(text("Loaded from Watch").exists)

        button("Poor").tap()
        XCTAssertEqual(readiness, "55")

        button("Very sore").tap()
        XCTAssertEqual(readiness, "25")
        // where? — tap it on the body; the word goes to the coach
        let quads = app.descendants(matching: .any)["quads"].firstMatch
        XCTAssertTrue(quads.waitForExistence(timeout: 3))
        quads.tap()
        XCTAssertTrue(app.staticTexts["quads"].waitForExistence(timeout: 3), "the tapped spot is named under the body")

        button("Lower back tight?").tap()
        XCTAssertTrue(button("✓ Lower back tight").exists)
        XCTAssertEqual(readiness, "17")

        // hiding details keeps answers
        button("Fewer details").tap()
        XCTAssertFalse(button("✓ Lower back tight").exists)
        button("More details").tap()
        XCTAssertTrue(button("✓ Lower back tight").exists)

        // the seeded key is fake → Gemini rejects it → back on check-in
        // with the error shown and the answers intact
        let build = button("Build session")
        app.swipeUp()
        app.swipeUp()
        build.tap()
        XCTAssertTrue(app.staticTexts["error"].waitForExistence(timeout: 90))
        XCTAssertTrue(text("Check-in").exists)
        XCTAssertEqual(readiness, "17")
        XCTAssertTrue(button("Poor").isSelected)

        app.swipeDown()
        app.swipeDown()
        back()
        XCTAssertTrue(button("Start workout").waitForExistence(timeout: 5))
    }

    func testBackdatedQuickCardioDoesNotBecomeLastSession() {
        XCTAssertTrue(button("Run").waitForExistence(timeout: 10))

        // today's run
        logCardio(open: "Run", title: "Log a run", save: "🏃 Save run", minutes: "30", day: nil)

        // yesterday's ride — logged later, but must sort after today's run
        logCardio(open: "Ride", title: "Log a ride", save: "🚴 Save ride", minutes: "45", day: "Yesterday")
        button("Log").tap()
        let run = text("Running"), ride = text("Cycling")
        XCTAssertTrue(run.waitForExistence(timeout: 5))
        XCTAssertTrue(ride.exists)
        XCTAssertLessThan(run.frame.minY, ride.frame.minY, "backdated ride sorted above today's run")
        XCTAssertTrue(text("RPE 6").exists)
    }

    /// Workout → Finish on the seeded in-progress Push session: log a set,
    /// rest timer + skip, plate math, then finish with a PR and save.
    func testWorkoutLogsSetsRestsAndFinishesWithPR() {
        app.terminate()
        app.launchEnvironment["COACH_DEBUG_SCREEN"] = "workout"
        app.launch()
        XCTAssertTrue(text("PUSH").waitForExistence(timeout: 10))
        XCTAssertTrue(text("0/8 sets").exists)
        // each exercise logs the right way: walk = min/km, stretch = tick-off
        XCTAssertTrue(app.staticTexts["30s each side"].exists)
        XCTAssertTrue(app.staticTexts["km"].exists, "cardio row shows min/km inputs")

        // first set of Flat Dumbbell Press: 25kg × 10 (seeded history: 24×11)
        let weight = app.textFields.element(boundBy: 0)
        weight.tap()
        weight.typeText("25")
        let reps = app.textFields.element(boundBy: 1)
        reps.tap()
        reps.typeText("10")
        text("PUSH").tap() // dismiss the keyboard

        // plate math follows the typed weight
        app.buttons["Plate breakdown for 25kg"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["25kg → 20kg bar + 2.5 per side"].waitForExistence(timeout: 3))

        // ticking the set starts the rest timer
        app.buttons["Set 1"].firstMatch.tap()
        XCTAssertTrue(text("1/8 sets").waitForExistence(timeout: 3))
        XCTAssertTrue(app.descendants(matching: .any)["rest-bar"].waitForExistence(timeout: 3))
        button("Skip").tap()
        XCTAssertTrue(app.descendants(matching: .any)["rest-bar"].waitForNonExistence(timeout: 3))

        // effort cycles '' → easy
        app.buttons["Effort for set 1: not rated"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Effort for set 1: easy"].firstMatch.waitForExistence(timeout: 3))

        // finish: 25kg beats the seeded 24kg → PR banner
        let finish = button("Finish session")
        for _ in 0..<8 where !finish.isHittable { app.swipeUp() }
        finish.tap()
        XCTAssertTrue(text("How did it go?").waitForExistence(timeout: 5))
        XCTAssertTrue(text("🏆 New record").exists)
        button("Save session").tap()

        // back home, today's session done
        XCTAssertTrue(button("Plan another session").waitForExistence(timeout: 10))
        XCTAssertTrue(text("Completed").exists, "today's focus shows the finished session")
        XCTAssertTrue(app.staticTexts["Lifted 250 kg"].exists, "with what was lifted: one set of 25kg × 10")
        XCTAssertTrue(app.descendants(matching: .any)["Works chest"].firstMatch.exists, "the picture lights only what was logged")
        XCTAssertFalse(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Target load'")).firstMatch.exists, "not what was planned")
    }

    /// Log → detail → edit a set → add a past workout → delete a session.
    func testHistoryDetailEditAddPastAndDelete() {
        XCTAssertTrue(button("Log").waitForExistence(timeout: 10))
        button("Log").tap()

        // the seeded Push session (Flat Dumbbell Press 24kg×11)
        XCTAssertTrue(text("Log").waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Flat Dumbbell Press: 24kg×11"].exists)

        // detail: sets + the coach debrief
        app.staticTexts["Flat Dumbbell Press: 24kg×11"].tap()
        XCTAssertTrue(text("24kg×11").waitForExistence(timeout: 5))
        XCTAssertTrue(text("Coach debrief").exists)
        back()

        // edit in place: 11 reps → 12
        XCTAssertTrue(app.buttons["Session options"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["Session options"].firstMatch.tap()
        button("Edit").tap()
        let reps = app.textFields.element(boundBy: 1)
        XCTAssertTrue(reps.waitForExistence(timeout: 5))
        // delete "11" from its end (a double tap sometimes fails to select it)
        reps.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)).tap()
        reps.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3) + "12")
        button("Save changes").tap()
        XCTAssertTrue(app.staticTexts["Flat Dumbbell Press: 24kg×12"].waitForExistence(timeout: 5),
                      "card shows: \(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Flat'")).allElementsBoundByIndex.map(\.label))")

        // add a past workout
        button("Add past workout").tap()
        XCTAssertTrue(text("Past workout").waitForExistence(timeout: 5))
        let name = app.textFields["Exercise"]
        name.tap()
        name.typeText("Bench Press")
        let kg = app.textFields.matching(NSPredicate(format: "placeholderValue == 'kg'")).firstMatch
        kg.tap()
        kg.typeText("60")
        let r = app.textFields.matching(NSPredicate(format: "placeholderValue == 'reps'")).firstMatch
        r.tap()
        r.typeText("8")
        text("Past workout").tap()
        let save = button("Save")
        for _ in 0..<6 where !save.isHittable { app.swipeUp() }
        save.tap()
        XCTAssertTrue(app.staticTexts["Bench Press: 60kg×8"].waitForExistence(timeout: 5))

        // delete the edited Push session
        let pushCard = app.staticTexts["Flat Dumbbell Press: 24kg×12"]
        XCTAssertTrue(pushCard.exists)
        app.buttons.matching(NSPredicate(format: "label == %@", "Session options")).element(boundBy: 1).tap() // newest first: [past, Push]
        button("Delete").tap()
        button("Delete").tap()
        XCTAssertTrue(pushCard.waitForNonExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Bench Press: 60kg×8"].exists, "the other session stays")
    }

    /// Settings sections open; the coach chat opens from anywhere and
    /// surfaces the (fake-key) error; Records and Progress render.
    func testSettingsChatRecordsAndProgress() {
        XCTAssertTrue(button("Log").waitForExistence(timeout: 10))

        // coach chat from the floating button
        app.buttons["Ask the coach"].tap()
        XCTAssertTrue(button("Close").waitForExistence(timeout: 5))
        let ask = app.descendants(matching: .any)["chat-input"]
        ask.tap()
        ask.typeText("how heavy should warm-up sets be?")
        app.buttons["chat-send"].tap()
        XCTAssertTrue(text("how heavy should warm-up sets be?").waitForExistence(timeout: 5), "message bubble shows")
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'turned it down'")).firstMatch.waitForExistence(timeout: 30),
                      "the seeded fake key → an error the user can act on")
        XCTAssertFalse(app.staticTexts.matching(NSPredicate(format: "label CONTAINS[c] 'key'")).firstMatch.exists, "nobody is asked for a key")
        button("Close").tap()

        // records + progress open and show the seeded session
        button("Records").tap()
        XCTAssertTrue(text("Personal records").waitForExistence(timeout: 5))
        XCTAssertTrue(text("Flat Dumbbell Press").exists)
        button("Progress").tap()
        XCTAssertTrue(text("Log two sessions to unlock charts.").waitForExistence(timeout: 5))

        // settings: sections expand
        app.buttons["Settings"].tap()
        XCTAssertTrue(text("About COACH").waitForExistence(timeout: 5))
        XCTAssertTrue(button("Sign out").exists)
        text("Barbell & plate setup").tap()
        XCTAssertTrue(button("Save gym setup").waitForExistence(timeout: 3))
        button("Close").tap()
        XCTAssertTrue(button("Save gym setup").waitForNonExistence(timeout: 5), "the sheet closed")
        // the Apple Health section (the Watch app's own block waits for 1.1)
        text("Apple Watch & Health").tap()
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Apple Health'")).firstMatch.waitForExistence(timeout: 3))
        XCTAssertFalse(text("COACH on your Watch").exists)
        button("Close").tap()
        // the list is taller than the screen (COACH Pro, Alerts & reports…) — scroll to it
        let feedback = text("Send feedback")
        // (isHittable is true even under the tab bar — check it's clear of it)
        for _ in 0..<6 where feedback.frame.maxY > app.frame.maxY - 140 { app.swipeUp() }
        feedback.tap()
        XCTAssertTrue(button("Send feedback").waitForExistence(timeout: 3))
        button("Close").tap()

        // notifications + profile open from the tab header
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Notifications'")).firstMatch.tap()
        XCTAssertTrue(button("Close").waitForExistence(timeout: 3))
        button("Close").tap()
        button("Profile").tap()
        XCTAssertTrue(text("Display name").waitForExistence(timeout: 3))
    }

    /// Settings → COACH Pro: the price for the country, yearly picked first.
    /// Large text puts the plans under each other.
    func testProOffer() {
        func plan(_ name: String) -> XCUIElement { app.buttons.matching(NSPredicate(format: "label BEGINSWITH[c] %@", name)).firstMatch }
        app.launchEnvironment["COACH_DEBUG_SCREEN"] = "settings"
        for (country, size, price, sideBySide) in [("GB", "L", "£59.99", true), ("ID", "AccessibilityL", "570", false), ("IN", "L", "₹3,000", true), ("GB", "AccessibilityXXXL", "£59.99", false)] {
            app.launchEnvironment["COACH_DEBUG_COUNTRY"] = country
            app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategory\(size)"]
            app.launch()
            let row = text("COACH Pro")
            XCTAssertTrue(row.waitForExistence(timeout: 15))
            for _ in 0..<8 where row.frame.maxY > app.frame.maxY - 140 { app.swipeUp(velocity: .slow) }
            row.tap()
            let yearly = plan("Yearly"), monthly = plan("Monthly")
            XCTAssertTrue(yearly.waitForExistence(timeout: 5))
            expectation(for: NSPredicate(format: "label CONTAINS %@", price), evaluatedWith: yearly) // the account's country answers a moment later
            waitForExpectations(timeout: 5)
            let shot = XCTAttachment(screenshot: app.screenshot())
            shot.name = "pro-\(country)-\(size)"; shot.lifetime = .keepAlways
            add(shot)
            XCTAssertTrue(yearly.label.contains("Save 5"), yearly.label)
            XCTAssertEqual(yearly.frame.minY == monthly.frame.minY, sideBySide, "\(country) \(size): \(yearly.frame) \(monthly.frame)")
            XCTAssertEqual([yearly.isSelected, monthly.isSelected], [true, false])
            for _ in 0..<4 where !monthly.isHittable { app.swipeUp(velocity: .slow) }
            monthly.tap()
            XCTAssertEqual([yearly.isSelected, monthly.isSelected], [false, true])
        }
    }

    /// The coach says no (today's limit): the check-in and "Make it harder" show
    /// why, and a saved workout starts as written. The "no" comes at once here,
    /// which left the app on the "building" screen for good on iOS 27.
    func testCoachSaysNo() {
        let why = "You’ve used today’s 20 coach requests. You get 20 new ones after midnight."
        app.launchEnvironment["COACH_DEBUG_REFUSAL"] = why
        func start(_ screen: String, _ label: String, size: String = "L") {
            app.launchEnvironment["COACH_DEBUG_SCREEN"] = screen
            app.launchArguments = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategory\(size)"]
            app.launch()
            let b = button(label)
            XCTAssertTrue(b.waitForExistence(timeout: 15), label)
            for _ in 0..<10 where !(b.isHittable && b.frame.maxY < app.frame.maxY - 100) { app.swipeUp(velocity: .slow) }
            b.tap()
        }
        func showsWhy(_ name: String) {
            XCTAssertTrue(text(why).waitForExistence(timeout: 5), name)
            XCTAssertTrue(text(why).isHittable, "\(name): in sight without scrolling")
            let shot = XCTAttachment(screenshot: app.screenshot())
            shot.name = "no-\(name)"; shot.lifetime = .keepAlways
            add(shot)
        }
        start("checkIn", "Build session"); showsWhy("check-in")
        start("checkIn", "Build session", size: "AccessibilityL"); showsWhy("check-in, large text")
        start("workout", "Make it harder"); showsWhy("harder")
        app.launchEnvironment["COACH_DEBUG_WORKOUTS"] = "1" // today's workout is picked already
        start("checkIn", "Start Upper A")
        XCTAssertTrue(button("Finish session").waitForExistence(timeout: 5), "a saved workout starts without the coach")
    }

    private func logCardio(open: String, title: String, save: String, minutes: String, day: String?) {
        button(open).tap()
        XCTAssertTrue(text(title).waitForExistence(timeout: 5))
        XCTAssertFalse(button(save).isEnabled, "save should wait for a time or distance")
        if let day { button(day).tap() }
        let min = app.textFields["min"]
        min.tap()
        min.typeText(minutes)
        text(title).tap() // dismiss the keyboard
        XCTAssertTrue(button(save).isEnabled)
        settle(button(save)) // the sheet slides down with the keyboard
        button(save).tap()
        XCTAssertTrue(text(title).waitForNonExistence(timeout: 5))
    }

    /// Waits until something has stopped moving: on iOS 27 a tap can land
    /// while a sheet is still sliding, on whatever is under it by then.
    private func settle(_ el: XCUIElement) {
        var last = el.frame
        for _ in 0..<20 {
            usleep(250_000)
            let now = el.frame
            if now == last { return }
            last = now
        }
    }
}
