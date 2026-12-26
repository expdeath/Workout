package com.expdeath.coach.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.expdeath.coach.app.AppState
import com.expdeath.coach.models.HealthRow
import com.expdeath.coach.persistence.LocalStore
import com.expdeath.coach.stats.Calories
import com.expdeath.coach.stats.Dashboard
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.stats.Stats
import com.expdeath.coach.stats.rounded
import com.expdeath.coach.ui.BarChartView
import com.expdeath.coach.ui.Body
import com.expdeath.coach.ui.BodyPair
import com.expdeath.coach.ui.BodySpot
import com.expdeath.coach.ui.CapsText
import com.expdeath.coach.ui.Caption
import com.expdeath.coach.ui.CardLabel
import com.expdeath.coach.ui.ChartPoint
import com.expdeath.coach.ui.Chip
import com.expdeath.coach.ui.CoachCard
import com.expdeath.coach.ui.CoachScreen
import com.expdeath.coach.ui.ExercisePicture
import com.expdeath.coach.ui.Face
import com.expdeath.coach.ui.Fill
import com.expdeath.coach.ui.IconLabel
import com.expdeath.coach.ui.InfoButton
import com.expdeath.coach.ui.LineChartView
import com.expdeath.coach.ui.LocalTabBarSpace
import com.expdeath.coach.ui.MuscleMap
import com.expdeath.coach.ui.Pic
import com.expdeath.coach.ui.ProgressLine
import com.expdeath.coach.ui.Ring
import com.expdeath.coach.ui.SegmentedTabs
import com.expdeath.coach.ui.T
import com.expdeath.coach.ui.TabHeader
import com.expdeath.coach.ui.Theme
import com.expdeath.coach.ui.Title
import com.expdeath.coach.ui.TrainingHeatmapView
import com.expdeath.coach.ui.panel
import com.expdeath.coach.ui.sf
import kotlin.math.abs

private data class RecMode(val key: String, val label: String, val points: List<ChartPoint>, val unit: String, val color: Color, val desc: String)

/** Ports Progress.jsx — a range switch (8 weeks · 3 months · year) over the
 *  summary, consistency heatmap, lift progression, weekly training, muscle
 *  balance, goals and recovery (HRV / RHR / sleep / body weight). */
@Composable
fun ProgressScreen(app: AppState) {
    var range by remember { mutableStateOf("8w") }
    var exName by remember { mutableStateOf("") }
    var exMetric by remember { mutableStateOf("w") } // w = best set weight · e = est. 1RM
    var weekMode by remember { mutableStateOf("volume") }
    var recMode by remember { mutableStateOf("hrv") }

    val days = when (range) { "8w" -> 56; "3m" -> 91; else -> 364 }
    val weeks = days / 7
    val all = app.history
    val today = Helpers.todayStr()
    val start = Helpers.daysAgoStr(days - 1)
    val rows = LocalStore.backup.health
    val health = remember(rows.size, rows.lastOrNull(), start) { rows.sortedBy { it.date } }
    val recModes = remember(health, start) { recoveryModes(health.filter { it.date >= start }).filter { it.points.size >= 2 } }
    val settings = LocalStore.backup.aiSettings
    val target = Dashboard.weeklyTarget(settings)

    CoachScreen {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp + LocalTabBarSpace.current), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            TabHeader(app, "Progress")
            SegmentedTabs(listOf("8w" to "8 Weeks", "3m" to "3 Months", "1y" to "Year"), range) { range = it }
            if (all.size < 2 && recModes.isEmpty()) {
                T("Log two sessions to unlock charts.", Theme.body(15f), Theme.muted, Modifier.fillMaxWidth().padding(top = 60.dp), align = TextAlign.Center)
            } else {
                Summary(
                    app.memo("prog-sum|$days|$today") { Dashboard.rangeSummary(it, days, Calories.latestBodyWeightKg(rows)) },
                    app.memo("prog-streak|$target|$today") { Stats.weekStats(it, target).streak },
                )
                Consistency(
                    app.memo("prog-pct|$weeks|$target|$today") { Dashboard.compliance(it, weeks, target) }, target,
                    app.memo("prog-days") { h -> HashMap<String, Int>().apply { for (s in h) merge(s.date, Stats.sessionVolume(s), Int::plus) } }, weeks,
                )
                ExerciseCard(app.memo("prog-lifts|$start") { h -> Stats.exerciseSeries(h.filter { it.date >= start }).filter { it.points.size >= 2 }.take(10) }, exName, { exName = it }, exMetric) { exMetric = it }
                WeeklyCard(app.memo("prog-weeks|$weeks|$today") { Stats.weeklyBuckets(it, minOf(weeks, 12)) }, weekMode) { weekMode = it }
                BalanceCard(app.memo("prog-balance|$today") { Stats.muscleBalance(it) })
                GoalsCard(app.memo("prog-goals|${settings.goals}") { Stats.goalProgress(it, settings.goals) })
                if (recModes.isNotEmpty()) RecoveryCard(recModes, recMode, { recMode = it }, app.memo("prog-ready|$today|${rows.size}|${rows.lastOrNull().hashCode()}") { Dashboard.readiness(it, health) })
                else IconLabel("heart.text.square", "Needs 2 days of Health data", Theme.muted, Theme.body(13.5f))
            }
        }
    }
}

