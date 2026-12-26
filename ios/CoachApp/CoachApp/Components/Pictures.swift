import SwiftUI

// Pictures that stand in for words: faces for how something feels, rings
// for how far along you are, an icon beside a number instead of a label —
// and an ⓘ for the explanations that used to sit on the screen. The body
// itself is in BodyMap.swift.

/// How it feels, as a face: 1 good … 0 so-so … −1 bad.
struct Face: View {
    let mood: Double
    var size: CGFloat = 32
    var color: Color? = nil
    /// not answered yet: a dashed, blank face
    var blank = false

    static func color(_ mood: Double) -> Color { mood > 0.33 ? Theme.green : mood < -0.33 ? Theme.red : Theme.amberText }

    var body: some View {
        Canvas { ctx, s in
            let w = s.width, line = max(w * 0.075, 1.5), ink = GraphicsContext.Shading.color(color ?? (blank ? Theme.dim : Self.color(mood)))
            ctx.stroke(Path(ellipseIn: CGRect(x: 0, y: 0, width: w, height: w).insetBy(dx: line / 2 + 0.5, dy: line / 2 + 0.5)), with: ink,
                       style: StrokeStyle(lineWidth: line, lineCap: .round, dash: blank ? [w * 0.11, w * 0.13] : []))
            for x in [0.36, 0.64] {
                ctx.fill(Path(roundedRect: CGRect(x: w * (x - 0.042), y: w * 0.33, width: w * 0.084, height: w * 0.15), cornerRadius: w * 0.042), with: ink)
            }
            guard !blank else { return }
            let y = w * (0.655 - 0.05 * mood)
            var mouth = Path()
            mouth.move(to: CGPoint(x: w * 0.31, y: y))
            mouth.addQuadCurve(to: CGPoint(x: w * 0.69, y: y), control: CGPoint(x: w * 0.5, y: y + w * 0.27 * mood))
            ctx.stroke(mouth, with: ink, style: StrokeStyle(lineWidth: line, lineCap: .round))
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

/// How far along, as a ring around a picture.
struct Ring<Content: View>: View {
    let fraction: Double
    var color: Color = Theme.amber
    var size: CGFloat = 44
    var line: CGFloat = 4
    @ViewBuilder var content: Content

    var body: some View {
        ZStack {
            Circle().stroke(Theme.bgHigh, lineWidth: line)
            Circle().trim(from: 0, to: min(max(fraction, 0), 1))
                .stroke(color, style: StrokeStyle(lineWidth: line, lineCap: .round))
                .rotationEffect(.degrees(-90))
            content
        }
        .padding(line / 2)
        .frame(width: size, height: size)
    }
}

/// A number with a picture instead of a word: ⏱ 55. VoiceOver still says
/// what it is.
struct IconStat: View {
    let icon: String
    let value: String
    let label: String
    var tint: Color = Theme.muted
    var color: Color = Theme.textBody
    var size: CGFloat = 14

    var body: some View {
        HStack(spacing: size * 0.32) {
            Image(systemName: icon).font(.system(size: size * 0.92, weight: .semibold)).foregroundStyle(tint)
            Text(value).font(Theme.meta(size, weight: .medium)).foregroundStyle(color).lineLimit(1)
        }
        .fixedSize()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(label) \(value)")
        .accessibilityAddTraits(.isStaticText)
    }
}

/// An explanation that stays out of the way: a small ⓘ that opens it in a
/// bubble.
struct InfoButton: View {
    let text: String
    var label = "What's this?"
    var icon = "info.circle"
    var color: Color = Theme.muted
    @State private var open = false

    var body: some View {
        Button { open = true } label: {
            Image(systemName: icon).font(.system(size: 15, weight: .medium)).foregroundStyle(color)
                .frame(width: 32, height: 32).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .popover(isPresented: $open) {
            Text(text).font(Theme.body(14.5)).foregroundStyle(Theme.textBody)
                .fixedSize(horizontal: false, vertical: true)
                .padding(16).frame(width: 290, alignment: .leading)
                .presentationCompactAdaptation(.popover)
        }
    }
}

/// Lines things up left to right and wraps when they don't fit.
struct Wrap: Layout {
    var spacing: CGFloat = 12
    var lineSpacing: CGFloat = 6

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let lines = lines(proposal.width ?? .infinity, subviews)
        return CGSize(width: lines.map(\.width).max() ?? 0,
                      height: lines.map(\.height).reduce(0, +) + lineSpacing * CGFloat(max(lines.count - 1, 0)))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for line in lines(bounds.width, subviews) {
            var x = bounds.minX
            for i in line.items {
                let s = subviews[i].sizeThatFits(.unspecified)
                subviews[i].place(at: CGPoint(x: x, y: y + (line.height - s.height) / 2), proposal: ProposedViewSize(s))
                x += s.width + spacing
            }
            y += line.height + lineSpacing
        }
    }

    private struct Line { var items: [Int] = []; var width: CGFloat = 0; var height: CGFloat = 0 }

    private func lines(_ width: CGFloat, _ subviews: Subviews) -> [Line] {
        var out = [Line()]
        for i in subviews.indices {
            let s = subviews[i].sizeThatFits(.unspecified)
            let next = out[out.count - 1].items.isEmpty ? s.width : out[out.count - 1].width + spacing + s.width
            if next > width + 0.5, !out[out.count - 1].items.isEmpty { out.append(Line()) }
            let n = out.count - 1
            out[n].width = out[n].items.isEmpty ? s.width : out[n].width + spacing + s.width
            out[n].height = max(out[n].height, s.height)
            out[n].items.append(i)
        }
        return out
    }
}

// MARK: - Questions answered with pictures

/// One question on one line: its icon (with its name in small letters) and
/// the answers beside it.
struct AskRow<Content: View>: View {
    let icon: String
    let title: String
    var tint: Color = Theme.amberText
    @ViewBuilder var content: Content

    var body: some View {
        HStack(spacing: 14) {
            VStack(spacing: 5) {
                Image(systemName: icon).font(.system(size: 21, weight: .medium)).foregroundStyle(tint)
                    .contentTransition(.symbolEffect(.replace)).frame(height: 26)
                Text(title).capsLabel(Theme.muted, size: 10).lineLimit(1).minimumScaleFactor(0.8)
            }
            .frame(width: 60)
            content
        }
        .padding(.vertical, 6)
    }
}

/// Good · so-so · bad as three faces.
struct FaceChoice: View {
    /// best first; the names are what's stored, and what VoiceOver says
    let options: [(value: String, mood: Double)]
    @Binding var value: String

    var body: some View {
        HStack(spacing: 8) {
            ForEach(options, id: \.value) { o in
                let on = value == o.value, tint = Face.color(o.mood)
                Button { value = o.value } label: {
                    Face(mood: o.mood, size: 32, color: on ? tint : Theme.dim)
                        .frame(maxWidth: .infinity).padding(.vertical, 9)
                        .background(on ? tint.opacity(0.14) : Theme.bgPill)
                        .overlay(RoundedRectangle(cornerRadius: Theme.radiusSm).stroke(on ? tint : .clear))
                        .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(o.value)
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
    }
}

/// Choices as pictures; the chosen one's name is the only word shown.
struct IconChoice: View {
    let options: [(value: String, label: String, icon: String)]
    @Binding var value: String

    var body: some View {
        HStack(spacing: 6) {
            ForEach(options, id: \.value) { o in
                let on = value == o.value
                Button { value = o.value } label: {
                    Image(systemName: o.icon).font(.system(size: 19, weight: .medium))
                        .foregroundStyle(on ? Theme.amberText : Theme.muted)
                        .frame(maxWidth: .infinity).frame(height: 46)
                        .background(on ? Theme.amberBg : Theme.bgPill)
                        .overlay(RoundedRectangle(cornerRadius: Theme.radiusSm).stroke(on ? Theme.amber : .clear))
                        .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(o.label)
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
    }
}

/// How hard it was: a face that goes from relaxed to wrecked as you slide.
struct EffortSlider: View {
    @Binding var rpe: Int

    /// 1–4 easy, 7 working, 10 all out
    static func mood(_ rpe: Int) -> Double { min(max((7 - Double(rpe)) / 3, -1), 1) }

    var body: some View {
        HStack(spacing: 14) {
            Face(mood: Self.mood(rpe), size: 46)
            Slider(value: Binding(get: { Double(rpe) }, set: { rpe = Int($0) }), in: 1...10, step: 1)
                .tint(Face.color(Self.mood(rpe)))
                .accessibilityLabel("Effort")
                .accessibilityValue("\(rpe) of 10")
            Text("\(rpe)").font(Theme.head(30, weight: .bold)).foregroundStyle(Face.color(Self.mood(rpe)))
                .monospacedDigit().frame(width: 34, alignment: .trailing)
                .accessibilityHidden(true)
        }
    }
}

/// Mon–Sun as seven dots, the days it's on lit.
struct DayDots: View {
    /// 0 = Sunday … 6 = Saturday
    let days: Set<Int>
    var body: some View {
        HStack(spacing: 5) {
            ForEach(Workouts.weekOrder, id: \.self) { d in
                Text(Workouts.weekdays[d].prefix(1)).font(Theme.head(11, weight: .bold))
                    .foregroundStyle(days.contains(d) ? Theme.onAmber : Theme.dim)
                    .frame(width: 18, height: 18)
                    .background(days.contains(d) ? Theme.amber : Theme.bgPill).clipShape(Circle())
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(days.isEmpty ? "Not scheduled" : Workouts.weekOrder.filter(days.contains).map { Workouts.weekdays[$0] }.joined(separator: ", "))
    }
}

/// A day's health numbers, each with its picture.
struct HealthChips: View {
    let text: String

    var body: some View {
        let n = Stats.parseHealthNumbers(text)
        let round: (Double) -> String = { Helpers.fmtKg(($0 * 10).rounded() / 10) }
        let all: [(String, String, String)] = [
            n.sleepH.map { ("bed.double.fill", "\(round($0)) h", "Sleep") },
            n.hrv.map { ("waveform.path.ecg", "\(round($0)) ms", "HRV") },
            n.rhr.map { ("heart.fill", "\(Int($0.rounded()))", "Resting heart rate") },
            n.steps.map { ("shoeprints.fill", Int($0).formatted(), "Steps") },
            n.kcal.map { ("bolt.heart.fill", "\(Int($0.rounded())) cal", "Active calories") },
            n.exerciseMin.map { ("figure.run", "\(Int($0.rounded())) min", "Exercise") },
            n.distKm.map { ("point.bottomleft.forward.to.point.topright.scurvepath", "\(round($0)) km", "Distance") },
            n.vo2max.map { ("lungs.fill", round($0), "VO2 max") },
            n.spo2.map { ("drop.fill", "\(round($0))%", "Blood oxygen") },
            n.respRate.map { ("wind", "\(round($0))/min", "Breathing rate") },
            n.wristC.map { ("thermometer.medium", "\(round($0))°", "Wrist temperature") },
        ].compactMap { $0 }
        if all.isEmpty {
            // words it can't read as numbers still reach the coach: show them
            Text(text).font(Theme.meta(13)).foregroundStyle(Theme.muted).lineLimit(2)
        } else {
            Wrap(spacing: 12, lineSpacing: 7) {
                ForEach(all, id: \.2) { icon, value, label in IconStat(icon: icon, value: value, label: label, tint: Theme.green) }
            }
        }
    }
}
