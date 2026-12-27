import SwiftUI

/// A spot on the body picture: the muscles exercises train (finer than the
/// seven groups of Stats.muscleGroupOf) and the joints that can hurt.
enum BodySpot: String, CaseIterable {
    case chest, shoulders, rearDelts, traps, lats, lowerBack
    case biceps, triceps, forearms, abs, obliques
    case quads, hamstrings, glutes, calves
    case neck, elbows, wrists, hips, knees, ankles

    /// What you'd say out loud — sore spots go to the coach as these words.
    var name: String {
        switch self {
        case .rearDelts, .shoulders: return "shoulders"
        case .traps: return "upper back"
        case .lats: return "back"
        case .lowerBack: return "lower back"
        case .obliques: return "sides"
        default: return rawValue
        }
    }
}

/// A person drawn in simple shapes, front or back, with some spots lit.
/// One picture instead of a line of text: what an exercise works, what
/// today's session covers, where it's sore.
struct BodyFigure: View {
    enum Side { case front, back }
    var side: Side = .front
    var lit: [BodySpot: Color] = [:]
    /// which part of the drawing to show, in its own 100 × 204 units
    var crop = Self.whole

    /// everything, without the empty margin beside the hands
    static let whole = CGRect(x: 9, y: 1, width: 82, height: 202)

    var body: some View {
        Canvas { ctx, size in
            let t = Self.transform(size, crop)
            for part in side == .front ? Self.front : Self.back {
                let fill = part.spot.flatMap { lit[$0] } ?? (part.joint ? Self.skin : Self.idle)
                ctx.fill(part.path.applying(t), with: .color(fill))
            }
        }
        .aspectRatio(crop.width / crop.height, contentMode: .fit)
        .accessibilityHidden(true)
    }

    /// Drawing units → points, fitted and centred.
    static func transform(_ size: CGSize, _ crop: CGRect) -> CGAffineTransform {
        let k = min(size.width / crop.width, size.height / crop.height)
        return CGAffineTransform(translationX: (size.width - crop.width * k) / 2, y: (size.height - crop.height * k) / 2)
            .scaledBy(x: k, y: k).translatedBy(x: -crop.minX, y: -crop.minY)
    }

    /// What an exercise is for lit fully, what helps a darker step of the
    /// same colour (solid, so overlapping shapes leave no seam).
    static func colors(_ main: Set<BodySpot>, helps: Set<BodySpot> = [], _ color: Color = Theme.amber) -> [BodySpot: Color] {
        var out: [BodySpot: Color] = [:]
        for s in helps { out[s] = Theme.bgInput.mix(with: color, by: 0.52, in: .device) }
        for s in main { out[s] = color }
        return out
    }

    static let skin = Color(hex: 0x2A3244)
    static let idle = Color(hex: 0x3D475C)

    struct Part { var spot: BodySpot?; var path: Path; var joint = false }

    // MARK: - The drawing (100 wide, the body centred on x = 50)

    /// Draws one side (x > 50) and mirrors it.
    private static func both(_ s: BodySpot, _ p: Path, joint: Bool = false) -> [Part] {
        [Part(spot: s, path: p, joint: joint), Part(spot: s, path: p.applying(CGAffineTransform(scaleX: -1, y: 1).translatedBy(x: -100, y: 0)), joint: joint)]
    }

