import XCTest
@testable import CoachApp

/// COACH Pro: with an active entitlement every Gemini request goes to the
/// COACH server (functions/index.js) with the sign-in token — never to
/// Google with a key — and the server's refusals stop the model ladder.
/// Nobody is offered the "your own Gemini key" form; saved keys still work.
@MainActor
final class ProTests: XCTestCase {
    final class Stub: URLProtocol {
        static var requests: [URLRequest] = []
        static var bodies: [String] = []
        static var status = 200
        static var refusal = "COACH Pro isn’t active on this account."
        override class func canInit(with request: URLRequest) -> Bool {
            ["europe-west2-heath-9a322.cloudfunctions.net", "generativelanguage.googleapis.com"].contains(request.url?.host ?? "")
        }
        override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
        override func startLoading() {
            Self.requests.append(request)
            var data = Data()
            if let s = request.httpBodyStream {
                s.open()
                let buf = UnsafeMutablePointer<UInt8>.allocate(capacity: 65536)
                while s.hasBytesAvailable { let n = s.read(buf, maxLength: 65536); if n <= 0 { break }; data.append(buf, count: n) }
                buf.deallocate()
                s.close()
            }
            Self.bodies.append(String(data: data, encoding: .utf8) ?? "")
            let plan = #"{"sessionType":"Push","title":"Server plan","estTimeMin":40,"exercises":[{"name":"Bench Press","sets":3,"reps":"8"}]}"#
            let body: Any = Self.status == 200
                ? ["candidates": [["content": ["parts": [["text": plan]]], "finishReason": "STOP"]]]
                : ["error": ["code": Self.status, "message": Self.refusal]]
            client?.urlProtocol(self, didReceive: HTTPURLResponse(url: request.url!, statusCode: Self.status, httpVersion: nil, headerFields: nil)!, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: try! JSONSerialization.data(withJSONObject: body))
            client?.urlProtocolDidFinishLoading(self)
        }
        override func stopLoading() {}
    }

    override func setUp() {
        Cloud.shared.offline = true
        Cloud.shared.setSharedGeminiKey("")
        AIConsent.set(true)
        Cloud.shared.debugIdToken = "test-id-token"
        Stub.requests = []
        Stub.bodies = []
        Stub.status = 200
        Stub.refusal = "COACH Pro isn’t active on this account."
        URLProtocol.registerClass(Stub.self)
    }

    override func tearDown() {
        URLProtocol.unregisterClass(Stub.self)
        Cloud.shared.stop()
        Cloud.shared.debugIdToken = nil
        Cloud.shared.setSharedGeminiKey("stub-key")
    }

    func testNoKeyAndNoProMeansNoAI() async {
        XCTAssertFalse(Cloud.shared.aiReady)
        do { _ = try await Gemini.generateWorkoutPlan(checkin: Checkin(), history: []); XCTFail() } catch {}
        XCTAssertTrue(Stub.requests.isEmpty)
    }

    func testNobodyIsOfferedTheKeyForm() {
        for admin in [true, false] {
            Cloud.shared.debugActivate(account: .init(accountId: "t", name: "T", admin: admin, email: "t@example.invalid", selfServe: !admin), geminiKey: "")
            XCTAssertFalse(Cloud.shared.canSetGeminiKey)
        }
    }

    func testKeySavedBeforeTheFormWasHiddenStillWorks() async throws {
        Cloud.shared.debugActivate(account: .init(accountId: "t", name: "T", admin: false, email: "t@example.invalid", selfServe: true), geminiKey: "the owner's")
        XCTAssertFalse(Cloud.shared.aiReady, "the owner's key isn't for self-serve accounts")
        Cloud.shared.setOwnGeminiKey("saved-earlier")
        _ = try await Gemini.generateWorkoutPlan(checkin: Checkin(), history: [])
        XCTAssertEqual(Stub.requests.first?.value(forHTTPHeaderField: "X-goog-api-key"), "saved-earlier")
    }

