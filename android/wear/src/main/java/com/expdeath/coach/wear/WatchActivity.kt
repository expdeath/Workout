package com.expdeath.coach.wear

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreTime
import androidx.compose.material.icons.rounded.MobileOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.foundation.BasicSwipeToDismissBox
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.expdeath.coach.ui.Face
import com.expdeath.coach.ui.effortMood
import com.expdeath.coach.ui.moodColor
import com.expdeath.coach.watchlink.WExercise
import com.expdeath.coach.watchlink.WRest
import com.expdeath.coach.watchlink.WSet
import com.expdeath.coach.watchlink.WatchCommand
import com.expdeath.coach.watchlink.WatchState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** COACH on the wrist: only what you'd otherwise reach for the phone for
 *  between sets — what's next, log it, rest, rate it, finish. Planning,
 *  check-ins, history and the AI all stay on the phone. The parts the
 *  screens are made of are in Look.kt. */
class WatchActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PhoneLink.init(this)
        debugSeed(intent)
        setContent { CoachWatch() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        debugSeed(intent)
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { PhoneLink.refresh() }
    }

    /** Debug builds: a canned workout, no phone needed (emulator screenshots).
     *  adb shell am start -n com.expdeath.coach/com.expdeath.coach.wear.WatchActivity --es COACH_DEBUG_SEED workout|superset|cardio|check|rest|over|all|done|idle|start */
    private fun debugSeed(intent: Intent?) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val seed = intent?.getStringExtra("COACH_DEBUG_SEED") ?: return
        PhoneLink.debugShow(DebugStates.state(seed))
        // "start": nothing running, but the phone is there
        if (seed == "start") lifecycleScope.launch { delay(1_500); PhoneLink.phoneReachable.value = true }
    }
}

private enum class Page { Set, List, Finish }

/** A set just logged here — its effort can be tapped in during the rest. */
private data class Logged(val ex: Int, val set: Int, val name: String)

