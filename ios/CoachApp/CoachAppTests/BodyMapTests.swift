import XCTest
import SwiftUI
@testable import CoachApp

/// The body picture: which muscles an exercise lights up, and tapping it.
final class BodyMapTests: XCTestCase {
    func testExercisesLightTheRightMuscles() {
        XCTAssertEqual(MuscleMap.of("Flat Dumbbell Press")?.main, [.chest])
        XCTAssertEqual(MuscleMap.of("Incline Machine Press")?.main, [.chest])
        XCTAssertEqual(MuscleMap.of("Leg Press")?.main, [.quads])
        XCTAssertEqual(MuscleMap.of("Romanian Deadlift")?.main, [.hamstrings, .glutes])
        XCTAssertEqual(MuscleMap.of("Cable Triceps Pushdown")?.main, [.triceps])
        XCTAssertEqual(MuscleMap.of("Overhead Press")?.main, [.shoulders])
        XCTAssertNil(MuscleMap.of("Outdoor Walk"))
        XCTAssertNil(MuscleMap.of(""))
    }

    /// A picture never contradicts the group the charts count it under.
    func testPicturesAgreeWithTheCharts() {
        for n in ["Bench Press", "Face Pull", "Deadlift", "Shrug", "Leg Curl", "Hip Thrust", "Calf Raise", "Plank", "Hammer Curl", "Rear Delt Fly", "Lat Pulldown", "Arnold Press"] {
            let group = MuscleMap.ofGroup(Stats.muscleGroupOf(n)), main = MuscleMap.of(n)?.main ?? []
            XCTAssertFalse(main.isDisjoint(with: group), "\(n): \(main) vs \(group)")
        }
    }

    func testTheSpotUnderAFinger() {
        XCTAssertEqual(BodyFigure.spot(at: CGPoint(x: 60, y: 46), .front), .chest)
        XCTAssertEqual(BodyFigure.spot(at: CGPoint(x: 40, y: 46), .front), .chest, "both sides")
        XCTAssertEqual(BodyFigure.spot(at: CGPoint(x: 61.7, y: 148.4), .front), .knees)
        XCTAssertEqual(BodyFigure.spot(at: CGPoint(x: 58, y: 84), .back), .lowerBack)
        XCTAssertNil(BodyFigure.spot(at: CGPoint(x: 5, y: 190), .front), "far from the body")
        // every spot can be hit somewhere
        let front = Set(BodyFigure.front.compactMap(\.spot)), back = Set(BodyFigure.back.compactMap(\.spot))
        XCTAssertEqual(front.union(back), Set(BodySpot.allCases))
    }

    /// Words typed on the web that aren't on the picture survive a tap.
    func testTappingKeepsOtherWords() {
        XCTAssertEqual(BodyPicker.toggled("chest", in: ""), "chest")
        XCTAssertEqual(BodyPicker.toggled("lower back", in: "Left pinky, chest"), "left pinky, chest, lower back")
        XCTAssertEqual(BodyPicker.toggled("chest", in: "Left pinky, chest"), "left pinky")
    }
}