    /// Google answers "API key not valid. Please pass a valid API key." — useless where nobody can change it.
    func testRefusedKeyGivesOnePlainAnswer() async {
        Cloud.shared.setSharedGeminiKey("stub-key")
        Stub.status = 400
        Stub.refusal = "API key not valid. Please pass a valid API key."
        do {
            _ = try await Gemini.generateWorkoutPlan(checkin: Checkin(), history: [])
            XCTFail("should refuse")
        } catch {
            XCTAssertEqual(error.localizedDescription, "The AI coach can’t answer: Google Gemini turned it down. Let us know in Settings → Send feedback.")
        }
        XCTAssertEqual(Stub.requests.count, 1, "not retried on the other models")
    }

    func testProSendsEveryRequestThroughTheServer() async throws {
        Cloud.shared.debugSetPro(["pro": .bool(true), "expiresAt": .number(Date().addingTimeInterval(86400).timeIntervalSince1970 * 1000)])
        XCTAssertTrue(Cloud.shared.aiReady, "Pro works without a key")
        let plan = try await Gemini.generateWorkoutPlan(checkin: Checkin(), history: [])
        XCTAssertEqual(plan.title, "Server plan")
        let req = try XCTUnwrap(Stub.requests.first)
        XCTAssertEqual(req.url?.absoluteString, "https://europe-west2-heath-9a322.cloudfunctions.net/coach")
        XCTAssertEqual(req.value(forHTTPHeaderField: "Authorization"), "Bearer test-id-token")
        XCTAssertNil(req.value(forHTTPHeaderField: "X-goog-api-key"), "no key leaves the phone")
        XCTAssertTrue(Stub.bodies[0].contains("\"model\":\"gemini-3.5-flash-lite\""))
        XCTAssertTrue(Stub.bodies[0].contains("\"thinkingLevel\":\"low\""), "a lite model is told to think a little")
        XCTAssertTrue(Stub.bodies[0].contains("\"contents\""))
    }

    /// The COACH server counts each kind of request on its own, by the phone's date.
    func testTheServerIsToldWhatEachRequestIsFor() async throws {
        Cloud.shared.debugSetPro(["pro": .bool(true)])
        Stub.status = 403
        Stub.refusal = "You’ve used today’s 20 coach requests. You get 20 new ones after midnight."
        let s = Session(
            id: "s", date: Helpers.todayStr(), startedAt: 0, checkin: nil,
            plan: Plan(sessionType: "Push", title: "", reasoning: "", warmup: [], exercises: [Plan.Exercise(name: "Bench Press", sets: 3, reps: "8")], cooldown: [], estTimeMin: 45, concerns: ""),
            log: [[SetLog(weight: "60", reps: "8", done: true)]], finished: true
        )
        let requests: [(String, () async throws -> Void)] = [
            ("plan", { _ = try await Gemini.generateWorkoutPlan(checkin: Checkin(), history: []) }),
            ("build", { _ = try await Gemini.buildWorkouts(text: "core every day", imageJPEG: nil, source: "me", history: []) }),
            ("harder", { _ = try await Gemini.intensifyWorkout(today: s, history: []) }),
            ("chat", { _ = try await Gemini.askCoach(messages: [.init(role: "user", text: "Hi")]) }),
            ("note", { _ = try await Gemini.generateDebrief(s, []) }),
        ]
        for (kind, ask) in requests {
            Stub.bodies = []
            do {
                try await ask()
                XCTFail("\(kind) should refuse")
            } catch {
                XCTAssertEqual(error.localizedDescription, Stub.refusal)
            }
            XCTAssertEqual(Stub.bodies.count, 1, "\(kind): once, another model wouldn't change the answer")
            let body = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(Stub.bodies[0].utf8)) as? [String: Any])
            XCTAssertEqual(body["kind"] as? String, kind)
            XCTAssertEqual(body["day"] as? String, Helpers.todayStr())
        }
    }

    func testServerRefusalStopsTheModelLadder() async {
        Cloud.shared.debugSetPro(["pro": .bool(true)])
        Stub.status = 402
        do {
            _ = try await Gemini.generateWorkoutPlan(checkin: Checkin(), history: [])
            XCTFail("should refuse")
        } catch {
            XCTAssertEqual(error.localizedDescription, "COACH Pro isn’t active on this account.")
        }
        XCTAssertEqual(Stub.requests.count, 1, "not retried on the other models")
    }

    func testExpiredProFallsBackToTheKey() {
        Cloud.shared.debugSetPro(["pro": .bool(true), "expiresAt": .number(1000)])
        XCTAssertFalse(Cloud.shared.proActive)
    }
}