@Composable
private fun CoachWatch() {
    val s by PhoneLink.state.collectAsState()
    val hr by WorkoutService.heartRate.collectAsState()
    val reachable by PhoneLink.phoneReachable.collectAsState()

    var page by remember { mutableStateOf(Page.Set) }
    var picked by remember { mutableStateOf<Int?>(null) } // exercise chosen from the list; null = follow the plan
    var logged by remember { mutableStateOf<Logged?>(null) }

    // Workout running → heart rate + rest buzz in the foreground service (asks for sensors once)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var asked by remember { mutableStateOf(false) }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { WorkoutService.start(ctx) }
    LaunchedEffect(s.active) {
        if (!s.active) { page = Page.Set; picked = null; logged = null; return@LaunchedEffect }
        if (WorkoutService.running) return@LaunchedEffect
        val wanted = buildList {
            add(WorkoutService.sensorPermission); add(Manifest.permission.ACTIVITY_RECOGNITION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { androidx.core.content.ContextCompat.checkSelfPermission(ctx, it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty() && !asked) { asked = true; perms.launch(wanted.toTypedArray()) } else WorkoutService.start(ctx)
    }

    @Composable
    fun show(p: Page) {
        // the rest clears itself a moment after GO; the second hand only runs while there is one
        val rest = s.rest?.takeIf { rememberNow(it.endsAt, 1_000) < it.endsAt + 4_000 }
        when {
            p == Page.List -> ListScreen(s, onPick = { picked = it; page = Page.Set }, onFinish = { page = Page.Finish })
            p == Page.Finish -> FinishScreen { rpe -> PhoneLink.send(WatchCommand.FINISH, rpe = rpe) }
            rest != null -> RestScreen(s, rest, logged)
            else -> SetScreen(s, hr, picked,
                onList = { page = Page.List },
                onLogged = { l, finishedExercise -> logged = l; if (finishedExercise) picked = null },
                onNext = { picked = null },
                onFinish = { page = Page.Finish })
        }
    }

    val glass = rememberHazeState()
    MaterialTheme {
        Box(Modifier.fillMaxSize().background(W.bg), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().hazeSource(glass).backdrop())
            CompositionLocalProvider(LocalGlass provides glass) {
                when {
                    !s.active && s.finished -> DoneScreen(s)
                    !s.active -> IdleScreen(reachable)
                    page == Page.Set -> show(Page.Set)
                    // swipe right = back, like everywhere on the watch
                    else -> BasicSwipeToDismissBox(onDismissed = { page = Page.Set }, contentKey = page) { behind ->
                        if (!behind) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { show(page) }
                    }
                }
            }
        }
    }
}

// ── Top line: heart rate · elapsed ───────────────────────────────

@Composable
private fun TopLine(s: WatchState, hr: Int?) {
    val now = rememberNow(s.startedAt, 60_000)
    val mins = if (s.startedAt > 0) ((now - s.startedAt) / 60_000).coerceAtLeast(0) else 0
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (hr != null) Stat(Icons.Rounded.Favorite, "$hr", "Heart rate $hr", W.red, W.text)
        Stat(Icons.Rounded.Schedule, if (mins >= 60) "${mins / 60}h${(mins % 60).toString().padStart(2, '0')}" else "${mins}m", "$mins minutes")
    }
}

// ── Set ──────────────────────────────────────────────────────────

@Composable
private fun SetScreen(s: WatchState, hr: Int?, picked: Int?, onList: () -> Unit, onLogged: (Logged, Boolean) -> Unit, onNext: () -> Unit, onFinish: () -> Unit) = FitScreen {
    SetRing(s.doneSets, s.totalSets)
    val exI = picked?.takeIf { it in s.exercises.indices } ?: s.next()?.ex
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 15.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        TopLine(s, hr)
        if (exI == null) {
            // every set done
            Box(Modifier.padding(vertical = 6.dp).clickable(interactionSource = null, indication = null, onClickLabel = "All exercises", onClick = onList)) { WorkoutBody(s.exercises, 92.dp, W.green) }
            Text("All done", style = head(16, W.green))
            Pill(Icons.Rounded.Flag, "Finish", W.green, W.bg, Modifier.padding(top = 6.dp), onFinish)
            return@Column
        }
        val ex = s.exercises[exI]
        val setI = s.nextSet(exI)

        // what you're on — tap it for all of them
        Row(
            Modifier.padding(top = 3.dp).clip(RoundedCornerShape(50)).clickable(onClickLabel = "All exercises", onClick = onList).padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            ExercisePicture(ex.name, s.type, 42.dp, done = setI == null)
            Column(Modifier.widthIn(max = 104.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(ex.name, style = head(14), maxLines = 2, overflow = TextOverflow.Ellipsis)
                SetDots(ex, setI)
            }
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(16.dp), W.dim)
        }
        if (setI == null) {
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundWord(Icons.Rounded.Add, "Set", "Add a set") { PhoneLink.send(WatchCommand.ADD_SET, ex = exI, name = ex.name) }
                Pill(Icons.AutoMirrored.Rounded.ArrowForward, "Next", W.green, W.bg, Modifier.height(48.dp)) { onNext() }
            }
            return@Column
        }

        val haptic = LocalHapticFeedback.current
        val pre = s.prefill(exI, setI)
        // what's on the dials, reset whenever the set changes — or the exercise,
        // swapped on the phone in the middle of it
        val key = "${s.id}/$exI/$setI/${ex.name}"
        var a by remember(key) { mutableStateOf(if (ex.mode == "cardio") pre.t else pre.w) }
        var b by remember(key) { mutableStateOf(if (ex.mode == "cardio") pre.d else pre.r) }
        var sel by remember(key) { mutableIntStateOf(0) }

        if (ex.mode != "check") {
            val cardio = ex.mode == "cardio"
            // minutes in 1s, km in 0.1s · kg by weightStep, reps in 1s
            fun bump(dir: Int) {
                if (sel == 0) a = step(a, dir * (if (cardio) 1.0 else weightStep(a)), if (cardio) 0 else 1)
                else b = step(b, dir * (if (cardio) 0.1 else 1.0), if (cardio) 1 else 0)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            val focusRequester = remember { FocusRequester() }
            var acc by remember { mutableFloatStateOf(0f) }
            LaunchedEffect(key) { try { focusRequester.requestFocus() } catch (_: Exception) {} }
            Row(
                Modifier.padding(top = 5.dp)
                    .onRotaryScrollEvent { e ->
                        acc += e.verticalScrollPixels
                        while (abs(acc) >= 40f) { bump(if (acc > 0) 1 else -1); acc -= 40f * (if (acc > 0) 1 else -1) }
                        true
                    }
                    .focusRequester(focusRequester).focusable(),
                horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                // − and + change whichever dial is selected; so does the crown / bezel
                Round("−", "Less") { bump(-1) }
                Dial(a.ifEmpty { "–" }, if (cardio) "min" else "kg", sel == 0) { sel = 0 }
                Dial(b.ifEmpty { "–" }, if (cardio) "km" else "reps", sel == 1) { sel = 1 }
                Round("+", "More") { bump(1) }
            }
            // the same set last time ("60kg×8, 60kg×7" → the one you're on)
            val before = ex.last.split(", ").filter { it.isNotEmpty() }
            (before.getOrNull(setI) ?: before.lastOrNull())?.let { Box(Modifier.padding(top = 3.dp)) { Stat(Icons.Rounded.History, it, "Last time $it", W.dim) } }
        } else {
            Text(ex.reps, style = head(15, W.text, FontWeight.Medium), modifier = Modifier.padding(vertical = 14.dp), textAlign = TextAlign.Center, maxLines = 2)
        }
        Pill(Icons.Rounded.Check, "Done", W.green, W.bg, Modifier.padding(top = 5.dp).fillMaxWidth(0.57f).height(40.dp)) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            when (ex.mode) {
                "cardio" -> PhoneLink.send(WatchCommand.LOG_SET, ex = exI, name = ex.name, set = setI, t = a, d = b)
                "check" -> PhoneLink.send(WatchCommand.LOG_SET, ex = exI, name = ex.name, set = setI)
                else -> PhoneLink.send(WatchCommand.LOG_SET, ex = exI, name = ex.name, set = setI, w = a, r = b)
            }
            onLogged(Logged(exI, setI, ex.name), setI == ex.sets.lastIndex || ex.sets.withIndex().all { (j, x) -> x.done || j == setI })
        }
    }
}

