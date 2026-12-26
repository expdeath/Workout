import SwiftUI
import Charts

// Ports src/components/Charts.jsx onto Swift Charts: 2px lines with
// round caps and a light area wash, ≤24px columns, hairline gridlines,
// labels in ink colours, tap/drag to read a value.

struct ChartPoint: Identifiable, Equatable {
    var label: String
    var value: Double
    var id: String { label + "\(value)" }
}

/// Single-series line chart (exercise trends, recovery).
struct LineChartView: View {
    let points: [ChartPoint]
    var unit = ""
    var color: Color = Theme.amber
    var height: CGFloat = 180
    @State private var selected: String?

    var body: some View {
        let shown = axisLabels
        Chart {
            ForEach(Array(points.enumerated()), id: \.offset) { i, p in
                AreaMark(x: .value("When", "\(i)|\(p.label)"), y: .value("Value", p.value))
                    .foregroundStyle(LinearGradient(colors: [color.opacity(0.35), color.opacity(0)], startPoint: .top, endPoint: .bottom))
                    .interpolationMethod(.catmullRom)
                LineMark(x: .value("When", "\(i)|\(p.label)"), y: .value("Value", p.value))
                    .foregroundStyle(color)
                    .interpolationMethod(.catmullRom)
                    .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
                if i == points.count - 1 || selected == "\(i)|\(p.label)" {
                    PointMark(x: .value("When", "\(i)|\(p.label)"), y: .value("Value", p.value))
                        .foregroundStyle(color)
                        .symbolSize(70)
                        .annotation(position: .top) {
                            Text("\(fmt(p.value))\(unit)").font(Theme.head(13, weight: .bold)).foregroundStyle(Theme.text)
                                .padding(.horizontal, 6).padding(.vertical, 2).background(Theme.bgHigh).clipShape(Capsule())
                        }
                }
            }
        }
        .chartXSelection(value: $selected)
        .chartXAxis {
            AxisMarks(values: shown) { v in
                // iOS 27 hands over every point's label, not just the three asked for
                if let key = v.as(String.self), shown.contains(key) {
                    AxisValueLabel(anchor: key == shown.first ? .topLeading : key == shown.last ? .topTrailing : .top) {
                        Text(key.split(separator: "|").last.map(String.init) ?? "").font(Theme.meta(10)).fixedSize().foregroundStyle(Theme.muted)
                    }
                }
            }
        }
        .chartYAxis {
            AxisMarks(position: .leading) { _ in
                AxisGridLine().foregroundStyle(Theme.border)
                AxisValueLabel().font(Theme.meta(10)).foregroundStyle(Theme.muted)
            }
        }
        .chartYScale(domain: .automatic(includesZero: false))
        .frame(height: height)
    }

    /// First, middle, last — enough to read the time span without clutter.
    private var axisLabels: [String] {
        let keys = points.enumerated().map { "\($0.offset)|\($0.element.label)" }
        guard keys.count > 3 else { return keys }
        return [keys.first!, keys[keys.count / 2], keys.last!]
    }

    private func fmt(_ v: Double) -> String { v.rounded() == v ? String(Int64(v)) : String(format: "%.1f", v) }
}

/// Single-series bar chart (weekly volume / sessions).
struct BarChartView: View {
    let bars: [ChartPoint]
    var unit = ""
    var color: Color = Theme.chartAmber
    @State private var selected: String?
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        Chart {
            ForEach(bars) { b in
                BarMark(x: .value("Week", b.label), y: .value("Value", b.value), width: .fixed(22))
                    .foregroundStyle(color)
                    .clipShape(UnevenRoundedRectangle(topLeadingRadius: 4, topTrailingRadius: 4))
                    .annotation(position: .top) {
                        if selected == b.label {
                            Text("\(Self.fmtN(b.value))\(unit)").font(Theme.meta(11)).foregroundStyle(Theme.text)
                        }
                    }
            }
        }
        .chartXSelection(value: $selected)
        .chartXAxis {
            // as many dates as fit beside each other, the newest always
            let step = (bars.count > 8 ? 2 : 1) * (textSize > .xLarge ? 2 : 1)
            AxisMarks { v in
                if (bars.count - 1 - v.index) % step == 0 {
                    AxisValueLabel(anchor: step > 1 && v.index == bars.count - 1 ? .topTrailing : .top) { Text(v.as(String.self) ?? "").font(Theme.meta(10)).fixedSize().foregroundStyle(Theme.muted) }
                }
            }
        }
        .chartYAxis {
            AxisMarks(position: .leading) { v in
                AxisGridLine().foregroundStyle(Theme.border)
                AxisValueLabel { Text(Self.fmtN(v.as(Double.self) ?? 0)).font(Theme.meta(10)).foregroundStyle(Theme.muted) }
            }
        }
        .frame(height: 180)
    }

    static func fmtN(_ n: Double) -> String {
        n >= 10000 ? "\(Int((n / 1000).rounded()))k" : Int(n).formatted()
    }
}

