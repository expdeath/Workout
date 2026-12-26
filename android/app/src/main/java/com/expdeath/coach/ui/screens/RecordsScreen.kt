package com.expdeath.coach.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.expdeath.coach.app.AppState
import com.expdeath.coach.models.JSONValue
import com.expdeath.coach.models.Session
import com.expdeath.coach.persistence.LocalStore
import com.expdeath.coach.stats.Dashboard
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.stats.Stats
import com.expdeath.coach.stats.fmt
import com.expdeath.coach.stats.rounded
import com.expdeath.coach.ui.CapsText
import com.expdeath.coach.ui.Caption
import com.expdeath.coach.ui.ChartPoint
import com.expdeath.coach.ui.Chevron
import com.expdeath.coach.ui.CoachCard
import com.expdeath.coach.ui.CoachScreen
import com.expdeath.coach.ui.ExercisePicture
import com.expdeath.coach.ui.FitText
import com.expdeath.coach.ui.HGap
import com.expdeath.coach.ui.IconStat
import com.expdeath.coach.ui.IconWell
import com.expdeath.coach.ui.LineChartView
import com.expdeath.coach.ui.LocalTabBarSpace
import com.expdeath.coach.ui.Pic
import com.expdeath.coach.ui.ProgressLine
import com.expdeath.coach.ui.Ring
import com.expdeath.coach.ui.RoundIconButton
import com.expdeath.coach.ui.SectionHead
import com.expdeath.coach.ui.T
import com.expdeath.coach.ui.TabHeader
import com.expdeath.coach.ui.Theme
import com.expdeath.coach.ui.exportsDir
import com.expdeath.coach.ui.panel
import com.expdeath.coach.ui.sf
import com.expdeath.coach.ui.shareFile
import com.expdeath.coach.ui.shareText
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** "2026-08-30" → "30/8", like the web's toLocaleDateString day/month. */
fun shortDate(iso: String): String = Helpers.parseDate(iso)?.let { "${it.dayOfMonth}/${it.monthValue}" } ?: iso

/** Ports Records.jsx — the honor roll (milestones unlocked), lifetime stats,
 *  the wall of medals, personal records (tap one for its est. 1RM trend) and
 *  the next benchmark in reach. */