/** Plates move in 2.5s on a bar, dumbbells in 1s up to 20. */
private fun weightStep(v: String) = if ((v.toDoubleOrNull() ?: 0.0) < 20) 1.0 else 2.5

private fun step(v: String, by: Double, decimals: Int): String {
    val n = ((v.toDoubleOrNull() ?: 0.0) + by).coerceAtLeast(0.0)
    val rounded = if (decimals == 0) n.roundToLong().toDouble() else (n * 10).roundToLong() / 10.0
    return if (rounded == 0.0 && by < 0) "" else fmtNum(rounded)
}

private fun fmtNum(n: Double) = if (n == n.roundToLong().toDouble()) n.roundToLong().toString() else n.toString()

@Composable
private fun Dial(value: String, unit: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(58.dp).glass(RoundedCornerShape(12.dp))
            .border(2.dp, if (selected) W.amber else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(vertical = 3.dp)
            .semantics { contentDescription = "$value $unit" + if (selected) ", selected — turn the crown to change" else "" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = num(26, if (selected) W.text else W.muted), maxLines = 1)
        Text(unit, style = head(10, W.muted, FontWeight.Medium))
    }
}

// ── Rest ─────────────────────────────────────────────────────────

@Composable
private fun RestScreen(s: WatchState, rest: WRest, logged: Logged?) = FitScreen {
    val now = rememberNow(rest.endsAt, 1_000)
    val left = ceil((rest.endsAt - now) / 1000.0).toInt()
    val over = left <= 0
    val frac = if (rest.total > 0) (left.toFloat() / rest.total).coerceIn(0f, 1f) else 0f
    val next = s.next()
    val ex = next?.let { s.exercises.getOrNull(it.ex) }
    // effort for the set just logged here (the phone shows the same tag)
    val ratable = logged?.let { l -> s.exercises.getOrNull(l.ex)?.takeIf { it.name == l.name && it.mode != "check" }?.sets?.getOrNull(l.set) }
    Canvas(Modifier.fillMaxSize().padding(4.dp)) {
        val stroke = 6.dp.toPx()
        val d = size.minDimension - stroke
        val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
        drawArc(W.pill, 0f, 360f, false, tl, Size(d, d), style = Stroke(stroke))
        drawArc(if (over) W.green else W.amber, -90f, if (over) 360f else 360f * frac, false, tl, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Round))
    }
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
        // what's coming
        if (ex != null) Column(
            Modifier.clearAndSetSemantics { contentDescription = "Next: ${ex.name}, set ${next.set + 1} of ${ex.sets.size}" },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            ExercisePicture(ex.name, s.type, 42.dp)
            Text(ex.name, style = head(12, W.muted, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
        }
        if (over) {
            Text("GO", style = num(46, W.green), modifier = Modifier.semantics { contentDescription = "Rest over" })
            Pill(Icons.Rounded.PlayArrow, "Next set", W.green, W.bg) { PhoneLink.send(WatchCommand.REST_SKIP) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundWord(Icons.Rounded.MoreTime, "+15s", "15 seconds more", size = 46.dp) { PhoneLink.send(WatchCommand.REST_ADD, sec = 15) }
                Text("${left / 60}:${(left % 60).toString().padStart(2, '0')}", style = num(46), textAlign = TextAlign.Center, maxLines = 1,
                    modifier = Modifier.width(84.dp).semantics { contentDescription = "$left seconds of rest left" })
                RoundWord(Icons.Rounded.SkipNext, "Skip", "Skip the rest", size = 46.dp) { PhoneLink.send(WatchCommand.REST_SKIP) }
            }
            if (ratable != null && logged != null) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for ((e, word, mood) in listOf(Triple("easy", "Easy", 1.0), Triple("good", "Good", 0.0), Triple("grind", "Grind", -1.0))) {
                    val on = ratable.e == e
                    Column(
                        Modifier.width(46.dp).clip(RoundedCornerShape(14.dp)).background(if (on) moodColor(mood).copy(alpha = 0.22f) else Color.Transparent)
                            .clickable { PhoneLink.send(WatchCommand.EFFORT, ex = logged.ex, name = logged.name, set = logged.set, effort = if (on) "" else e) }
                            .padding(vertical = 4.dp).semantics { contentDescription = "That set: $word" + if (on) ", selected" else "" },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Face(mood, 26.dp, if (on || ratable.e.isEmpty()) moodColor(mood) else W.dim)
                        Text(word, style = head(10, if (on) moodColor(mood) else W.muted, FontWeight.Medium), modifier = Modifier.clearAndSetSemantics {})
                    }
                }
            }
        }
    }
}