    private static func pt(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x, y: y) }

    /// A closed smooth outline: (end point, control point) pairs.
    private static func shape(_ start: CGPoint, _ curves: [(CGPoint, CGPoint)]) -> Path {
        Path { p in
            p.move(to: start)
            for (end, control) in curves { p.addQuadCurve(to: end, control: control) }
            p.closeSubpath()
        }
    }

    /// A limb: tapered, rounded at both ends, fuller on the way down.
    private static func limb(_ a: CGPoint, _ b: CGPoint, _ wa: CGFloat, _ wb: CGFloat, outer: CGFloat = 1.25, inner: CGFloat = 1.1) -> Path {
        let l = hypot(b.x - a.x, b.y - a.y), d = pt((b.x - a.x) / l, (b.y - a.y) / l), n = pt(d.y, -d.x) // n points outwards (x > 50 side)
        let m = pt(a.x + (b.x - a.x) * 0.4, a.y + (b.y - a.y) * 0.4), wm = wa * 0.6 + wb * 0.4
        func at(_ o: CGPoint, _ w: CGFloat, _ along: CGFloat = 0) -> CGPoint { pt(o.x + n.x * w + d.x * along, o.y + n.y * w + d.y * along) }
        return Path { p in
            p.move(to: at(a, wa / 2))
            p.addQuadCurve(to: at(b, wb / 2), control: at(m, wm / 2 * outer * 1.12))
            p.addQuadCurve(to: at(b, -wb / 2), control: at(b, 0, wb * 0.55))
            p.addQuadCurve(to: at(a, -wa / 2), control: at(m, -wm / 2 * inner * 1.12))
            p.addQuadCurve(to: at(a, wa / 2), control: at(a, 0, -wa * 0.5))
            p.closeSubpath()
        }
    }

    private static func ellipse(_ x: CGFloat, _ y: CGFloat, _ rx: CGFloat, _ ry: CGFloat) -> Path {
        Path(ellipseIn: CGRect(x: x - rx, y: y - ry, width: rx * 2, height: ry * 2))
    }

    private static func box(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat, _ r: CGFloat) -> Path {
        Path(roundedRect: CGRect(x: x, y: y, width: w, height: h), cornerRadius: r, style: .continuous)
    }

    private static let head = Part(spot: nil, path: ellipse(50, 13.5, 8.2, 10.5), joint: true)
    private static let neck = Part(spot: .neck, path: shape(pt(45.6, 23), [(pt(54.4, 23), pt(50, 26.5)), (pt(56.5, 31.5), pt(54.6, 29)), (pt(43.5, 31.5), pt(50, 34)), (pt(45.6, 23), pt(45.4, 29))]), joint: true)
    private static let arm = both(.elbows, ellipse(79.8, 79, 3.7, 3.7), joint: true) + both(.forearms, limb(pt(80.2, 81), pt(85.4, 103.5), 7.8, 4.4, outer: 1.75, inner: 1.25))
        + both(.wrists, limb(pt(86.4, 107), pt(88, 115), 5.2, 3.4), joint: true)
    private static let deltoid = shape(pt(66.2, 34.6), [(pt(79.4, 46), pt(78, 35)), (pt(76.6, 57), pt(80.4, 52.5)), (pt(69.6, 47), pt(71, 54)), (pt(66.2, 34.6), pt(67.4, 40))])
    private static let upperArm = limb(pt(74.4, 57.5), pt(79.2, 77), 8.2, 6.6, outer: 1.5, inner: 1.7)
    private static let feet = both(.ankles, shape(pt(59, 191.4), [(pt(64.4, 191.4), pt(61.7, 190)), (pt(68.4, 199.6), pt(65.8, 196.6)), (pt(59.6, 200.6), pt(64.6, 202.4)), (pt(59, 191.4), pt(58.2, 196))]), joint: true)

    static let front: [Part] = [head, neck]
        + both(.traps, shape(pt(56, 29), [(pt(66, 33.6), pt(59.5, 32)), (pt(56, 34), pt(61, 33.4)), (pt(56, 29), pt(56.6, 31.5))]))
        + both(.shoulders, deltoid)
        + both(.chest, shape(pt(50.8, 37), [(pt(64.6, 36), pt(57.5, 34.2)), (pt(68.6, 48.4), pt(66.8, 41.4)), (pt(58, 57.2), pt(66.4, 56.8)), (pt(50.8, 53.8), pt(53, 57)), (pt(50.8, 37), pt(50.8, 45))]))
        + both(.biceps, upperArm)
        + arm
        + both(.abs, box(50.8, 59, 7.4, 7.6, 2.2)) + both(.abs, box(50.8, 68, 7, 7.6, 2.2))
        + both(.abs, shape(pt(50.8, 77), [(pt(57.6, 77), pt(54.2, 76.4)), (pt(56.4, 91), pt(58, 85)), (pt(50.8, 96), pt(53.6, 95.6)), (pt(50.8, 77), pt(50.8, 86))]))
        + both(.obliques, shape(pt(59.6, 59.4), [(pt(67.6, 53), pt(64.4, 58)), (pt(65, 72), pt(67.4, 63)), (pt(67.2, 85), pt(64.8, 79)), (pt(58, 91), pt(62, 89.6)), (pt(59.6, 59.4), pt(59.6, 76))]))
        + both(.hips, shape(pt(57.6, 93), [(pt(68.4, 87), pt(64, 91.6)), (pt(70.4, 97), pt(70, 91.6)), (pt(52.2, 103.4), pt(60.4, 98.6)), (pt(57.6, 93), pt(55.6, 98))]), joint: true)
        + both(.quads, limb(pt(65, 101.5), pt(65, 141.5), 11, 6.6, outer: 1.75, inner: 0.95))
        + both(.quads, limb(pt(55.6, 107), pt(58.2, 143.5), 8.2, 6.4, outer: 0.95, inner: 1.3))
        + both(.knees, ellipse(61.7, 148.4, 4.6, 3.8), joint: true)
        + both(.calves, shape(pt(58, 154.6), [(pt(66, 154.6), pt(62, 152.6)), (pt(64.6, 187.4), pt(70.6, 167)), (pt(59.6, 187.4), pt(62, 189.4)), (pt(58, 154.6), pt(55.2, 168))]))
        + feet

    static let back: [Part] = [head, neck]
        + both(.traps, shape(pt(50.8, 30), [(pt(65.6, 34.6), pt(57, 33.6)), (pt(57.4, 44), pt(61, 39)), (pt(50.8, 62), pt(54.6, 52)), (pt(50.8, 30), pt(50.8, 46))]))
        + both(.rearDelts, deltoid)
        + both(.triceps, upperArm)
        + arm
        + both(.lats, shape(pt(59.6, 44.6), [(pt(68.6, 48.4), pt(64, 48.6)), (pt(65.8, 66), pt(70, 57)), (pt(57, 80.4), pt(63, 75)), (pt(52.4, 63.4), pt(53, 72)), (pt(59.6, 44.6), pt(56.6, 54))]))
        + both(.lowerBack, shape(pt(50.8, 66), [(pt(55.4, 81), pt(51.6, 74.4)), (pt(65, 77), pt(61, 80.6)), (pt(66.4, 86), pt(65, 82)), (pt(50.8, 91), pt(58, 87)), (pt(50.8, 66), pt(50.8, 78))]))
        + both(.glutes, shape(pt(50.8, 93.4), [(pt(66.8, 88.4), pt(58.6, 89)), (pt(70, 103), pt(71, 95)), (pt(58.4, 110.4), pt(67, 110.6)), (pt(50.8, 104), pt(52.4, 109.6)), (pt(50.8, 93.4), pt(50.8, 99))]))
        + both(.hamstrings, limb(pt(65, 113.4), pt(65.2, 142.5), 10, 6.2, outer: 1.6, inner: 0.95))
        + both(.hamstrings, limb(pt(56, 113.4), pt(58.4, 143.5), 7.6, 5.8, outer: 0.95, inner: 1.35))
        + both(.knees, ellipse(61.7, 148.8, 4.4, 3), joint: true)
        + both(.calves, limb(pt(64.6, 155), pt(63.4, 177), 6.4, 3.6, outer: 2.2, inner: 0.95))
        + both(.calves, limb(pt(58.6, 155), pt(60, 175), 5.8, 3.6, outer: 0.95, inner: 1.9))
        + both(.ankles, limb(pt(61.8, 180), pt(61.8, 190), 5, 4), joint: true)
        + feet
}