@Composable
private fun Summary(r: Dashboard.RangeSummary, streak: Int) {
    Row(Modifier.fillMaxWidth().panel().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        SummaryCol("dumbbell.fill", "Sessions", "${r.sessions}", Dashboard.deltaPercent(r.sessions, r.prevSessions))
        Box(Modifier.width(1.dp).height(52.dp).background(Theme.border))
        SummaryCol(Pic.VOLUME, "Volume", if (r.volume >= 10000) "${r.volume / 1000} t" else "${Helpers.fmtKg(r.volume / 1000.0)} t")
        Box(Modifier.width(1.dp).height(52.dp).background(Theme.border))
        SummaryCol("flame.fill", "Streak", "$streak wk")
    }
}

@Composable
private fun RowScope.SummaryCol(icon: String, label: String, value: String, delta: Int? = null) {
    val spoken = "$label: $value" + (delta?.let { ", ${if (it >= 0) "up" else "down"} ${abs(it)} percent" } ?: "")
    Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = spoken }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(sf(icon), null, tint = Theme.amberText, modifier = Modifier.size(24.dp))
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            T(value, Theme.head(26f, FontWeight.Bold), maxLines = 1)
            if (delta != null) T("${if (delta >= 0) "+" else "−"}${abs(delta)}%", Theme.head(13f, FontWeight.Bold), if (delta >= 0) Theme.green else Theme.red, Modifier.padding(bottom = 4.dp), maxLines = 1)
        }
        Caption(label, size = 12f)
    }
}

@Composable
private fun Consistency(pct: Int, target: Int, byDay: Map<String, Int>, weeks: Int) {
    CoachCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Title("Consistency", 22f, modifier = Modifier.weight(1f))
            Box(Modifier.clearAndSetSemantics { contentDescription = "$pct% of your target of $target sessions a week" }) {
                Ring(pct / 100.0, if (pct >= 80) Theme.green else Theme.amber, 46.dp) { T("$pct%", Theme.head(13f, FontWeight.Bold), maxLines = 1) }
            }
        }
        Box(Modifier.padding(vertical = 6.dp)) { TrainingHeatmapView(byDay, weeks) }
    }
}

@Composable
private fun ExerciseCard(chartable: List<Stats.ExerciseSeriesEntry>, exName: String, setEx: (String) -> Unit, exMetric: String, setMetric: (String) -> Unit) {
    if (chartable.isEmpty()) return
    val sel = chartable.firstOrNull { it.name == exName } ?: chartable[0]
    val e1 = sel.points.filter { it.e != null }
    val showE1 = e1.size >= 2
    val metric = if (exMetric == "e" && showE1) "e" else "w"
    val pts = if (metric == "e") e1 else sel.points
    val vals = pts.map { if (metric == "e") it.e ?: it.w else it.w }
    val latest = vals.lastOrNull() ?: 0.0
    val first = vals.firstOrNull() ?: 0.0
    val isPR = latest >= (vals.maxOrNull() ?: 0.0) && latest > first
    // with large text the name needs the whole line
    val below = LocalDensity.current.fontScale > 1.15f
    val metrics = @Composable {
        if (showE1) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Chip("Weight", metric == "w") { setMetric("w") }
            Chip("1RM", metric == "e") { setMetric("e") }
        }
    }
    CoachCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ExercisePicture(sel.name, size = 52.dp)
            Title(sel.name, 22f, modifier = Modifier.weight(1f))
            if (!below) metrics()
        }
        if (below) metrics()
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T(Helpers.fmtKg(latest), Theme.head(36f, FontWeight.Bold), Theme.amberText)
            CapsText("kg", Theme.amberText, 15f, Modifier.padding(bottom = 6.dp))
            val d = latest - first
            val tint = if (d >= 0) Theme.green else Theme.red
            Row(Modifier.padding(bottom = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(sf(if (d >= 0) "arrow.up.right" else "arrow.down.right"), null, tint = tint, modifier = Modifier.size(17.dp))
                T("${if (d >= 0) "+" else ""}${Helpers.fmtKg(d)}", Theme.head(16f, FontWeight.Bold), tint)
            }
            if (isPR) Row(Modifier.padding(bottom = 6.dp).clearAndSetSemantics { contentDescription = "New PR" }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(sf("trophy.fill"), null, tint = Theme.amberText, modifier = Modifier.size(17.dp))
                Caption("record", Theme.amberText, 12.5f)
            }
        }
        LineChartView(pts.map { ChartPoint(shortDate(it.date), if (metric == "e") it.e ?: it.w else it.w) }, "kg", Theme.amber, 170.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (s in chartable) Chip(s.name, s.name == sel.name) { setEx(s.name) }
        }
    }
}

