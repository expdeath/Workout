package com.expdeath.coach.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.expdeath.coach.ai.Gemini
import com.expdeath.coach.app.AppState
import com.expdeath.coach.app.Screen
import com.expdeath.coach.models.FinishInfo
import com.expdeath.coach.models.Session
import com.expdeath.coach.models.SetLog
import com.expdeath.coach.models.parseDouble
import com.expdeath.coach.persistence.LocalStore
import com.expdeath.coach.stats.Calories
import com.expdeath.coach.stats.Dashboard
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.stats.Stats
import com.expdeath.coach.stats.formatted
import com.expdeath.coach.ui.BigButton
import com.expdeath.coach.ui.CapsText
import com.expdeath.coach.ui.Caption
import com.expdeath.coach.ui.ChatBubble
import com.expdeath.coach.ui.ChatInputRow
import com.expdeath.coach.ui.Chevron
import com.expdeath.coach.ui.CoachCard
import com.expdeath.coach.ui.CoachScreen
import com.expdeath.coach.ui.CoachTextField
import com.expdeath.coach.ui.ConfirmDialog
import com.expdeath.coach.ui.EffortSlider
import com.expdeath.coach.ui.ErrorBox
import com.expdeath.coach.ui.ExercisePicture
import com.expdeath.coach.ui.ExpandableText
import com.expdeath.coach.ui.Fill
import com.expdeath.coach.ui.Glass
import com.expdeath.coach.ui.HGap
import com.expdeath.coach.ui.Hairline
import com.expdeath.coach.ui.IconLabel
import com.expdeath.coach.ui.IconStat
import com.expdeath.coach.ui.IconWell
import com.expdeath.coach.ui.LocalTabBarSpace
import com.expdeath.coach.ui.MoreMenu
import com.expdeath.coach.ui.Pic
import com.expdeath.coach.ui.ProgressLine
import com.expdeath.coach.ui.RoundIconButton
import com.expdeath.coach.ui.ScreenHeader
import com.expdeath.coach.ui.SessionPicture
import com.expdeath.coach.ui.SetField
import com.expdeath.coach.ui.T
import com.expdeath.coach.ui.TabHeader
import com.expdeath.coach.ui.TextButtonC
import com.expdeath.coach.ui.Theme
import com.expdeath.coach.ui.VGap
import com.expdeath.coach.ui.Wrap
import com.expdeath.coach.ui.activityIcon
import com.expdeath.coach.ui.effortMood
import com.expdeath.coach.ui.moodColor
import com.expdeath.coach.ui.sf
import com.expdeath.coach.ui.tap
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.launch

/** Every exercise in it is logged as time/distance (quick cardio, a run…). */
fun isCardioSession(h: Session): Boolean =
    h.plan.exercises.isNotEmpty() && h.plan.exercises.all { Stats.logMode(it.name, h.plan.sessionType) == "cardio" }

/** 24kg×11 → "24kg × 11"; a tick-off set → "✓" */
fun setShort(s: SetLog): String =
    if (s.weight.isNotEmpty() || s.reps.isNotEmpty()) "${if (s.weight.isEmpty()) "—" else s.weight + "kg"} × ${s.reps.ifEmpty { "?" }}" else s.formatted

/** Same wording as the web chats. */
fun chatError(e: Exception): String {
    val m = e.message ?: ""
    return if (Regex("status|empty", RegexOption.IGNORE_CASE).containsMatchIn(m)) "The coach didn’t answer — check your API key in Settings, then try again."
    else m.ifEmpty { "The coach is unreachable — try again." }
}

/** Ports History.jsx — every logged session, newest first. Tap → detail;
 *  ⋯ → edit sets & notes in place, or delete for good. */