/// The front and back of the body side by side: a whole workout, or what's
/// sore, in one look.
struct BodyPair: View {
    var lit: [BodySpot: Color]
    var height: CGFloat = 120
    /// what the picture says, for VoiceOver ("" = decoration)
    var label = ""

    var body: some View {
        HStack(spacing: height * 0.06) {
            BodyFigure(side: .front, lit: lit)
            BodyFigure(side: .back, lit: lit)
        }
        .frame(height: height)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(label)
        .accessibilityAddTraits(.isImage)
        .accessibilityHidden(label.isEmpty)
    }

    /// Everything these exercises work.
    static func works(_ exercises: [String], height: CGFloat = 120, color: Color = Theme.amber) -> BodyPair {
        let m = MuscleMap.ofSession(exercises)
        let names = Set(m.main.map(\.name)).sorted()
        return BodyPair(lit: BodyFigure.colors(m.main, helps: m.helps, color), height: height,
                        label: names.isEmpty ? "" : "Works " + names.formatted(.list(type: .and)))
    }
}

/// What a session works — or, when it isn't about muscles, what it was.
struct SessionPicture: View {
    let session: Session
    let height: CGFloat
    var color: Color = Theme.amber

    var body: some View {
        let names = Dashboard.trained(session)
        if let first = names.first, MuscleMap.ofSession(names).main.isEmpty {
            ExercisePicture(name: first, sessionType: session.plan.sessionType, size: height * 0.75, done: color == Theme.green)
        } else {
            BodyPair.works(names, height: height, color: color)
        }
    }
}

