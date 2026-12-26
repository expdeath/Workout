package com.expdeath.coach.ui.screens

import android.util.Log
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.expdeath.coach.app.AppSheet
import com.expdeath.coach.app.AppState
import com.expdeath.coach.app.Screen
import com.expdeath.coach.models.JSONValue
import com.expdeath.coach.models.Plan
import com.expdeath.coach.models.SavedWorkout
import com.expdeath.coach.models.Session
import com.expdeath.coach.models.Workouts
import com.expdeath.coach.persistence.LocalStore
import com.expdeath.coach.stats.Calories
import com.expdeath.coach.stats.Dashboard
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.stats.Stats
import com.expdeath.coach.stats.fmt
import com.expdeath.coach.stats.nowMs
import com.expdeath.coach.stats.safe
import com.expdeath.coach.sync.Cloud
import com.expdeath.coach.ui.BigButton
import com.expdeath.coach.ui.CIconButton
import com.expdeath.coach.ui.CapsText
import com.expdeath.coach.ui.Caption
import com.expdeath.coach.ui.Chevron
import com.expdeath.coach.ui.CoachCard
import com.expdeath.coach.ui.CoachScreen
import com.expdeath.coach.ui.DayBody
import com.expdeath.coach.ui.ExercisePicture
import com.expdeath.coach.ui.Face
import com.expdeath.coach.ui.FitText
import com.expdeath.coach.ui.IconLabel
import com.expdeath.coach.ui.IconStat
import com.expdeath.coach.ui.IconWell
import com.expdeath.coach.ui.LaunchTile
import com.expdeath.coach.ui.LocalTabBarSpace
import com.expdeath.coach.ui.MuscleMap
import com.expdeath.coach.ui.Pic
import com.expdeath.coach.ui.QuickCardioSheet
import com.expdeath.coach.ui.Ring
import com.expdeath.coach.ui.RoundIconButton
import com.expdeath.coach.ui.Sparkline
import com.expdeath.coach.ui.T
import com.expdeath.coach.ui.TabHeader
import com.expdeath.coach.ui.Theme
import com.expdeath.coach.ui.WorkoutCard
import com.expdeath.coach.ui.activityIcon
import com.expdeath.coach.ui.effortMood
import com.expdeath.coach.ui.moodColor
import com.expdeath.coach.ui.panel
import com.expdeath.coach.ui.sf
import com.expdeath.coach.ui.tap
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

fun toneColor(t: Dashboard.Tone): Color = when (t) {
    Dashboard.Tone.Good -> Theme.green
    Dashboard.Tone.Ok -> Theme.amberText
    Dashboard.Tone.Low -> Theme.red
}

fun toneMood(t: Dashboard.Tone): Double = when (t) {
    Dashboard.Tone.Good -> 1.0
    Dashboard.Tone.Ok -> 0.0
    Dashboard.Tone.Low -> -1.0
}

/** 12400 → "12.4k" */
fun kgShort(kg: Int): String = if (kg >= 1000) fmt("%.1fk", kg / 1000.0).replace(".0k", "k") else "$kg"

/** Ports Home.jsx — the Today tab: readiness, this week's numbers, the start
 *  button, quick launchers, today's plan, the week and the coach's notes. */