@Composable
fun HistoryScreen(app: AppState) {
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf<Session?>(null) }
    var draft by remember { mutableStateOf<Session?>(null) }
    var filter by remember { mutableStateOf("all") }
    var weekOffset by remember { mutableIntStateOf(0) }
    var day by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf<Set<String>?>(null) }

    val target = Dashboard.weeklyTarget(LocalStore.backup.aiSettings)
    val shown = app.memo("log|$filter|$day") { all -> all.asReversed().filter { h -> (day == null || h.date == day) && (filter == "all" || (filter == "cardio") == isCardioSession(h)) } }
    // the three newest sessions start expanded; older ones are folded
    val open = expanded ?: app.history.takeLast(3).map { it.id }.toSet()
    val weekStart = LocalDate.parse(Stats.mondayOf(Helpers.todayStr())).plusWeeks(weekOffset.toLong())

    CoachScreen {
        TabHeader(app, "Log", reserve = false)
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + Glass.topBarHeight + 4.dp
        // lazy: a year of sessions only builds the cards on screen
        LazyColumn(
            Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top, bottom = 24.dp + LocalTabBarSpace.current),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "month") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CapsText(weekStart.format(DateTimeFormatter.ofPattern("MMMM yyyy")), Theme.amberText, 15f)
                    Fill()
                    RoundIconButton("plus", "Add past workout", 48.dp, word = "Add") { app.screen = Screen.AddPast }
                }
            }
            item(key = "week") {
                WeekPicker(app.memo("log-dates") { all -> all.map { it.date }.toSet() }, weekStart, day, weekOffset < 0, { day = it }) { weekOffset = minOf(weekOffset + it, 0) }
            }
            item(key = "target") { WeeklyTarget(app.memo("log-week|$target|${Helpers.todayStr()}") { Stats.weekStats(it, target).thisWeek }, target) }
            item(key = "filters") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip("All", null, filter == "all") { filter = "all" }
                    FilterChip("Strength", "dumbbell.fill", filter == "strength") { filter = "strength" }
                    FilterChip("Cardio", "figure.run", filter == "cardio") { filter = "cardio" }
                    Fill()
                    if (day != null) RoundIconButton("calendar.badge.minus", "Show every day", 36.dp, Theme.muted) { day = null }
                }
            }
            if (shown.isEmpty()) item(key = "none") {
                T(if (app.history.isEmpty()) "Nothing logged yet." else "No sessions here.", Theme.body(15f), Theme.muted, Modifier.fillMaxWidth().padding(top = 40.dp), align = TextAlign.Center)
            }
            items(shown, key = { it.id }) { h ->
                val d = draft
                val onOpen = { app.detailSession = h; app.screen = Screen.HistoryDetail }
                val menu = @Composable { MoreMenu("Session options", listOf(Triple("Edit", "pencil") { draft = h }, Triple("Delete", "trash") { deleting = h }), dangerLast = true) }
                if (d != null && d.id == h.id) EditCard(d, onChange = { draft = it }, onCancel = { draft = null }) {
                    // only what this form edits, onto the latest copy — a debrief or
                    // another device's change that arrived while editing must survive
                    val latest = (LocalStore.backup.sessions.firstOrNull { it.id == d.id } ?: d).copy(log = d.log, fin = d.fin)
                    scope.launch { app.updateSession(latest) }
                    draft = null
                }
                else if (isCardioSession(h)) CardioCard(h, onOpen, menu)
                else SessionCard(h, h.id in open, { expanded = if (h.id in open) open - h.id else open + h.id }, onOpen, menu)
            }
        }
    }
    deleting?.let { h ->
        ConfirmDialog("Delete ${h.plan.sessionType} · ${Helpers.fmtDate(h.date)}?", "Delete", { deleting = null }, "Gone from your log and stats, for good.") { scope.launch { app.deleteSession(h) } }
    }
}

/** Mon–Sun with a dot on the days you trained; tap a day to see only it. */
@Composable
private fun WeekPicker(dates: Set<String>, weekStart: LocalDate, day: String?, canGoOn: Boolean, onDay: (String?) -> Unit, onWeek: (Int) -> Unit) {
    val today = Helpers.todayStr()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Theme.radius)).background(Theme.bgCard).padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 26.dp, height = 48.dp).clickable { onWeek(-1) }.semantics { contentDescription = "Previous week" }, contentAlignment = Alignment.Center) {
            Icon(sf("chevron.left"), null, tint = Theme.dim)
        }
        for (i in 0 until 7) {
            val d = weekStart.plusDays(i.toLong())
            val iso = d.toString()
            val on = day == iso
            val future = iso > today
            Column(
                Modifier.weight(1f).alpha(if (future) 0.35f else 1f).clickable(enabled = !future) { onDay(if (on) null else iso) }
                    .semantics { contentDescription = d.format(DateTimeFormatter.ofPattern("EEEE d MMMM")) + if (iso in dates) ", trained" else ""; selected = on },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                CapsText(d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Theme.dim, 11f)
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(if (on) Theme.amber else Color.Transparent)
                        .border(1.dp, if (iso == today && !on) Theme.amber.copy(alpha = 0.6f) else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { T("${d.dayOfMonth}", Theme.head(18f, FontWeight.Bold), if (on) Theme.onAmber else if (iso == today) Theme.amberText else Theme.textBody, maxLines = 1) }
                Box(Modifier.size(5.dp).clip(CircleShape).background(if (iso in dates) Theme.amber else Color.Transparent))
            }
        }
        Box(Modifier.size(width = 26.dp, height = 48.dp).then(if (canGoOn) Modifier.clickable { onWeek(1) }.semantics { contentDescription = "Next week" } else Modifier), contentAlignment = Alignment.Center) {
            Icon(sf("chevron.right"), null, tint = if (canGoOn) Theme.dim else Color.Transparent)
        }
    }
}