@Composable
fun RecordsScreen(app: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var openEx by remember { mutableStateOf<String?>(null) }
    var showAll by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val rowY = remember { mutableStateMapOf<String, Float>() } // where each lift's row starts, in the scrolled content
    var contentY by remember { mutableFloatStateOf(0f) }

    val history = app.history
    // whole-history stats: recomputed only when the history changes
    val records = app.memo("records-prs") { h -> Stats.prRecords(h).filter { it.weight != null }.sortedByDescending { it.weight?.date ?: "" } }
    val series = app.memo("records-series") { Stats.exerciseSeries(it) }
    val totalVolume = app.memo("records-volume") { h -> h.sumOf { Stats.sessionVolume(it) } }
    val target = Dashboard.weeklyTarget(LocalStore.backup.aiSettings)
    val streak = app.memo("records-streak|$target|${Helpers.todayStr()}") { Stats.weekStats(it, target).streak }
    val milestones = app.memo("records-milestones") { Dashboard.milestones(it) }
    val medals = app.memo("records-medals") { Dashboard.keyMilestones(it) }
    val next = app.memo("records-next") { Dashboard.nextBenchmark(it) }
    val earned = milestones.count { it.earned }

    // opened from search or Today: open that lift's row and bring it into view
    LaunchedEffect(app.recordPick) {
        val pick = app.recordPick ?: return@LaunchedEffect
        if (System.currentTimeMillis() - pick.at > 5000) return@LaunchedEffect
        openEx = pick.name
        showAll = true
        kotlinx.coroutines.delay(350) // after the opened row has its full height
        rowY[pick.name.lowercase()]?.let { scroll.animateScrollTo(maxOf(0, it.toInt() - 300)) }
    }

    CoachScreen {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).onGloballyPositioned { contentY = it.positionInRoot().y }.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp + LocalTabBarSpace.current),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TabHeader(app, "Records")
            HonorRoll(earned, milestones.size, records.size, { shareText(ctx, shareRecordsText(history)) }) {
                scope.launch { try { shareFile(ctx, recordsCsv(history, exportsDir(ctx)), "text/csv") } catch (_: Exception) {} }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("dumbbell.fill", "Sessions", "${history.size}")
                StatTile(Pic.VOLUME, "Lifted", if (totalVolume >= 10000) "${(totalVolume / 1000.0).rounded().toInt()}" else fmt("%.1f", totalVolume / 1000.0), "t")
                StatTile("flame.fill", "Streak", "$streak", "wk")
            }
            // a wall of medals: lit once earned, a ring filling up until then
            Column(Modifier.fillMaxWidth().panel().padding(vertical = 14.dp, horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                for (row in medals.chunked(4)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (m in row) Medal(m)
                    repeat(4 - row.size) { Box(Modifier.weight(1f)) }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHead("Personal records", if (records.size > 6) (if (showAll) "Top 6" else "All PRs") else null) { showAll = !showAll }
                if (records.isEmpty()) T("Log a weight to set one.", Theme.body(14f), Theme.muted)
                for (r in if (showAll) records else records.take(6)) key(r.name) {
                    val id = r.name.lowercase()
                    val isOpen = openEx?.lowercase() == id
                    Box(Modifier.onGloballyPositioned { rowY[id] = it.positionInRoot().y - contentY }) {
                        RecordRow(r, if (isOpen) series.firstOrNull { it.name == r.name }?.points.orEmpty() else emptyList(), isOpen) { openEx = if (isOpen) null else r.name }
                    }
                }
            }
            next?.let { n ->
                Row(Modifier.fillMaxWidth().panel().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconWell(n.icon, Theme.amberText, 38.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        T(n.title, Theme.body(15f, FontWeight.Medium))
                        ProgressLine(n.value.toDouble() / maxOf(n.goal, 1))
                    }
                    T("${n.value}/${n.goal}", Theme.head(17f, FontWeight.Bold), Theme.amberText)
                }
            }
        }
    }
}

@Composable
private fun HonorRoll(earned: Int, total: Int, records: Int, onShare: () -> Unit, onExport: () -> Unit) {
    CoachCard(stroke = Theme.amber.copy(alpha = 0.35f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ring(earned.toDouble() / maxOf(total, 1), size = 76.dp, line = 6.dp) { Icon(sf("trophy.fill"), null, tint = Theme.amberText, modifier = Modifier.size(32.dp)) }
            HGap(16.dp)
            Column(
                Modifier.weight(1f).clearAndSetSemantics { contentDescription = "$earned of $total milestones, $records personal records" },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                T("$earned/$total", Theme.head(34f, FontWeight.Bold), maxLines = 1)
                Caption("medals", size = 13f)
                IconStat("medal.fill", "$records", "Personal records", "records", Theme.green, size = 16f)
            }
            RoundIconButton("square.and.arrow.up", "Share", 50.dp, word = "Share", onClick = onShare)
            HGap(8.dp)
            RoundIconButton("tablecells", "Export CSV", 50.dp, word = "CSV", onClick = onExport)
        }
    }
}

// ── Share / export (shareRecords / exportRecordsCsv in Records.jsx) ──

private fun shareRecordsText(history: List<Session>): String {
    val records = Stats.prRecords(history).filter { it.weight != null }.sortedByDescending { it.e1rm?.v ?: it.weight!!.w }
    val earned = Dashboard.milestones(history).filter { it.earned }
    val lines = mutableListOf("My training records — ${history.size} sessions, ${records.size} PRs, ${earned.size} milestones")
    lines += records.take(6).map { r ->
        "• ${r.name}: ${Helpers.fmtKg(r.weight!!.w)} kg × ${r.weight!!.reps.ifEmpty { "?" }}" + (r.e1rm?.let { " (est. 1RM ${Helpers.fmtKg(it.v)} kg)" } ?: "")
    }
    earned.lastOrNull()?.let { lines.add("Latest milestone: ${it.title}") }
    return lines.joinToString("\n")
}