@Composable
private fun WeeklyCard(buckets: List<Stats.WeeklyBucket>, mode: String, setMode: (String) -> Unit) {
    CoachCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CapsText("Weekly training", modifier = Modifier.weight(1f))
            Chip("Volume", mode == "volume") { setMode("volume") }
            Chip("Sessions", mode == "sessions") { setMode("sessions") }
        }
        if (mode == "volume") BarChartView(buckets.map { ChartPoint(shortDate(it.start), it.volume.toDouble()) }, "kg")
        else BarChartView(buckets.map { ChartPoint(shortDate(it.start), it.count.toDouble()) }, color = Theme.chartGreen)
    }
}

/** What you trained in the last two weeks, lit up on the body. */
@Composable
private fun BalanceCard(balance: List<Stats.MuscleBalanceEntry>) {
    if (balance.isEmpty()) return
    CoachCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CapsText("14 days", modifier = Modifier.weight(1f))
            InfoButton("Brighter = more sets in the last 14 days. Red = not trained for 10 days or more.", "What the colors mean")
        }
        val maxSets = maxOf(balance.maxOf { it.sets }, 1)
        val lit = HashMap<BodySpot, Color>()
        for (b in balance) {
            val c = if ((b.lastDaysAgo ?: 0) >= 10) Theme.red else if (b.sets == 0) Body.idle else lerp(Theme.bgInput, Theme.amber, 0.35f + 0.65f * b.sets / maxSets)
            for (spot in MuscleMap.ofGroup(b.group)) lit[spot] = c
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { BodyPair(lit, 220.dp, "Muscle balance") }
        for (b in balance) {
            val gap = (b.lastDaysAgo ?: 0) >= 10
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                T(b.group, Theme.body(13.5f), Theme.textBody, Modifier.width(84.dp), maxLines = 1)
                ProgressLine(maxOf(b.sets.toDouble() / maxSets, if (b.sets > 0) 0.06 else 0.0), if (gap) Theme.red else Theme.amber, 7.dp, Modifier.weight(1f))
                T(if (b.sets > 0) "${b.sets} sets" else "${b.lastDaysAgo?.toString() ?: "—"}d ago", Theme.meta(12.5f), if (gap) Theme.red else Theme.muted, Modifier.width(64.dp), maxLines = 1, align = TextAlign.End)
            }
        }
    }
}

@Composable
private fun GoalsCard(goals: List<Stats.GoalProgress>) {
    if (goals.isEmpty()) return
    CoachCard {
        CardLabel("Goals")
        for (g in goals) {
            Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(g.text, Theme.body(14f), modifier = Modifier.weight(1f))
                    if (g.target != null && g.current != null) T("${Helpers.fmtKg(g.current)} / ${Helpers.fmtKg(g.target)}${g.unit}", Theme.head(15f, FontWeight.Bold), Theme.amberText)
                }
                if (g.target != null && g.current != null && g.target > 0) ProgressLine(g.current / g.target, if (g.current >= g.target) Theme.green else Theme.amber, 7.dp)
            }
        }
    }
}

private fun recoveryModes(health: List<HealthRow>): List<RecMode> {
    fun pts(f: (HealthRow) -> Double?) = health.mapNotNull { h -> f(h)?.takeIf { it > 0 }?.let { ChartPoint(shortDate(h.date), it) } }
    return listOf(
        RecMode("hrv", "HRV", pts { it.hrv }, "ms", Theme.green, "Higher and steady is good."),
        RecMode("rhr", "Resting HR", pts { it.rhr }, "bpm", Theme.amber, "Lower and steady is good."),
        RecMode("sleep", "Sleep", pts { it.sleepH }, "h", Theme.green, "Under ~6h, the coach eases off."),
        RecMode("weight", "Body wt", pts { it.weightKg }, "kg", Theme.amber, "Watch the trend, not the day."),
    )
}

@Composable
private fun RecoveryCard(modes: List<RecMode>, recMode: String, setMode: (String) -> Unit, readiness: Dashboard.Readiness?) {
    val active = modes.firstOrNull { it.key == recMode } ?: modes[0]
    val latest = active.points.lastOrNull()?.value ?: 0.0
    val prior = active.points.dropLast(1).takeLast(7).map { it.value }
    val avg = if (prior.isEmpty()) null else prior.average()
    CoachCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(sf("heart.text.square"), null, tint = Theme.green, modifier = Modifier.size(20.dp))
            CapsText(active.label)
            InfoButton(active.desc)
            Fill()
            readiness?.let { r -> Box(Modifier.semantics { contentDescription = "Recovery: ${r.label}" }) { Face(toneMood(r.tone), 28.dp) } }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T(Helpers.fmtKg((latest * 10).rounded() / 10), Theme.head(38f, FontWeight.Bold))
            CapsText(active.unit, Theme.muted, 14f, Modifier.padding(bottom = 7.dp))
            Fill()
            if (avg != null) {
                val d = latest - avg
                CapsText("${if (d >= 0) "+" else ""}${Helpers.fmtKg((d * 10).rounded() / 10)}${active.unit} vs 7d avg", Theme.green, 11f, Modifier.padding(bottom = 8.dp))
            }
        }
        LineChartView(active.points, active.unit, active.color, 140.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (m in modes) Chip(m.label, m.key == active.key) { setMode(m.key) }
        }
    }
}