/** This week against your target: a bar and 2/3. */
@Composable
private fun WeeklyTarget(done: Int, target: Int) {
    val hit = done >= target
    Row(
        Modifier.padding(horizontal = 4.dp, vertical = 2.dp).clearAndSetSemantics { contentDescription = "Weekly target: $done of $target sessions" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(sf(if (hit) "checkmark.seal.fill" else "target"), null, tint = if (hit) Theme.green else Theme.amberText, modifier = Modifier.size(22.dp))
        ProgressLine(done.toDouble() / maxOf(target, 1), if (hit) Theme.green else Theme.amber, 7.dp, Modifier.weight(1f))
        T("$done/$target", Theme.head(18f, FontWeight.Bold), if (hit) Theme.green else Theme.text)
        Caption("this week")
    }
}

@Composable
private fun FilterChip(word: String, icon: String?, on: Boolean, onClick: () -> Unit) {
    val ink = if (on) Theme.onAmber else Theme.textBody
    Row(
        Modifier.height(34.dp).clip(CircleShape).background(if (on) Theme.amber else Theme.bgPill).clickable(onClick = onClick).semantics { selected = on }.padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(sf(icon), null, tint = ink, modifier = Modifier.size(16.dp))
        CapsText(word, ink, 13f)
    }
}

/** ♥ Health — it came from your health data, not from the app. */
@Composable
private fun FromHealth() {
    Row(Modifier.clearAndSetSemantics { contentDescription = "From your health data" }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(sf("heart.fill"), null, tint = Theme.red, modifier = Modifier.size(14.dp))
        Caption("Health")
    }
}

@Composable
private fun EffortStat(rpe: Int, size: Float = 14f) = IconStat(Pic.EFFORT, "$rpe", "RPE", "effort", moodColor(effortMood(rpe)), size = size)

@Composable
private fun SessionCard(h: Session, open: Boolean, onToggle: () -> Unit, onOpen: () -> Unit, menu: @Composable () -> Unit) {
    val sets = h.log.sumOf { r -> r.count { it.isLogged } }
    CoachCard(Modifier.tap(onOpen).animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SessionPicture(h.plan.exercises.map { it.name }, h.plan.sessionType, 62.dp)
            HGap(12.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T(h.plan.sessionType, Theme.body(17f, FontWeight.Bold), maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    T(Helpers.fmtDate(h.date), Theme.meta(13f), Theme.muted, maxLines = 1)
                    if (h.isFromHealth) FromHealth()
                }
            }
            Box(Modifier.size(32.dp).clip(CircleShape).background(Theme.bgHigh).clickable(onClick = onToggle).semantics { contentDescription = if (open) "Collapse" else "Expand" }, contentAlignment = Alignment.Center) { Chevron(open) }
            menu()
        }
        Wrap(16.dp, 6.dp) {
            h.durationMin?.let { IconStat("clock", "$it min", "Time") }
            Stats.sessionVolume(h).let { if (it > 0) IconStat(Pic.VOLUME, "${it.formatted()} kg", "Volume", "lifted") }
            if (sets > 1) IconStat(Pic.SETS, "$sets", "Sets", "sets") // one line = a run, or a whole session from Health
            h.fin?.let { EffortStat(it.rpe) }
        }
        if (open) h.plan.exercises.forEachIndexed { exI, ex ->
            val logged = (h.log.getOrNull(exI) ?: emptyList()).filter { it.isLogged }
            val all = if (logged.isEmpty()) "—" else logged.joinToString("  ") { it.formatted }
            val best = logged.maxByOrNull { parseDouble(it.weight) ?: 0.0 }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Theme.radiusSm)).background(Theme.bgPill)
                    .clearAndSetSemantics { contentDescription = "${ex.name}: $all" }.padding(start = 5.dp, top = 5.dp, bottom = 5.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ExercisePicture(ex.name, size = 36.dp)
                T(ex.name, Theme.body(14.5f), Theme.textBody, Modifier.weight(1f), maxLines = 1)
                T(best?.let { setShort(it) } ?: "—", Theme.head(17f, FontWeight.Bold), Theme.amberText, maxLines = 1)
            }
        }
    }
}

