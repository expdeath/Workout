import SwiftUI

/// Ports src/screens/Records.jsx — the honor roll (milestones unlocked),
/// lifetime stats, the milestone grid with progress, personal records
/// (tap one for its est. 1RM trend) and the next benchmark in reach.
struct RecordsView: View {
    @Environment(AppState.self) private var appState
    @State private var openEx: String?
    @State private var showAll = false
    @State private var share: ShareItems?
    @State private var scroll = ScrollPosition()
    /// where each lift's row starts, measured in the scrolled content
    /// (`ScrollViewReader.scrollTo` did nothing here on iOS 27.3)
    @State private var rowTops: [String: CGFloat] = [:]

    var body: some View {
        let history = appState.history
        // memoised until the history changes (AppState.memo)
        let records = appState.memo("records-prs") {
            Stats.prRecords(history).filter { $0.weight != nil }.sorted { ($0.weight?.date ?? "") > ($1.weight?.date ?? "") }
        }
        let series = appState.memo("records-series") { Stats.exerciseSeries(history) }
        let totalVolume = appState.memo("records-volume") { history.reduce(0) { $0 + Stats.sessionVolume($1) } }
        let target = Dashboard.weeklyTarget(LocalStore.shared.backup.aiSettings)
        let streak = appState.memo("records-streak|\(target)|\(Helpers.todayStr())") { Stats.weekStats(history, target: target).streak }
        let milestones = appState.memo("records-milestones") { Dashboard.milestones(history) }
        let earned = milestones.filter(\.earned).count

        return ScrollView {
            VStack(alignment: .leading, spacing: 14) {

                honorRoll(earned: earned, of: milestones.count, records: records.count, history)

                HStack(spacing: 8) {
                    StatTile(icon: "dumbbell.fill", label: "Sessions", value: "\(history.count)")
                    StatTile(icon: Icon.volume, label: "Lifted",
                             value: totalVolume >= 10000 ? "\(Int((Double(totalVolume) / 1000).rounded()))" : String(format: "%.1f", Double(totalVolume) / 1000), unit: "t")
                    StatTile(icon: "flame.fill", label: "Streak", value: "\(streak)", unit: "wk")
                }

                // a wall of medals: lit once earned, a ring filling up until then
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 4), spacing: 14) {
                    ForEach(Dashboard.keyMilestones(history)) { medal($0) }
                }
                .padding(.vertical, 14).padding(.horizontal, 6)
                .background(Theme.bgCard)
                .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.border))
                .clipShape(RoundedRectangle(cornerRadius: Theme.radius))

                VStack(alignment: .leading, spacing: 10) {
                    SectionHead(title: "Personal records", trailing: records.count > 6 ? (showAll ? "Top 6" : "All PRs") : nil) { showAll.toggle() }
                    if records.isEmpty {
                        Text("Log a weight to set one.").font(Theme.body(14)).foregroundStyle(Theme.muted)
                    }
                    ForEach(showAll ? records : Array(records.prefix(6)), id: \.name) { r in
                        recordRow(r, points: series.first { $0.name == r.name }?.points ?? [])
                            .onGeometryChange(for: CGFloat.self) { $0.frame(in: .named("records")).minY } action: { rowTops[r.name.lowercased()] = $0 }
                    }
                }

                if let next = Dashboard.nextBenchmark(history) {
                    HStack(spacing: 12) {
                        IconWell(icon: next.icon, tint: Theme.amberText, size: 38)
                        VStack(alignment: .leading, spacing: 7) {
                            Text(next.title).font(Theme.body(15, weight: .medium))
                            ProgressLine(fraction: Double(next.value) / Double(max(next.goal, 1)))
                        }
                        Text("\(next.value)/\(next.goal)").font(Theme.head(17, weight: .bold)).foregroundStyle(Theme.amberText)
                    }
                    .padding(14)
                    .background(Theme.bgCard)
                    .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.border))
                    .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
                }
            }
            .padding(.horizontal, 16).padding(.top, 4).padding(.bottom, 24)
            .coordinateSpace(.named("records"))
        }
        .scrollPosition($scroll)
        // opened from search or Today: open that lift's row and bring it into view
        .onAppear { showPick() }
        .onChange(of: appState.recordPick) { _, _ in showPick() }
        .coachScreen()
        .tabRoot("Records")
        .sheet(item: $share) { RecordsShareSheet(items: $0.items) }
    }

    private func showPick() {
        guard let pick = appState.recordPick, Date().timeIntervalSince(pick.at) < 5 else { return }
        openEx = pick.name
        showAll = true
        // after the opened row has its full height
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
            guard let y = rowTops[pick.name.lowercased()] else { return }
            withAnimation { scroll.scrollTo(y: max(y - 120, 0)) }
        }
    }

    // MARK: - Share / export (ports shareRecords / exportRecordsCsv in Records.jsx)

    private func shareText(_ history: [Session]) -> String {
        let records = Stats.prRecords(history).filter { $0.weight != nil }
            .sorted { ($0.e1rm?.v ?? $0.weight!.w) > ($1.e1rm?.v ?? $1.weight!.w) }
        let earned = Dashboard.milestones(history).filter(\.earned)
        var lines = ["My training records — \(history.count) sessions, \(records.count) PRs, \(earned.count) milestones"]
        lines += records.prefix(6).map { r in
            "• \(r.name): \(Helpers.fmtKg(r.weight!.w)) kg × \(r.weight!.reps.isEmpty ? "?" : r.weight!.reps)" + (r.e1rm.map { " (est. 1RM \(Helpers.fmtKg($0.v)) kg)" } ?? "")
        }
        if let last = earned.last { lines.append("Latest milestone: \(last.title)") }
        return lines.joined(separator: "\n")
    }

    private func recordsCsv(_ history: [Session]) throws -> URL {
        func esc(_ v: String) -> String { v.contains(where: { $0 == "," || $0 == "\"" || $0 == "\n" }) ? "\"\(v.replacingOccurrences(of: "\"", with: "\"\""))\"" : v }
        var rows = ["Exercise,Muscle group,Best weight (kg),Reps,Best set date,Est. 1RM (kg),Est. 1RM date,Sets logged"]
        for r in Stats.prRecords(history) {
            guard let w = r.weight else { continue }
            rows.append([r.name, Stats.muscleGroupOf(r.name), Helpers.fmtKg(w.w), w.reps, w.date,
                         r.e1rm.map { Helpers.fmtKg($0.v) } ?? "", r.e1rm?.date ?? "", "\(r.count)"].map(esc).joined(separator: ","))
        }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("coach-records-\(Helpers.todayStr()).csv")
        try rows.joined(separator: "\n").write(to: url, atomically: true, encoding: .utf8)
        LocalStore.shared.logEvent(type: "records_exported", data: ["records": .number(Double(rows.count - 1))])
        return url
    }

    private func honorRoll(earned: Int, of total: Int, records: Int, _ history: [Session]) -> some View {
        CoachCard(stroke: Theme.amber.opacity(0.35)) {
            HStack(spacing: 12) {
                Ring(fraction: Double(earned) / Double(max(total, 1)), size: 76, line: 6) {
                    Image(systemName: "trophy.fill").font(.system(size: 28)).foregroundStyle(Theme.amberText)
                }
                VStack(alignment: .leading, spacing: 8) {
                    VStack(alignment: .leading, spacing: 0) {
                        Text("\(earned)/\(total)").font(Theme.head(34, weight: .bold)).lineLimit(1).fixedSize()
                        Caption("medals", size: 13)
                    }
                    IconStat(icon: "medal.fill", value: "\(records)", label: "Personal records", word: "records", tint: Theme.green, size: 16)
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(earned) of \(total) milestones, \(records) personal records")
                Spacer(minLength: 0)
                RoundIconButton(icon: "square.and.arrow.up", label: "Share", size: 50, word: "Share") { share = ShareItems(items: [shareText(history)]) }
                RoundIconButton(icon: "tablecells", label: "Export CSV", size: 50, word: "CSV") {
                    if let url = try? recordsCsv(history) { share = ShareItems(items: [url]) }
                }
            }
        }
    }

    private func medal(_ m: Dashboard.Milestone) -> some View {
        VStack(spacing: 6) {
            Ring(fraction: m.earned ? 1 : Double(m.value) / Double(max(m.goal, 1)), color: m.earned ? Theme.amber : Theme.amber.opacity(0.5), size: 56, line: 3) {
                Image(systemName: m.icon).font(.system(size: 21, weight: .semibold)).foregroundStyle(m.earned ? Theme.amberText : Theme.dim)
            }
            Text(m.title).font(Theme.meta(12, weight: .medium)).foregroundStyle(m.earned ? Theme.text : Theme.muted).lineLimit(1).minimumScaleFactor(0.7)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(m.title): \(m.earned ? "earned" : "\(m.value) of \(m.goal)")")
    }

    private func recordRow(_ r: Stats.ExercisePR, points: [Stats.ExercisePoint]) -> some View {
        let isOpen = openEx?.lowercased() == r.name.lowercased()
        let isNew = (r.weight?.date ?? "") >= Helpers.daysAgoStr(6)
        return VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 12) {
                ExercisePicture(name: r.name, size: 46)
                    .overlay(alignment: .topTrailing) {
                        if isNew { Image(systemName: "star.fill").font(.system(size: 11)).foregroundStyle(Theme.amberText).padding(3) }
                    }
                Text(r.name).font(Theme.body(15, weight: .medium)).lineLimit(2)
                Spacer(minLength: 4)
                HStack(alignment: .lastTextBaseline, spacing: 3) {
                    Text(Helpers.fmtKg(r.weight!.w)).font(Theme.head(22, weight: .bold)).foregroundStyle(Theme.amberText)
                    Text("kg × \(r.weight!.reps.isEmpty ? "?" : r.weight!.reps)").capsLabel(Theme.muted, size: 11)
                }
                Image(systemName: "chevron.down").font(.system(size: 12, weight: .semibold))
                    .rotationEffect(.degrees(isOpen ? 180 : 0)).foregroundStyle(Theme.dim)
            }
            if isOpen {
                if let e = r.e1rm { Text("1RM ≈ \(Helpers.fmtKg(e.v)) kg").font(Theme.head(16, weight: .bold)).foregroundStyle(Theme.muted) }
                if points.count >= 2 {
                    LineChartView(points: points.map { ChartPoint(label: Self.shortDate($0.date), value: $0.e ?? $0.w) }, unit: "kg", height: 150)
                } else {
                    Text("One more session unlocks the trend.").font(Theme.meta(13)).foregroundStyle(Theme.dim)
                }
            }
        }
        .padding(12)
        .background(Theme.bgCard)
        .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.border))
        .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
        .contentShape(Rectangle())
        .onTapGesture { withAnimation { openEx = isOpen ? nil : r.name } }
    }

    /// "2026-08-30" → "30/8", like the web's toLocaleDateString day/month.
    static func shortDate(_ iso: String) -> String {
        guard let d = Helpers.noonDate(iso) else { return iso }
        return d.formatted(.dateTime.day().month(.defaultDigits))
    }
}

/// A picture and a number (VoiceOver reads what it counts).
struct StatTile: View {
    let icon: String
    let label: String
    let value: String
    var unit = ""
    var body: some View {
        VStack(spacing: 6) {
            Image(systemName: icon).font(.system(size: 20, weight: .semibold)).foregroundStyle(Theme.amberText).frame(height: 24)
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Text(value).font(Theme.head(26, weight: .bold))
                if !unit.isEmpty { Text(unit).capsLabel(Theme.muted, size: 12) }
            }
            Caption(label, size: 12)
        }
        .padding(.vertical, 12)
        .frame(maxWidth: .infinity)
        .background(Theme.bgCard)
        .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.border))
        .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(label): \(value) \(unit)")
    }
}

private struct ShareItems: Identifiable {
    let id = UUID()
    let items: [Any]
}

/// The iOS share sheet (Messages, AirDrop, Save to Files…).
private struct RecordsShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ vc: UIActivityViewController, context: Context) {}
}