@Composable
fun HomeScreen(app: AppState) {
    val scope = rememberCoroutineScope()
    var quickKind by remember { mutableStateOf<String?>(null) }
    // the recovery note: null = open by itself when it says to go easier
    var noteOpen by remember { mutableStateOf<Boolean?>(null) }
    val target = Dashboard.weeklyTarget(LocalStore.backup.aiSettings)
    val health = LocalStore.backup.health
    val today = Helpers.todayStr()
    // health rows change in place (today's row fills in), so they're part of the key
    val healthKey = "$today|${health.size}|${health.lastOrNull().hashCode()}"
    val week = app.memo("home-week|$target|$today") { Stats.weekStats(it, target) }
    val kcal = app.memo("home-kcal|$healthKey") { Calories.stats(it, Calories.latestBodyWeightKg(health)).thisWeek }
    val readiness = app.memo("home-readiness|$healthKey") { Dashboard.readiness(it, health) }
    val doneToday = app.todayPlan?.finished == true
    val inProgress = app.todayPlan?.finished == false
    // dismissing today's recovery note is account state, so every device hides it
    val dismissed = Cloud.stateValue("noticeDismissed")?.string == today
    val showNote = readiness != null && (noteOpen ?: (readiness.tone == Dashboard.Tone.Low && !dismissed))

    fun setNote(open: Boolean) {
        noteOpen = open
        if (!open && readiness?.tone == Dashboard.Tone.Low && !dismissed) Cloud.setState("noticeDismissed", JSONValue.Str(today))
    }

    LaunchedEffect(Unit) { app.maybeSyncOnForeground() }

    CoachScreen {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp + LocalTabBarSpace.current),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            TabHeader(app, "Today")
            Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Glance(readiness, week.thisWeek, target, week.streak, kcal) { setNote(!showNote) }
                if (showNote) Note(readiness!!) { setNote(false) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton(
                    if (inProgress) "Resume ${app.todayPlan?.plan?.sessionType ?: ""}" else if (doneToday) "Plan another session" else "Start workout",
                    Modifier.weight(1f), icon = "play.fill",
                ) {
                    if (inProgress) app.screen = Screen.Workout
                    // nothing to run without the coach yet: offer it
                    else if (!Cloud.aiReady && Workouts.list().none { !it.isAddOn }) app.sheet = AppSheet.Pro
                    else scope.launch {
                        app.ci = app.prepareCheckin()
                        app.error = ""
                        app.screen = Screen.CheckIn
                    }
                }
                if (!inProgress) RoundIconButton("forward.fill", "Quick start, skipping the check-in", 56.dp, word = "Quick") {
                    scope.launch {
                        val checkin = app.prepareCheckin()
                        app.ci = checkin
                        LocalStore.logEvent("quick_start")
                        app.generateWorkout(checkin.copy(notes = "Quick start — assumed a normal day."))
                    }
                }
            }
            // log something you did, in a few taps; + is any past workout
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((kind, icon, word) in listOf(Triple("run", "figure.run", "Run"), Triple("cycle", "bicycle", "Ride"), Triple("walk", "figure.walk", "Walk"), Triple("hike", "figure.hiking", "Hike"))) {
                    LaunchTile(icon, word, tint = Theme.green, modifier = Modifier.weight(1f)) { quickKind = kind }
                }
                LaunchTile("plus", "Log past", "Log a past workout", modifier = Modifier.weight(1f)) { app.screen = Screen.AddPast }
            }
            Focus(app)
            WeekStrip(app)
            Highlights(app)
            app.monthlyReport?.takeIf { nowMs() - it.at < 10 * 86400 * 1000.0 }?.let { Review("Monthly report", "calendar", it.sum.count, it.text) }
            app.weeklyReview?.takeIf { nowMs() - it.at < 7 * 86400 * 1000.0 }?.let { Review("Weekly review", "text.magnifyingglass", it.count, it.text) }
            // sync status lives in Settings; Today only speaks up when it fails
            app.syncInfo?.takeIf { it.state == "error" }?.let { IconLabel("exclamationmark.icloud", "Sync error — ${it.message ?: ""}", Theme.red, Theme.meta(12.5f)) }
        }
    }
    quickKind?.let { kind ->
        QuickCardioSheet(kind, onDismiss = { quickKind = null }) { k, time, dist, rpe, date -> app.logQuickCardio(k, time, dist, rpe, date) }
    }
}

// ── At a glance ─────────────────────────────────────────────────────

/** How you are and how the week is going, as pictures. The face opens the
 *  reason behind it. */