/// Training-day heatmap: last `weeks` weeks, Monday on top, deeper
/// amber = bigger session (TrainingHeatmap in Charts.jsx). Cells grow or
/// shrink to fill the width.
struct TrainingHeatmapView: View {
    /// date (yyyy-MM-dd) → total volume that day
    let days: [String: Int]
    var weeks = 16

    var body: some View {
        let cal = Calendar(identifier: .iso8601)
        let today = Date()
        let thisMonday = cal.date(from: cal.dateComponents([.yearForWeekOfYear, .weekOfYear], from: today)) ?? today
        let start = cal.date(byAdding: .day, value: -7 * (weeks - 1), to: thisMonday) ?? today
        let maxVol = max(days.values.max() ?? 1, 1)
        let f = Helpers.isoDay
        let gap: CGFloat = weeks > 26 ? 2 : 4
        GeometryReader { geo in
            let cell = (geo.size.width - gap * CGFloat(weeks - 1)) / CGFloat(weeks)
            HStack(alignment: .top, spacing: gap) {
                ForEach(0..<weeks, id: \.self) { w in
                    VStack(spacing: gap) {
                        ForEach(0..<7, id: \.self) { d in
                            let date = cal.date(byAdding: .day, value: w * 7 + d, to: start) ?? today
                            let vol = days[f.string(from: date)]
                            RoundedRectangle(cornerRadius: min(3, cell / 4))
                                .fill(Self.color(vol, maxVol: maxVol, future: date > today))
                                .frame(width: cell, height: cell)
                        }
                    }
                }
            }
        }
        .aspectRatio(CGFloat(weeks) / 7, contentMode: .fit)
        .frame(maxHeight: 220)
    }

    static func color(_ vol: Int?, maxVol: Int, future: Bool) -> Color {
        if future { return Theme.bgInput }
        guard let vol else { return Theme.bgHigh }
        // logged but no volume (cardio / mobility) → green
        if vol <= 0 { return Theme.chartGreen.opacity(0.8) }
        return Theme.amber.opacity(0.35 + 0.65 * Double(vol) / Double(maxVol))
    }
}

/// LESS ▢▢▢▢ MORE key under a heatmap.
struct HeatLegend: View {
    var body: some View {
        HStack(spacing: 4) {
            Text("Less").capsLabel(Theme.dim, size: 10.5)
            ForEach([0.35, 0.6, 0.8, 1.0], id: \.self) { o in
                RoundedRectangle(cornerRadius: 2).fill(Theme.amber.opacity(o)).frame(width: 10, height: 10)
            }
            Text("More").capsLabel(Theme.dim, size: 10.5)
        }
    }
}

/// A bare trend line for a small tile: no axes, a dot on the latest value.
struct Sparkline: View {
    let values: [Double]
    var color: Color = Theme.green

    var body: some View {
        GeometryReader { geo in
            let lo = values.min() ?? 0, span = max((values.max() ?? 0) - lo, 0.001)
            let w = geo.size.width - 6, h = geo.size.height - 6
            let pts = values.enumerated().map { i, v in
                CGPoint(x: 3 + w * CGFloat(i) / CGFloat(max(values.count - 1, 1)), y: 3 + h * (1 - CGFloat((v - lo) / span)))
            }
            Path { p in p.addLines(pts) }.stroke(color, style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
            if let last = pts.last { Circle().fill(color).frame(width: 7, height: 7).position(last) }
        }
        .accessibilityHidden(true)
    }
}