// ── All exercises + finish ───────────────────────────────────────

@Composable
private fun ListScreen(s: WatchState, onPick: (Int) -> Unit, onFinish: () -> Unit) = FitScreen(maxText = 1.3f) {
    ScalingLazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                WorkoutBody(s.exercises, 62.dp, W.amber)
                Text(s.title.ifEmpty { s.type }.uppercase(), style = head(13, W.amber), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 170.dp))
            }
        }
        itemsIndexed(s.exercises) { i, ex -> ExerciseRow(ex, s) { onPick(i) } }
        item { Pill(Icons.Rounded.Flag, "Finish", W.amber, W.bg, Modifier.padding(top = 6.dp).fillMaxWidth(0.7f).height(46.dp), onFinish) }
    }
}

@Composable
private fun ExerciseRow(ex: WExercise, s: WatchState, onClick: () -> Unit) {
    val done = ex.sets.isNotEmpty() && ex.doneSets == ex.sets.size
    Row(
        Modifier.fillMaxWidth(0.92f).clip(RoundedCornerShape(18.dp)).background(W.card.copy(alpha = 0.75f)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        ExercisePicture(ex.name, s.type, 38.dp, done)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(ex.name, style = head(13, if (done) W.muted else W.text, FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
            SetDots(ex, null)
        }
        if (done) Icon(Icons.Rounded.CheckCircle, null, Modifier.size(20.dp), W.green)
    }
}

@Composable
private fun FinishScreen(onSave: (Int) -> Unit) = FitScreen {
    var rpe by remember { mutableIntStateOf(7) }
    val focusRequester = remember { FocusRequester() }
    var acc by remember { mutableFloatStateOf(0f) }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(Unit) { try { focusRequester.requestFocus() } catch (_: Exception) {} }
    fun bump(d: Int) { rpe = (rpe + d).coerceIn(1, 10); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    Column(
        Modifier.fillMaxSize().padding(16.dp)
            .onRotaryScrollEvent { e ->
                acc += e.verticalScrollPixels
                while (abs(acc) >= 60f) { bump(if (acc > 0) 1 else -1); acc -= 60f * (if (acc > 0) 1 else -1) }
                true
            }.focusRequester(focusRequester).focusable(),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        val tint = moodColor(effortMood(rpe))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Round("−", "Easier") { bump(-1) }
            Face(effortMood(rpe), 76.dp)
            Round("+", "Harder") { bump(1) }
        }
        Row(Modifier.clearAndSetSemantics { contentDescription = "Session effort $rpe out of 10" }, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("$rpe", style = num(34, tint))
            Text("effort", style = head(13, W.muted, FontWeight.Medium), modifier = Modifier.padding(bottom = 6.dp))
        }
        Pill(Icons.Rounded.Check, "Save", W.green, W.bg, Modifier.fillMaxWidth(0.6f).height(42.dp)) { onSave(rpe) }
    }
}

// ── No workout / just finished ───────────────────────────────────

@Composable
private fun IdleScreen(reachable: Boolean?) = FitScreen {
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf<String?>(null) }
    val away = reachable == false
    Column(Modifier.fillMaxSize().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterVertically)) {
        Text("COACH", style = head(17, W.amber))
        // start it there, log it here
        Row(Modifier.clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(if (away) Icons.Rounded.MobileOff else Icons.Outlined.PhoneAndroid, null, Modifier.size(46.dp), if (away) W.red else W.amber)
            if (!away) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(20.dp), W.dim)
                Icon(Icons.Outlined.Watch, null, Modifier.size(46.dp), W.green)
            }
        }
        Text(if (away) "Phone not connected" else "Start on your phone", style = head(14, W.text, FontWeight.Medium), textAlign = TextAlign.Center)
        Pill(Icons.Outlined.PhoneAndroid, "Open") {
            scope.launch { msg = if (PhoneLink.openOnPhone()) "Check your phone" else "Couldn't reach it" }
        }
        msg?.let { Text(it, style = head(12, W.muted, FontWeight.Medium)) }
    }
}