@Composable
private fun Glance(r: Dashboard.Readiness?, sessions: Int, target: Int, streak: Int, kcal: Int, onWhy: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (r != null) GlanceTile(r.label, "Recovery", "Recovery", toneColor(r.tone), onWhy) { Face(toneMood(r.tone), 40.dp) }
        val met = sessions >= target
        GlanceTile("$sessions/$target", "Sessions this week", "This week", if (met) Theme.green else Theme.text) {
            Ring(sessions.toDouble() / maxOf(target, 1), if (met) Theme.green else Theme.amber, 42.dp) {
                Icon(sf("dumbbell.fill"), null, tint = if (met) Theme.green else Theme.amberText, modifier = Modifier.size(18.dp))
            }
        }
        GlanceTile("$streak wk", "Streak", "Streak") { Icon(sf("flame.fill"), null, tint = if (streak > 0) Theme.amber else Theme.dim, modifier = Modifier.size(34.dp)) }
        GlanceTile(if (kcal >= 10000) "${kcal / 1000}k" else "$kcal", "Active calories this week", "Calories") {
            Icon(sf("bolt.heart.fill"), null, tint = if (kcal > 0) Theme.green else Theme.dim, modifier = Modifier.size(34.dp))
        }
    }
}

@Composable
private fun RowScope.GlanceTile(value: String, label: String, word: String, color: Color = Theme.text, onClick: (() -> Unit)? = null, picture: @Composable () -> Unit) {
    Column(
        Modifier.weight(1f).panel().then(if (onClick != null) Modifier.clickable(onClickLabel = "Show why", onClick = onClick).semantics { contentDescription = "$label: $value" } else Modifier.clearAndSetSemantics { contentDescription = "$label: $value" })
            .padding(vertical = 9.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(Modifier.height(44.dp), contentAlignment = Alignment.Center) { picture() }
        FitText(value, Theme.head(17f, FontWeight.Bold), color)
        Caption(word)
    }
}

@Composable
private fun Note(r: Dashboard.Readiness, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Theme.radius)).background(toneColor(r.tone).copy(alpha = 0.1f)).padding(start = 14.dp, top = 6.dp, bottom = 10.dp, end = 4.dp)) {
        Column(Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (r.tone == Dashboard.Tone.Low) CapsText("Go easier today", toneColor(r.tone), 12f)
            T(r.note, Theme.body(14f), Theme.textBody)
        }
        CIconButton("xmark", "Dismiss", size = 16.dp, onClick = onClose)
    }
}

// ── Today's workout ─────────────────────────────────────────────────

@Composable
private fun Focus(app: AppState) {
    val scope = rememberCoroutineScope()
    val library = @Composable { CIconButton("square.grid.2x2", "My workouts", word = "Library") { app.openWorkouts(Screen.Home) } }
    val t = app.todayPlan
    if (t != null) { PlanCard(app, t, library); return }
    val scheduled = Workouts.scheduledFor()
    val w = scheduled.sessions.firstOrNull()
    // no plan yet, but the library has a workout on today's weekday
    if (w != null) WorkoutCard(
        w.name, w.exercises.map { it.name } + scheduled.addOns.flatMap { a -> a.exercises.map { it.name } }, w.exercises,
        badges = {
            WorkoutBadges(w)
            for (a in scheduled.addOns) IconStat("plus.circle", a.name, "Plus")
        },
        corner = library,
    ) { RoundIconButton("play.fill", "Start ${w.name}", 52.dp, word = "Start") { scope.launch { app.startSavedWorkout(w.id) } } }
    // nothing planned: the muscles you've trained in the last 7 days
    else WorkoutCard("Last 7 days", app.memo("home-trained|${Helpers.todayStr()}") { h ->
        val from = Helpers.daysAgoStr(6)
        h.filter { it.date >= from }.flatMap { s -> s.plan.exercises.filterIndexed { i, _ -> s.log.safe(i).orEmpty().any { it.isLogged } }.map { it.name } }
    }, color = Theme.green, corner = library)
}