@Composable
private fun CardioCard(h: Session, onOpen: () -> Unit, menu: @Composable () -> Unit) {
    val sets = h.log.flatMap { r -> r.filter { it.isLogged } }
    val km = sets.mapNotNull { parseDouble(it.dist) }.sum()
    val min = sets.mapNotNull { parseDouble(it.time) }.sum()
    val name = h.plan.exercises.firstOrNull()?.name
    CoachCard(Modifier.tap(onOpen)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconWell(activityIcon(name ?: "", "cardio"), Theme.green, 46.dp)
            HGap(12.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T(name ?: h.plan.sessionType, Theme.body(17f, FontWeight.Bold), maxLines = 1)
                Wrap(12.dp, 2.dp) {
                    T(Helpers.fmtDate(h.date), Theme.meta(13f), Theme.muted, maxLines = 1)
                    if (km > 0 && min > 0) IconStat("clock", "${Helpers.fmtKg(min)} min", "Time")
                    if (h.isFromHealth) FromHealth()
                }
            }
            HGap(8.dp)
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T(if (km > 0) "${Helpers.fmtKg(km)} km" else "${Helpers.fmtKg(min)} min", Theme.head(20f, FontWeight.Bold), maxLines = 1)
                h.fin?.let { EffortStat(it.rpe) }
            }
            menu()
        }
    }
}

@Composable
private fun EditCard(d: Session, onChange: (Session) -> Unit, onCancel: () -> Unit, onSave: () -> Unit) {
    fun edit(exI: Int, setI: Int, f: (SetLog) -> SetLog) {
        if (exI >= d.log.size || setI >= d.log[exI].size) return
        onChange(d.copy(log = d.log.mapIndexed { i, r -> if (i == exI) r.mapIndexed { j, s -> if (j == setI) f(s) else s } else r }))
    }
    fun fin(f: (FinishInfo) -> FinishInfo) = onChange(d.copy(fin = f(d.fin ?: FinishInfo())))
    CoachCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T(d.plan.sessionType, Theme.head(18f, FontWeight.Bold), modifier = Modifier.weight(1f))
            T(Helpers.fmtDate(d.date), Theme.meta(13f), Theme.muted)
        }
        d.plan.exercises.forEachIndexed { exI, ex ->
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ExercisePicture(ex.name, size = 36.dp)
                T(ex.name, Theme.body(15f, FontWeight.SemiBold), Theme.textBody)
            }
            val mode = Stats.logMode(ex.name, d.plan.sessionType)
            (d.log.getOrNull(exI) ?: emptyList()).forEachIndexed { setI, s ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    T("${setI + 1}", Theme.meta(13f), Theme.muted, Modifier.width(20.dp))
                    when (mode) {
                        "check" -> T(if (s.done) "Done" else "Skipped", Theme.body(13f), Theme.muted)
                        "cardio" -> {
                            SetField(s.time, "min") { v -> edit(exI, setI) { it.copy(time = Helpers.cleanTime(v)) } }
                            T("min", Theme.meta(13f), Theme.muted)
                            SetField(s.dist, "km") { v -> edit(exI, setI) { it.copy(dist = Helpers.cleanDist(v)) } }
                            T("km", Theme.meta(13f), Theme.muted)
                        }
                        else -> {
                            SetField(s.weight, "kg") { v -> edit(exI, setI) { it.copy(weight = Helpers.cleanWeight(v)) } }
                            T("×", Theme.meta(13f), Theme.muted)
                            SetField(s.reps, "reps", decimal = false) { v -> edit(exI, setI) { it.copy(reps = Helpers.cleanReps(v)) } }
                        }
                    }
                }
            }
        }
        Box(Modifier.padding(top = 12.dp)) { EffortSlider(d.fin?.rpe ?: 7) { v -> fin { it.copy(rpe = v) } } }
        for ((icon, word, value, set) in listOf(
            Field("bandage.fill", "Pain", d.fin?.pain ?: "") { v -> fin { it.copy(pain = v) } },
            Field("text.bubble.fill", "Feedback", d.fin?.feedback ?: "") { v -> fin { it.copy(feedback = v) } },
        )) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) { Icon(sf(icon), null, tint = Theme.muted, modifier = Modifier.size(22.dp)) }
            CoachTextField(value, set, word, Modifier.weight(1f))
        }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton("Save changes", Modifier.weight(1f), onClick = onSave)
            TextButtonC("CANCEL", Theme.muted, Theme.head(15f, FontWeight.SemiBold), onClick = onCancel)
        }
    }
}