@Composable
private fun DoneScreen(s: WatchState) = FitScreen {
    SetRing(1, 1)
    Column(Modifier.fillMaxSize().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        WorkoutBody(s.exercises, 100.dp, W.green)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, null, Modifier.size(22.dp), W.green)
            Text("Saved", style = head(17))
        }
        Text(s.title.ifEmpty { s.type }, style = head(12, W.muted, FontWeight.Medium), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
    }
}

// ── Debug states (debug builds only) ─────────────────────────────

internal object DebugStates {
    fun state(kind: String): WatchState {
        val now = System.currentTimeMillis()
        val ex = listOf(
            WExercise("Bench Press", reps = "6-8", restSec = 120, target = "62.5", last = "60kg×8, 60kg×8, 60kg×7",
                sets = listOf(WSet("60", "8", done = true, e = "good", pw = "62.5", pr = "8"), WSet(pw = "62.5", pr = "8"), WSet(pw = "62.5", pr = "7"))),
            WExercise("Incline Dumbbell Press", reps = "8-10", restSec = 90, target = "22", superset = "", sets = List(3) { WSet(pw = "22", pr = "10") }),
            WExercise("Cable Fly", reps = "12-15", restSec = 60, sets = List(3) { WSet() }),
            WExercise("Plank", mode = "check", reps = "3 × 45s", restSec = 45, sets = List(2) { WSet() }),
        )
        val workout = WatchState(true, "dbg", "Push", "Push — strength", now - 23 * 60_000, ex, sentAt = now)
        return when (kind) {
            "idle", "start" -> WatchState(sentAt = now)
            "done" -> WatchState(finished = true, title = "Push — strength", exercises = ex, sentAt = now)
            "rest" -> workout.copy(rest = WRest(now + 74_000, 120, "Bench Press"))
            "over" -> workout.copy(rest = WRest(now + 6_000, 120, "Bench Press"))
            "all" -> workout.copy(exercises = ex.map { e -> e.copy(sets = e.sets.map { it.copy(done = true) }) })
            "superset" -> workout.copy(exercises = listOf(
                WExercise("Single-Arm Dumbbell Lateral Raise", reps = "12-15", restSec = 60, target = "10", last = "10kg×15", superset = "A", sets = List(4) { WSet(pw = "10", pr = "15") }),
                WExercise("Cable Triceps Pushdown", reps = "12", restSec = 60, target = "27.5", superset = "A", sets = List(4) { WSet(pw = "27.5", pr = "12") }),
            ))
            "cardio" -> workout.copy(type = "Run", title = "Easy run", exercises = listOf(WExercise("Easy Run", mode = "cardio", reps = "30 min", last = "31min, 5.2km", sets = listOf(WSet(pt = "30")))))
            "check" -> workout.copy(type = "Stretch & Mobility", title = "Mobility", exercises = listOf(WExercise("Couch Stretch", mode = "check", reps = "60s each side", restSec = 30, sets = List(2) { WSet() })))
            else -> workout
        }
    }
}