@Composable
private fun PlanCard(app: AppState, t: Session, library: @Composable () -> Unit) {
    val p = t.plan
    val total = t.log.sumOf { it.size }
    val done = t.log.sumOf { r -> r.count { it.done } }
    val open = { app.screen = Screen.Workout }
    Box(Modifier.tap { if (!t.finished) open() }) {
        WorkoutCard(
            p.title.ifEmpty { p.sessionType }, Dashboard.trained(t), color = if (t.finished) Theme.green else Theme.amber, sessionType = p.sessionType,
            badges = {
                if (t.finished) {
                    // what you really did, not what was planned
                    val d = Dashboard.done(t)
                    if (d.min > 0) IconStat("clock", Helpers.fmtKg(d.min), "Minutes", "min")
                    if (d.km > 0) IconStat("route", Helpers.fmtKg(d.km), "Distance", "km")
                    if (d.kg > 0) IconStat(Pic.VOLUME, "${kgShort(d.kg)} kg", "Lifted", "lifted")
                    if (d.rpe > 0) IconStat(Pic.EFFORT, "${d.rpe}", "RPE", "effort", moodColor(effortMood(d.rpe)))
                } else {
                    val load = Dashboard.projectedLoad(p, app.history)
                    if (p.estTimeMin > 0) IconStat("clock", "${p.estTimeMin}", "Minutes", "min")
                    if (load > 0) IconStat(Pic.VOLUME, "${kgShort(load)} kg", "Target load", "load")
                    Dashboard.averageRPE(p)?.let { IconStat(Pic.EFFORT, Helpers.fmtKg(it), "RPE", "effort") }
                }
            },
            corner = library,
        ) {
            if (t.finished) Icon(sf("checkmark.seal.fill"), "Completed", tint = Theme.green, modifier = Modifier.size(40.dp))
            else Ring(if (total > 0) done.toDouble() / total else 0.0, size = 60.dp) {
                RoundIconButton("play.fill", if (done > 0) "Resume, $done of $total sets done" else "Open today's workout", 48.dp, word = "Open", onClick = open)
            }
        }
    }
}

// ── This week, day by day ───────────────────────────────────────────

/** Mon–Sun: green is what you trained, amber what's planned from today on. A
 *  trained day opens its session, a planned one your workouts. */
@Composable
private fun WeekStrip(app: AppState) {
    val saved = Workouts.list()
    if (app.history.isEmpty() && saved.none { !it.isAddOn && it.days.isNotEmpty() }) return
    val today = LocalDate.now(Helpers.zone)
    val monday = today.minusDays(today.dayOfWeek.value - 1L)
    Row(Modifier.fillMaxWidth().panel().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 0..6) {
            val date = monday.plusDays(i.toLong())
            val iso = date.toString()
            WeekDay(app, date, date == today, app.history.filter { it.date == iso }, if (date >= today) Workouts.scheduledFor(iso, saved).sessions else emptyList())
        }
    }
}

@Composable
private fun RowScope.WeekDay(app: AppState, date: LocalDate, isToday: Boolean, trained: List<Session>, planned: List<SavedWorkout>) {
    val done = trained.isNotEmpty()
    val names = if (done) trained.flatMap { Dashboard.trained(it) } else planned.flatMap { w -> w.exercises.map { it.name } }
    val color = if (done) Theme.green else Theme.amber
    val what = if (done) "trained " + trained.joinToString(", ") { it.plan.sessionType } else if (planned.isEmpty()) "nothing planned" else "planned " + planned.joinToString(", ") { it.name }
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(Theme.radiusSm)).background(if (isToday) Theme.amberBg else Color.Transparent)
            .clickable(enabled = names.isNotEmpty()) {
                val s = trained.lastOrNull()
                if (s != null) { app.detailSession = s; app.screen = Screen.HistoryDetail } else app.openWorkouts(Screen.Home)
            }
            .semantics { contentDescription = "${date.format(DateTimeFormatter.ofPattern("EEEE"))}: $what" }.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CapsText(date.format(DateTimeFormatter.ofPattern("EEEEE")), if (isToday) Theme.amberText else Theme.muted, 12f)
        Box(Modifier.height(56.dp), contentAlignment = Alignment.Center) {
            // a run or a stretch lights no muscles: show the activity
            if (names.isNotEmpty() && MuscleMap.ofSession(names).main.isEmpty()) Icon(sf(activityIcon(names[0], trained.firstOrNull()?.plan?.sessionType)), null, tint = color, modifier = Modifier.size(30.dp))
            else DayBody(names, 56.dp, color)
        }
        Caption(
            if (done) trained.last().plan.sessionType else planned.firstOrNull()?.name ?: if (date <= LocalDate.now(Helpers.zone)) "–" else "Rest",
            if (done) Theme.green else if (planned.isEmpty()) Theme.dim else Theme.amberText, 10.5f,
        )
    }
}