/// One small figure for a day: the side that shows more of what it works.
/// No names = a rest day, faded.
struct DayBody: View {
    let names: [String]
    var color: Color = Theme.amber

    private static let frontSpots = Set(BodyFigure.front.compactMap(\.spot))

    var body: some View {
        let m = MuscleMap.ofSession(names)
        let onFront = m.main.filter(Self.frontSpots.contains).count
        BodyFigure(side: m.main.count - onFront > onFront ? .back : .front, lit: BodyFigure.colors(m.main, helps: m.helps, color))
            .opacity(names.isEmpty ? 0.35 : 1)
    }
}

/// Tap where it's sore or where it hurts. The answer is kept as words
/// ("chest, lower back") — what the web app shows and the coach reads.
/// Words typed elsewhere that aren't on the picture stay in the answer.
struct BodyPicker: View {
    @Binding var text: String
    var color: Color = Theme.red
    var height: CGFloat = 210

    var body: some View {
        let words = Self.words(text)
        let lit = Dictionary(uniqueKeysWithValues: BodySpot.allCases.filter { words.contains($0.name) }.map { ($0, color) })
        VStack(spacing: 8) {
            HStack(spacing: height * 0.16) {
                figure(.front, lit)
                figure(.back, lit)
            }
            .frame(height: height)
            .frame(maxWidth: .infinity)
            if !words.isEmpty {
                Text(words.joined(separator: " · ")).font(Theme.body(14, weight: .medium)).foregroundStyle(color)
                    .multilineTextAlignment(.center).frame(maxWidth: .infinity)
            }
        }
    }

    private func figure(_ side: BodyFigure.Side, _ lit: [BodySpot: Color]) -> some View {
        BodyFigure(side: side, lit: lit)
            .overlay {
                GeometryReader { geo in
                    Color.clear.contentShape(Rectangle())
                        .onTapGesture { tap($0, side, geo.size) }
                        .accessibilityChildren { spots(side, lit, geo.size) }
                }
            }
    }

    /// The same spots as buttons, for VoiceOver (a name shown on both sides is offered once).
    private func spots(_ side: BodyFigure.Side, _ lit: [BodySpot: Color], _ size: CGSize) -> some View {
        let t = BodyFigure.transform(size, BodyFigure.whole)
        let front = Set(BodyFigure.front.compactMap { $0.spot?.name })
        var seen = Set<String>()
        let parts = (side == .front ? BodyFigure.front : BodyFigure.back).filter { p in
            guard let n = p.spot?.name, side == .front || !front.contains(n) else { return false }
            return seen.insert(n).inserted
        }
        return ZStack {
            ForEach(parts.indices, id: \.self) { i in
                let r = parts[i].path.boundingRect.applying(t), spot = parts[i].spot!
                Rectangle().frame(width: r.width, height: r.height).position(x: r.midX, y: r.midY)
                    .accessibilityLabel(spot.name)
                    .accessibilityAddTraits(lit[spot] == nil ? .isButton : [.isButton, .isSelected])
                    .accessibilityAction { toggle(spot) }
            }
        }
    }