private data class Field(val icon: String, val word: String, val value: String, val set: (String) -> Unit)

/** Ports HistoryDetail.jsx — one logged session in full, with a coach chat
 *  scoped to just it (ephemeral, like the web app's). */
@Composable
fun HistoryDetailScreen(app: AppState) {
    val s = app.detailSession
    if (s == null) {
        LaunchedEffect(Unit) { app.screen = Screen.History }
        CoachScreen {}
        return
    }
    val scope = rememberCoroutineScope()
    var messages by remember { mutableStateOf(listOf<Gemini.ChatMessage>()) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scroll = rememberScrollState()
    // not on opening: the session is what you came for
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) scroll.animateScrollTo(scroll.maxValue) }

    val kcal = Calories.estimate(s, Calories.latestBodyWeightKg(LocalStore.backup.health))
    val exercises = s.plan.exercises.mapIndexedNotNull { exI, ex ->
        val sets = (s.log.getOrNull(exI) ?: emptyList()).filter { it.isLogged }
        if (sets.isEmpty()) null else ex.name to sets
    }

    fun send() {
        val text = input.trim()
        if (text.isEmpty() || busy) return
        val next = messages + Gemini.ChatMessage("user", text)
        messages = next; input = ""; error = ""; busy = true
        scope.launch {
            try {
                val reply = Gemini.askCoach(next, app.history, healthLog = LocalStore.backup.health, focusSession = s)
                messages = next + Gemini.ChatMessage("coach", reply)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = chatError(e)
            }
            busy = false
        }
    }

    CoachScreen {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ScreenHeader(s.plan.sessionType, onBack = { app.screen = Screen.History })
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                SessionPicture(s.plan.exercises.map { it.name }, s.plan.sessionType, 128.dp)
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    IconStat("calendar", Helpers.fmtDate(s.date), "Date", size = 15f)
                    s.durationMin?.let { IconStat("clock", "$it min", "Time", size = 15f) }
                    if (kcal > 0) IconStat("bolt.heart.fill", "${kcal.formatted()} cal", if (s.kcal != null) "Calories" else "Calories, estimated", size = 15f)
                    s.avgHr?.let { IconStat("heart.fill", "$it", "Average heart rate", "avg bpm", size = 15f) }
                    if (s.isFromHealth) IconStat("applewatch", s.originName ?: "Health", "Recorded by", size = 15f)
                    s.fin?.let { EffortStat(it.rpe, 15f) }
                }
            }
            s.fin?.pain?.takeIf { it.isNotEmpty() }?.let { IconLabel("bandage.fill", it, Theme.red) }
            // every exercise in one card: name, then its sets on one line
            if (exercises.isNotEmpty()) CoachCard {
                exercises.forEachIndexed { i, (name, sets) ->
                    if (i > 0) Hairline(Modifier.padding(vertical = 2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ExercisePicture(name, s.plan.sessionType, 44.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            T(name, Theme.body(15f, FontWeight.SemiBold))
                            T(sets.joinToString("  ·  ") { it.formatted }, Theme.meta(13.5f), Theme.muted)
                        }
                    }
                }
            }
            val fb = s.fin?.feedback ?: ""
            if (exercises.isEmpty()) T(fb.ifEmpty { "No sets were logged for this session." }, Theme.body(13.5f), Theme.muted)
            else if (fb.isNotEmpty()) IconLabel("text.bubble.fill", fb, Theme.muted, Theme.body(13.5f))
            s.debrief?.takeIf { it.isNotEmpty() }?.let { d ->
                CoachCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.semantics { contentDescription = "Coach debrief" }) { IconWell("brain.head.profile", size = 34.dp) }
                        ExpandableText(d, 3)
                    }
                }
            }
            VGap(6.dp)
            for (m in messages) ChatBubble(m.text, m.role == "user")
            if (busy) ChatBubble("…")
            if (error.isNotEmpty()) ErrorBox(error)
            ChatInputRow(input, { input = it }, "Ask about this session…", busy) { send() }
            VGap(24.dp)
        }
    }
}