// ── Highlights ──────────────────────────────────────────────────────

/** The lift that went up most in the last 30 days, and the milestone closest
 *  to done. Each opens its place in Records. */
@Composable
private fun Highlights(app: AppState) {
    if (app.history.isEmpty()) return
    val best = app.memo("home-best|${Helpers.todayStr()}") { h ->
        Stats.progressions(h, 30).firstOrNull()?.let { p -> p to Stats.exerciseSeries(h).firstOrNull { it.name == p.name }?.points.orEmpty().takeLast(12).map { it.w } }
    }
    val next = app.memo("home-next|${Helpers.todayStr()}") { Dashboard.nextBenchmark(it) }
    if (best == null && next == null) return
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        best?.let { (lift, trend) ->
            val gain = "+${Helpers.fmtKg(lift.to - lift.from)} kg"
            Highlight("${lift.name}: up $gain in 30 days", { app.openRecord(lift.name) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExercisePicture(lift.name, size = 46.dp)
                    Sparkline(trend, modifier = Modifier.weight(1f).height(40.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    T(gain, Theme.head(20f, FontWeight.Bold), Theme.green, maxLines = 1)
                    Caption("in 30 days")
                }
                T(lift.name, Theme.meta(12.5f), Theme.muted, maxLines = 1)
            }
        }
        next?.let { m ->
            Highlight("Next milestone, ${m.title}: ${m.value} of ${m.goal}", { app.screen = Screen.Records }) {
                val ring = @Composable { Ring(m.value.toDouble() / maxOf(m.goal, 1), size = 46.dp) { Icon(sf(m.icon), null, tint = Theme.amberText, modifier = Modifier.size(20.dp)) } }
                val count = @Composable { T("${m.value}/${m.goal}", Theme.head(20f, FontWeight.Bold), Theme.amberText, maxLines = 1) }
                if (best != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { ring(); Caption("Next medal", size = 13f) }
                    count()
                    T(m.title, Theme.meta(12.5f), Theme.muted, maxLines = 1)
                } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { // on its own: one line across
                    ring()
                    T(m.title, Theme.meta(12.5f), Theme.muted, Modifier.weight(1f), maxLines = 1)
                    count()
                }
            }
        }
    }
}

@Composable
private fun RowScope.Highlight(spoken: String, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.weight(1f).fillMaxHeight().panel().clickable(onClick = onClick).semantics { contentDescription = spoken }.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), content = content,
    )
}

// ── Reviews ─────────────────────────────────────────────────────────

/** The coach's report, folded to one line until you want to read it. */
@Composable
private fun Review(title: String, icon: String, count: Int, text: String) {
    var open by remember { mutableStateOf(false) }
    CoachCard(Modifier.animateContentSize(), padding = 12.dp) {
        Row(Modifier.tap { open = !open }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconWell(icon)
            T(title, Theme.body(16f, FontWeight.Medium), modifier = Modifier.weight(1f), maxLines = 1)
            IconStat("dumbbell.fill", "$count", "Sessions", "sessions")
            Chevron(open, Theme.dim)
        }
        if (open) SelectionContainer { T(text, Theme.body(14.5f), Theme.textBody) }
    }
}

/** The exercises of a saved workout as compact rows, each with its picture. */
@Composable
fun ExerciseSummary(exercises: List<SavedWorkout.Exercise>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (e in exercises) {
            Row(Modifier.clip(RoundedCornerShape(Theme.radiusSm)).background(Theme.bgPill).padding(start = 5.dp, end = 10.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ExercisePicture(e.name, size = 36.dp)
                T(e.name, Theme.body(14f), modifier = Modifier.weight(1f), maxLines = 1)
                CapsText("${e.sets} × ${e.reps}${if (e.weight.isEmpty()) "" else " · ${e.weight}"}", Theme.amberText, 13f)
            }
        }
    }
}