    private func tap(_ at: CGPoint, _ side: BodyFigure.Side, _ size: CGSize) {
        let p = at.applying(BodyFigure.transform(size, BodyFigure.whole).inverted())
        if let spot = BodyFigure.spot(at: p, side) { toggle(spot) }
    }

    private func toggle(_ spot: BodySpot) {
        text = Self.toggled(spot.name, in: text)
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }

    static func words(_ text: String) -> [String] {
        text.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces).lowercased() }.filter { !$0.isEmpty }
    }

    static func toggled(_ word: String, in text: String) -> String {
        var w = words(text)
        if let i = w.firstIndex(of: word) { w.remove(at: i) } else { w.append(word) }
        return w.joined(separator: ", ")
    }
}

extension BodyFigure {
    /// The spot under a finger: the shape it's on, else the closest one near it.
    static func spot(at p: CGPoint, _ side: Side) -> BodySpot? {
        let parts = (side == .front ? front : back).filter { $0.spot != nil }
        // last drawn is on top
        if let hit = parts.last(where: { $0.path.contains(p) }) { return hit.spot }
        func gap(_ r: CGRect) -> CGFloat { hypot(max(r.minX - p.x, 0, p.x - r.maxX), max(r.minY - p.y, 0, p.y - r.maxY)) }
        let near = parts.map { ($0.spot, gap($0.path.boundingRect)) }.min { $0.1 < $1.1 }
        return near.flatMap { $0.1 < 9 ? $0.0 : nil }
    }
}

// MARK: - Which muscles

/// What an exercise works, for the picture. When the stats know the group
/// (Stats.muscleGroupOf) that's the one used — the name only narrows it down
/// within it, so a picture can't disagree with the charts.
struct MuscleMap: Equatable {
    var side: BodyFigure.Side = .front
    var main: Set<BodySpot> = []
    var helps: Set<BodySpot> = []

    // asked for on every redraw of a list, so each name is worked out once
    private static let cache: NSCache<NSString, Box> = { let c = NSCache<NSString, Box>(); c.countLimit = 500; return c }()
    private final class Box { let map: MuscleMap?; init(_ m: MuscleMap?) { map = m } }

    /// nil for cardio and anything unknown (they get a figure).
    static func of(_ name: String) -> MuscleMap? {
        if let hit = cache.object(forKey: name as NSString) { return hit.map }
        let m = work(name)
        cache.setObject(Box(m), forKey: name as NSString)
        return m
    }

    private static func work(_ name: String) -> MuscleMap? {
        let n = name.lowercased()
        func has(_ p: String) -> Bool { n.range(of: p, options: .regularExpression) != nil }
        switch Stats.muscleGroupOf(name) {
        case "Chest":
            return MuscleMap(main: [.chest], helps: [.shoulders])
        case "Shoulders":
            if has("rear|reverse") { return MuscleMap(side: .back, main: [.rearDelts], helps: [.traps]) }
            return MuscleMap(main: [.shoulders], helps: has("raise") ? [] : [.traps])
        case "Back":
            if has("shrug") { return MuscleMap(side: .back, main: [.traps]) }
            if has("face pull") { return MuscleMap(side: .back, main: [.rearDelts, .traps]) }
            if has("deadlift") { return MuscleMap(side: .back, main: [.lowerBack, .glutes], helps: [.hamstrings, .traps, .lats]) }
            if has("back extension|hyperextension") { return MuscleMap(side: .back, main: [.lowerBack], helps: [.glutes]) }
            return MuscleMap(side: .back, main: [.lats], helps: [.traps, .rearDelts])
        case "Legs":
            if has("calf|calves") { return MuscleMap(side: .back, main: [.calves]) }
            if has("curl|hamstring|nordic") { return MuscleMap(side: .back, main: [.hamstrings]) }
            if has("rdl|romanian|deadlift|swing") { return MuscleMap(side: .back, main: [.hamstrings, .glutes], helps: [.lowerBack]) }
            if has("thrust|glute|bridge|abductor") { return MuscleMap(side: .back, main: [.glutes], helps: [.hamstrings]) }
            return MuscleMap(main: [.quads], helps: has("extension") ? [] : [.calves])
        case "Core":
            return MuscleMap(main: [.abs], helps: [.obliques])
        case "Arms":
            if has("tricep|pushdown|push[- ]?down|skull|kickback|extension") { return MuscleMap(side: .back, main: [.triceps]) }
            if has("forearm|wrist") { return MuscleMap(main: [.forearms]) }
            return MuscleMap(main: [.biceps], helps: [.forearms])
        default:
            // the stats' rules only know a press by "bench" or "incline"; the
            // picture can still tell a flat, dumbbell or machine press
            if has("(flat|decline|dumbbell|db|barbell|machine|floor|smith).*press") { return MuscleMap(main: [.chest], helps: [.shoulders]) }
            return nil
        }
    }