private fun recordsCsv(history: List<Session>, dir: File): File {
    fun esc(v: String) = if (v.any { it == ',' || it == '"' || it == '\n' }) "\"${v.replace("\"", "\"\"")}\"" else v
    val rows = mutableListOf("Exercise,Muscle group,Best weight (kg),Reps,Best set date,Est. 1RM (kg),Est. 1RM date,Sets logged")
    for (r in Stats.prRecords(history)) {
        val w = r.weight ?: continue
        rows.add(listOf(r.name, Stats.muscleGroupOf(r.name), Helpers.fmtKg(w.w), w.reps, w.date, r.e1rm?.let { Helpers.fmtKg(it.v) } ?: "", r.e1rm?.date ?: "", "${r.count}").joinToString(",") { esc(it) })
    }
    val f = File(dir, "coach-records-${Helpers.todayStr()}.csv")
    f.writeText(rows.joinToString("\n"))
    LocalStore.logEvent("records_exported", mapOf("records" to JSONValue.Num((rows.size - 1).toDouble())))
    return f
}

@Composable
private fun RowScope.Medal(m: Dashboard.Milestone) {
    Column(
        Modifier.weight(1f).clearAndSetSemantics { contentDescription = "${m.title}: ${if (m.earned) "earned" else "${m.value} of ${m.goal}"}" },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Ring(if (m.earned) 1.0 else m.value.toDouble() / maxOf(m.goal, 1), if (m.earned) Theme.amber else Theme.amber.copy(alpha = 0.5f), 56.dp, 3.dp) {
            Icon(sf(m.icon), null, tint = if (m.earned) Theme.amberText else Theme.dim, modifier = Modifier.size(24.dp))
        }
        FitText(m.title, Theme.meta(12f, FontWeight.Medium), if (m.earned) Theme.text else Theme.muted, align = TextAlign.Center)
    }
}

@Composable
private fun RecordRow(r: Stats.ExercisePR, points: List<Stats.ExercisePoint>, isOpen: Boolean, onTap: () -> Unit) {
    val isNew = (r.weight?.date ?: "") >= Helpers.daysAgoStr(6)
    Column(Modifier.fillMaxWidth().panel().clickable(onClick = onTap).padding(12.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box {
                ExercisePicture(r.name, size = 46.dp)
                if (isNew) Icon(sf("star.fill"), "New", tint = Theme.amberText, modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(13.dp))
            }
            T(r.name, Theme.body(15f, FontWeight.Medium), modifier = Modifier.weight(1f), maxLines = 2)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                T(Helpers.fmtKg(r.weight!!.w), Theme.head(22f, FontWeight.Bold), Theme.amberText, maxLines = 1)
                CapsText("kg × ${r.weight!!.reps.ifEmpty { "?" }}", Theme.muted, 11f, Modifier.padding(bottom = 3.dp))
            }
            Chevron(isOpen, Theme.dim, 16.dp)
        }
        if (isOpen) {
            r.e1rm?.let { T("1RM ≈ ${Helpers.fmtKg(it.v)} kg", Theme.head(16f, FontWeight.Bold), Theme.muted) }
            if (points.size >= 2) LineChartView(points.map { ChartPoint(shortDate(it.date), it.e ?: it.w) }, "kg", height = 150.dp)
            else T("One more session unlocks the trend.", Theme.meta(13f), Theme.dim)
        }
    }
}

/** A picture and a number (TalkBack reads what it counts). */
@Composable
fun RowScope.StatTile(icon: String, label: String, value: String, unit: String = "") {
    Column(
        Modifier.weight(1f).panel().clearAndSetSemantics { contentDescription = "$label: $value $unit" }.padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(sf(icon), null, tint = Theme.amberText, modifier = Modifier.size(24.dp))
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            T(value, Theme.head(26f, FontWeight.Bold), maxLines = 1)
            if (unit.isNotEmpty()) CapsText(unit, Theme.muted, 12f, Modifier.padding(bottom = 4.dp))
        }
        Caption(label, size = 12f)
    }
}