    /// A whole session: everything its exercises work, on both sides.
    static func ofSession(_ names: [String]) -> (main: Set<BodySpot>, helps: Set<BodySpot>) {
        var main = Set<BodySpot>(), helps = Set<BodySpot>()
        for m in names.compactMap(of) { main.formUnion(m.main); helps.formUnion(m.helps) }
        // the two shoulder drawings are the same muscle seen from each side
        if main.contains(.shoulders) || main.contains(.rearDelts) { main.formUnion([.shoulders, .rearDelts]) }
        return (main, helps.subtracting(main))
    }

    /// The spots of one of the stats' seven groups.
    static func ofGroup(_ group: String) -> Set<BodySpot> {
        switch group {
        case "Chest": return [.chest]
        case "Shoulders": return [.shoulders, .rearDelts]
        case "Back": return [.lats, .traps, .lowerBack]
        case "Legs": return [.quads, .hamstrings, .glutes, .calves]
        case "Core": return [.abs, .obliques]
        case "Arms": return [.biceps, .triceps, .forearms]
        default: return []
        }
    }

    /// Zoomed in on the half of the body that matters.
    var crop: CGRect {
        let lower: Set<BodySpot> = [.quads, .hamstrings, .calves, .glutes]
        return main.isSubset(of: lower) ? CGRect(x: 0, y: 84, width: 100, height: 118) : CGRect(x: 0, y: 1, width: 100, height: 108)
    }
}

/// The picture of an exercise: the muscles it works, or — for cardio and
/// anything the map doesn't know — someone doing it.
struct ExercisePicture: View {
    let name: String
    var sessionType: String? = nil
    var size: CGFloat = 46
    var done = false

    var body: some View {
        let tint = done ? Theme.green : Theme.amber
        ZStack {
            if let m = MuscleMap.of(name) {
                BodyFigure(side: m.side, lit: BodyFigure.colors(m.main, helps: m.helps, tint), crop: m.crop)
                    .padding(.top, size * 0.06)
            } else {
                Image(systemName: Self.figure(name, sessionType)).font(.system(size: size * 0.48, weight: .medium))
                    .foregroundStyle(done ? Theme.green : Theme.amberText)
            }
        }
        .frame(width: size, height: size)
        .background(Theme.bgInput)
        .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
        .accessibilityHidden(true)
    }

    /// SF Symbols' people, for what the body picture can't show.
    static func figure(_ name: String, _ sessionType: String? = nil) -> String {
        let n = (name + " " + (sessionType ?? "")).lowercased()
        func has(_ p: String) -> Bool { n.range(of: p, options: .regularExpression) != nil }
        if has("stretch|mobility|yoga|pose|pigeon|foam|cat[- ]?cow|opener|cobra") { return "figure.flexibility" }
        if has("bike|cycl|\\bride\\b|spin") { return "figure.outdoor.cycle" }
        if has("hik|ruck") { return "figure.hiking" }
        if has("walk") { return "figure.walk" }
        if has("stair|step") { return "figure.stair.stepper" }
        if has("elliptical|cross[- ]?trainer") { return "figure.elliptical" }
        if has("\\brow|\\berg\\b") { return "figure.indoor.rowing" }
        if has("swim") { return "figure.pool.swim" }
        if has("rope") { return "figure.jumprope" }
        if has("run|jog|sprint|treadmill") { return "figure.run" }
        if has("cardio") { return "figure.mixed.cardio" }
        return "figure.strengthtraining.traditional"
    }
}
