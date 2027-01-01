package com.expdeath.coach.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.expdeath.coach.ai.Gemini
import com.expdeath.coach.app.AppState
import com.expdeath.coach.app.MainActivity
import com.expdeath.coach.app.RestNotifier
import com.expdeath.coach.app.RestTimer
import com.expdeath.coach.app.Screen
import com.expdeath.coach.models.FinishInfo
import com.expdeath.coach.models.Plan
import com.expdeath.coach.models.SetLog
import com.expdeath.coach.models.parseDouble
import com.expdeath.coach.persistence.LocalStore
import com.expdeath.coach.persistence.MediaStore
import com.expdeath.coach.persistence.Prefs
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.stats.Stats
import com.expdeath.coach.stats.fmt
import com.expdeath.coach.ui.BackButton
import com.expdeath.coach.ui.BarButton
import com.expdeath.coach.ui.BigButton
import com.expdeath.coach.ui.CIconButton
import com.expdeath.coach.ui.CapsText
import com.expdeath.coach.ui.Caption
import com.expdeath.coach.ui.CoachScreen
import com.expdeath.coach.ui.CoachSheet
import com.expdeath.coach.ui.CoachTextField
import com.expdeath.coach.ui.ExercisePicture
import com.expdeath.coach.ui.ExpandableText
import com.expdeath.coach.ui.Face
import com.expdeath.coach.ui.Fill
import com.expdeath.coach.ui.Hairline
import com.expdeath.coach.ui.IconLabel
import com.expdeath.coach.ui.IconStat
import com.expdeath.coach.ui.IconWell
import com.expdeath.coach.ui.InfoButton
import com.expdeath.coach.ui.OutlineButton
import com.expdeath.coach.ui.Pic
import com.expdeath.coach.ui.PinnedBar
import com.expdeath.coach.ui.SetField
import com.expdeath.coach.ui.T
import com.expdeath.coach.ui.TextButtonC
import com.expdeath.coach.ui.Theme
import com.expdeath.coach.ui.VGap
import com.expdeath.coach.ui.WorksPair
import com.expdeath.coach.ui.Wrap
import com.expdeath.coach.ui.activityIcon
import com.expdeath.coach.ui.glass
import com.expdeath.coach.ui.openUrl
import com.expdeath.coach.ui.panel
import com.expdeath.coach.ui.sf
import java.io.File
import java.net.URLEncoder
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val efforts = listOf("", "easy", "good", "grind")

/** "90s" → 90 · "2min" → 120 · "1-2min" → 120 · fallback 90 (parseRestSeconds). */
fun parseRestSeconds(rest: String): Double {
    val g = Stats.firstMatch("""(\d+)(?:\s*-\s*(\d+))?\s*(s|sec|m|min)?""", rest) ?: return 90.0
    val first = g.getOrNull(1) ?: return 90.0
    val n = parseDouble(g.getOrNull(2) ?: first) ?: return 90.0
    val unit = (g.getOrNull(3) ?: "s").lowercase()
    val secs = if (unit.startsWith("m")) n * 60 else n
    return secs.coerceIn(15.0, 600.0)
}

private data class SheetState(val exI: Int, val mode: String) // menu | swap | remove
private data class HarderState(val loading: Boolean = false, val caution: String? = null, val options: List<Gemini.IntensifyOption> = emptyList(), val applied: Set<Int> = emptySet(), val error: String? = null)

/** Per-exercise context: logging mode, last time, suggestion, plate target,
 *  and whether every set is ticked (its picture turns green). */
private data class ExMeta(val ex: Plan.Exercise, val exI: Int, val mode: String, val lastPerf: Stats.LastPerformance?, val suggest: Double?, val plateTarget: Double?, val done: Boolean)

private fun cueKey(name: String) = name.trim().lowercase()

private fun scoreColor(v: Int) = if (v >= 70) Theme.green else if (v >= 45) Theme.amberText else Theme.red

/** Ports Workout.jsx — the guided session: set logging (strength kg×reps ·
 *  cardio min/km · tick-off), rest timer, superset flow, plate math,
 *  last-time hints, cue notes + form photo/clip, the per-exercise ⋯ menu and
 *  "make it harder". Every edit goes through AppState (→ Firestore). */
@Composable
fun WorkoutScreen(app: AppState) {
    val t = app.todayPlan
    if (t == null) {
        LaunchedEffect(Unit) { app.screen = Screen.Home }
        CoachScreen {}
        return
    }
    val ctx = LocalContext.current
    val view = LocalView.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var sheet by remember { mutableStateOf<SheetState?>(null) }
    var swapDraft by remember { mutableStateOf("") }
    var confirmCancel by remember { mutableStateOf(false) }
    var platesFor by remember { mutableStateOf<Int?>(null) }
    // exercises whose tip (last time + the coach's note) is open
    var tips by remember { mutableStateOf(setOf<Int>()) }
    var editingCue by remember { mutableStateOf<Int?>(null) }
    var cueDraft by remember { mutableStateOf("") }
    var harder by remember { mutableStateOf<HarderState?>(null) }
    var mediaVersion by remember { mutableIntStateOf(0) } // bump to re-read thumbnails
    var viewer by remember { mutableStateOf<MediaStore.Item?>(null) }
    var pickFor by remember { mutableStateOf<String?>(null) } // exercise name awaiting a photo/clip

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        val name = pickFor
        pickFor = null
        if (uri != null && name != null) {
            val size = try {
                ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L
            } catch (_: Exception) { 0L }
            fun say(text: String) = android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_LONG).show()
            if (size > 60L * 1024 * 1024) {
                say("That file is over 60MB — record a shorter clip.")
                return@rememberLauncherForActivityResult
            }
            val isVideo = ctx.contentResolver.getType(uri)?.startsWith("video") == true
            // copying a clip takes a moment: not on the screen's thread
            scope.launch {
                val saved = withContext(Dispatchers.IO) { try { MediaStore.put(cueKey(name), uri, isVideo); true } catch (_: Exception) { false } }
                if (!saved) say("Couldn't open that one — try another.")
                mediaVersion += 1
            }
        }
    }

    // The rest timer lives in AppState (a set ticked on the watch starts it
    // too); this screen does the phone's part: screen on, notification, buzz.
    val rest = app.rest
    LaunchedEffect(rest) {
        if (rest == null) { view.keepScreenOn = false; RestNotifier.cancel(ctx); return@LaunchedEffect }
        // Settings → Alerts & reports decides which of these happen; a set
        // logged on the watch is the watch's to announce — it buzzes on the wrist
        val phone = !rest.fromWatch
        val sound = Prefs.isOn("restSound"); val buzz = Prefs.isOn("restVibrate")
        if (phone && Prefs.isOn("keepAwake")) view.keepScreenOn = true // screen stays on while resting
        // a real notification: fires even with the phone locked or in another app
        if (phone && Prefs.isOn("restNotify") && (MainActivity.current?.askNotifications() ?: RestNotifier.canNotify(ctx))) {
            val left = rest.endsAt - System.currentTimeMillis()
            if (left > 0) RestNotifier.schedule(ctx, left / 1000.0, rest.exName, sound)
        } else RestNotifier.cancel(ctx)
        val left = rest.endsAt - System.currentTimeMillis()
        if (left > 0) {
            delay(left)
            if (phone && buzz) RestNotifier.buzz(ctx)
            if (phone && sound) RestNotifier.beep()
        }
        delay(4000)
        view.keepScreenOn = false
        if (app.rest == rest) app.stopRest()
    }

    DisposableEffect(Unit) { onDispose { view.keepScreenOn = false; RestNotifier.cancel(ctx) } }

    fun toggleSet(exI: Int, setI: Int, set: SetLog) {
        val turningOn = !set.done
        app.updateSet(exI, setI, done = turningOn)
        RestNotifier.tick(ctx)
        val ex = t.plan.exercises.getOrNull(exI) ?: return
        if (turningOn) app.startRest(parseRestSeconds(ex.rest), ex.name)
    }

    fun exMeta(exI: Int): ExMeta {
        val ex = t.plan.exercises[exI]
        val mode = Stats.logMode(ex.name, t.plan.sessionType)
        val lastPerf = app.memo("last|${ex.name}") { Stats.lastPerformance(it, ex.name) }
        val suggest = if (mode != "strength") null else Stats.suggestNextWeight(lastPerf, ex.reps)
        val sets = t.log.getOrNull(exI) ?: emptyList()
        val typed = sets.reversed().mapNotNull { parseDouble(it.weight) }.firstOrNull { it > 0 }
        // parseFloat("24kg") → 24, like JS
        val leading = Stats.firstMatch("""^\s*(\d+(?:\.\d+)?)""", ex.suggestedWeight)?.getOrNull(1)?.let { parseDouble(it) }
        val plateTarget = if (mode != "strength") null else typed ?: suggest ?: leading
        return ExMeta(ex, exI, mode, lastPerf, suggest, plateTarget, sets.isNotEmpty() && sets.all { it.done })
    }

    // the muscles it works (or your own form photo), what to do, and the
    // weight to try; last time and the coach's note open with the ⓘ
    @Composable
    fun ExHeader(m: ExMeta, dot: Color?, paired: Boolean) {
        val ex = m.ex
        val key = cueKey(ex.name)
        val cue = LocalStore.backup.aiSettings.cueNotes[key]
        val media = remember(key, mediaVersion) { MediaStore.get(key) }
        val tryWeight = m.suggest?.let { "${Helpers.fmtKg(it)}kg" } ?: if (m.mode == "strength" && ex.suggestedWeight.isNotEmpty()) ex.suggestedWeight else null
        val lastSets = m.lastPerf?.sets?.joinToString("  ") { it.formatted }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (media != null && editingCue != m.exI) Box(Modifier.clickable { focus.clearFocus(); viewer = media }.semantics { contentDescription = "Form reference for ${ex.name}" }) { MediaThumb(media) }
                else ExercisePicture(ex.name, if (m.mode == "check") "stretch" else null, 60.dp, m.done)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (dot != null) Box(Modifier.padding(top = 9.dp).size(8.dp).clip(CircleShape).background(dot))
                        T(ex.name, Theme.head(20f, FontWeight.Bold), modifier = Modifier.weight(1f).padding(top = 1.dp), maxLines = 2)
                        Box(Modifier.size(width = 40.dp, height = 32.dp).clip(CircleShape).clickable { sheet = SheetState(m.exI, "menu") }.semantics { contentDescription = "Options for ${ex.name}" }, contentAlignment = Alignment.Center) {
                            Icon(sf("ellipsis"), null, tint = Theme.muted)
                        }
                    }
                    Wrap(12.dp, 6.dp) {
                        T("${ex.sets} × ${ex.reps}", Theme.head(18f, FontWeight.Bold))
                        if (tryWeight != null) Row(
                            Modifier.clip(CircleShape).background(Theme.amberBg).clearAndSetSemantics { contentDescription = "Try $tryWeight" }.padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            if (m.suggest != null && m.lastPerf != null) Icon(sf("arrow.up"), null, tint = Theme.amberText, modifier = Modifier.size(13.dp))
                            T(tryWeight, Theme.head(16f, FontWeight.Bold), Theme.amberText, maxLines = 1)
                        }
                        if (ex.rest.isNotEmpty() && ex.rest.takeWhile { it.isDigit() }.toIntOrNull() != 0) IconStat(Pic.REST, ex.rest, "Rest", "rest")
                        if (ex.rpe.isNotEmpty()) IconStat(Pic.EFFORT, ex.rpe, "RPE", "effort")
                        if (m.plateTarget != null) SmallIcon("scalemass", "plates", platesFor == m.exI, "Plate breakdown for ${Helpers.fmtKg(m.plateTarget)}kg") {
                            platesFor = if (platesFor == m.exI) null else m.exI
                        }
                        if (lastSets != null || ex.notes.isNotEmpty()) SmallIcon("info.circle", "tips", m.exI in tips, "Tip for ${ex.name}") {
                            tips = if (m.exI in tips) tips - m.exI else tips + m.exI
                        }
                    }
                }
            }
            if (platesFor == m.exI && m.plateTarget != null) PlateLine(m.plateTarget)
            if (m.exI in tips) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (lastSets != null) Box(Modifier.clearAndSetSemantics { contentDescription = "Last time: $lastSets" }) { IconLabel("clock.arrow.circlepath", lastSets, Theme.muted, Theme.meta(13.5f)) }
                if (ex.notes.isNotEmpty()) IconLabel("brain.head.profile", ex.notes, Theme.textBody, Theme.body(13.5f))
                if (!paired && ex.superset.isNotEmpty()) IconLabel("link", "Superset ${ex.superset}", Theme.green, Theme.meta(13f))
            }
            if (editingCue == m.exI) Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CoachTextField(cueDraft, { cueDraft = it }, "Note to self, e.g. seat height 4", singleLine = false, minLines = 2, maxLines = 5)
                Wrap(8.dp, 8.dp) {
                    SmallChip("Save", on = true) {
                        val text = cueDraft.trim().take(200)
                        LocalStore.updateAISettings { s -> s.copy(cueNotes = if (text.isEmpty()) s.cueNotes - key else s.cueNotes + (key to text)) }
                        editingCue = null
                    }
                    SmallChip(if (media != null) "Replace photo" else "Add photo") {
                        pickFor = ex.name
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    }
                    if (media != null) SmallChip("Remove photo") { MediaStore.remove(key); mediaVersion += 1 }
                    SmallChip("Cancel") { editingCue = null }
                }
                IconLabel("lock.fill", "Stays on this phone", Theme.dim, Theme.meta(12f), 13.dp)
            } else if (cue != null) Box(Modifier.clickable { cueDraft = cue; editingCue = m.exI }) { IconLabel("pencil", cue, Theme.amber, Theme.body(13.5f)) }
        }
    }

    @Composable
    fun SetRow(m: ExMeta, setI: Int, dot: Color?) {
        val exists = t.log.getOrNull(m.exI)?.getOrNull(setI)
        val set = exists ?: SetLog()
        val last = m.lastPerf?.sets?.getOrNull(setI)
        Row(Modifier.alpha(if (exists != null) 1f else 0f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (dot != null) Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(Theme.radiusSm)).background(if (set.done) Theme.green else Theme.bgPill)
                    .clickable(enabled = exists != null) { toggleSet(m.exI, setI, set) }
                    .semantics { contentDescription = if (set.done) "Set ${setI + 1} done" else "Set ${setI + 1}" },
                contentAlignment = Alignment.Center,
            ) { T(if (set.done) "✓" else "${setI + 1}", Theme.meta(14f, FontWeight.Medium), if (set.done) Theme.bg else Theme.text) }
            when (m.mode) {
                "check" -> T(m.ex.reps, Theme.body(13.5f), Theme.textBody, Modifier.weight(1f).clickable(enabled = exists != null) { toggleSet(m.exI, setI, set) })
                "cardio" -> {
                    NumField(set.time, last?.time?.ifEmpty { null } ?: "min") { app.updateSet(m.exI, setI, time = it) }
                    T("min", Theme.meta(13f), Theme.muted)
                    NumField(set.dist, last?.dist?.ifEmpty { null } ?: "km") { app.updateSet(m.exI, setI, dist = it) }
                    T("km", Theme.meta(13f), Theme.muted)
                }
                else -> {
                    NumField(set.weight, m.suggest?.let { Helpers.fmtKg(it) } ?: last?.weight?.ifEmpty { null } ?: "kg") { app.updateSet(m.exI, setI, weight = it) }
                    T("×", Theme.meta(13f), Theme.muted)
                    NumField(set.reps, last?.reps?.ifEmpty { null } ?: "reps", decimal = false) { app.updateSet(m.exI, setI, reps = it) }
                }
            }
            if (m.mode != "check") {
                // how it felt, as a face (easy · good · grind), once the set is
                // ticked — its space stays reserved
                val show = set.done || set.effort.isNotEmpty()
                Box(
                    Modifier.size(width = 44.dp, height = 36.dp).alpha(if (show) 1f else 0f).then(
                        if (show) Modifier.clip(CircleShape).clickable { app.updateSet(m.exI, setI, effort = efforts[(efforts.indexOf(set.effort).coerceAtLeast(0) + 1) % efforts.size]) }
                            .semantics { contentDescription = "Effort for set ${setI + 1}: ${set.effort.ifEmpty { "not rated" }}" } else Modifier,
                    ),
                    contentAlignment = Alignment.Center,
                ) { Face(if (set.effort == "easy") 1.0 else if (set.effort == "grind") -1.0 else 0.0, 28.dp, blank = set.effort.isEmpty()) }
            }
        }
    }

    val p = t.plan
    Box(Modifier.fillMaxSize()) {
        // the rest timer floats over the session in glass
        CoachScreen(overlay = {
            AnimatedVisibility(
                rest != null, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
            ) {
                // keeps showing the last timer while it slides away
                val last = remember { mutableStateOf<RestTimer?>(null) }
                rest?.let { last.value = it }
                last.value?.let { RestBar(it, Modifier.imePadding()) { app.stopRest() } }
            }
        }) {
            Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                // glass bar: back to Today (the session keeps going), sets done,
                // the coach and cancel
                val total = t.log.sumOf { it.size }
                val done = t.log.sumOf { r -> r.count { it.done } }
                PinnedBar {
                    BackButton("Home") { app.screen = Screen.Home }
                    Fill()
                    CapsText("$done/$total sets", if (done == total && total > 0) Theme.green else Theme.text, 16f)
                    Fill()
                    Row(Modifier.glass().padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        BarButton("bubble.left", "Coach", "Ask the coach") { app.openCoach() }
                        BarButton("xmark", "Cancel", "Cancel this session") { confirmCancel = !confirmCancel }
                    }
                }
                if (confirmCancel) {
                    val anyLogged = t.log.any { r -> r.any { it.isLogged } }
                    Row(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(Theme.radiusSm)).background(Theme.redBg).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        T(if (anyLogged) "Discard it, with the sets you logged?" else "Discard this session?", Theme.body(13.5f), Theme.textBody, Modifier.weight(1f))
                        TextButtonC("Discard", Theme.red, Theme.head(14f, FontWeight.Bold)) { app.cancelSession() }
                        TextButtonC("Keep", Theme.muted, Theme.head(14f, FontWeight.Bold)) { confirmCancel = false }
                    }
                }

                Overview(p)
                if (p.concerns.isNotEmpty()) WCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(sf("exclamationmark.triangle.fill"), null, tint = Theme.amber, modifier = Modifier.size(20.dp))
                        ExpandableText(p.concerns, 2)
                    }
                }
                if (p.warmup.isNotEmpty()) Step(activityIcon(p.warmup.joinToString(" "), "cardio"), p.warmup, "Warm-up")

                // superset flow: two exercises sharing a letter merge into one card, rows A1 B1 A2 B2
                for (g in groupedExercises(p.exercises)) {
                    if (g.size == 2) {
                        val a = exMeta(g[0]); val b = exMeta(g[1])
                        WCard {
                            ExHeader(a, Theme.green, true)
                            // the two are done back to back
                            Row(Modifier.padding(vertical = 4.dp).clearAndSetSemantics { contentDescription = "Superset ${a.ex.superset}" }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Hairline(Modifier.weight(1f))
                                Icon(sf("link"), null, tint = Theme.green, modifier = Modifier.size(16.dp))
                                Caption("superset", Theme.green)
                                Hairline(Modifier.weight(1f))
                            }
                            ExHeader(b, Theme.amber, true)
                            val rounds = maxOf(t.log.getOrNull(a.exI)?.size ?: 0, t.log.getOrNull(b.exI)?.size ?: 0)
                            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (r in 0 until rounds) { SetRow(a, r, Theme.green); SetRow(b, r, Theme.amber) }
                            }
                        }
                    } else {
                        val m = exMeta(g[0])
                        WCard {
                            ExHeader(m, null, false)
                            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (s in 0 until (t.log.getOrNull(m.exI)?.size ?: 0)) SetRow(m, s, null)
                            }
                        }
                    }
                }

                p.cardio?.takeIf { it.desc.isNotEmpty() || it.duration.isNotEmpty() }?.let { c ->
                    Step(activityIcon(c.desc, "cardio"), listOf(c.desc, c.duration).filter { it.isNotEmpty() }, "Cardio")
                }
                if (p.cooldown.isNotEmpty()) Step("figure.cooldown", p.cooldown, "Cool-down")

                val h = harder
                if (h != null) HarderCard(h, { harder = null }) { i, o ->
                    if (app.applyHarder(o)) harder = harder?.copy(applied = (harder?.applied ?: emptySet()) + i)
                } else HarderButton {
                    scope.launch {
                        val health = LocalStore.backup.health
                        // gentle data-driven reminder, shown instantly while the AI thinks
                        val caution = Stats.recoveryCaution(t.checkin, app.history, health)
                        harder = HarderState(loading = true, caution = caution)
                        harder = try {
                            val res = Gemini.intensifyWorkout(t, app.history, health)
                            HarderState(caution = caution ?: res.note.ifEmpty { null }, options = res.options)
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            HarderState(caution = caution, error = (e as? Gemini.GeminiError.Server)?.message ?: "Couldn’t reach the coach — try again in a moment.")
                        }
                    }
                }

                VGap(18.dp)
                BigButton("Finish session") {
                    app.fin = FinishInfo()
                    app.screen = Screen.Finish
                }
                VGap(if (rest == null) 24.dp else 96.dp)
            }
        }
    }

    // ── ⋯ menu (bottom sheet) ──
    sheet?.let { s ->
        val ex = t.plan.exercises.getOrNull(s.exI)
        val rows = t.log.getOrNull(s.exI) ?: emptyList()
        val canDrop = rows.size > 1 && rows.lastOrNull()?.isLogged == false
        CoachSheet({ sheet = null }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ExercisePicture(ex?.name ?: "", size = 44.dp)
                    T(ex?.name ?: "", Theme.head(20f, FontWeight.Bold), modifier = Modifier.weight(1f))
                }
                when (s.mode) {
                    "menu" -> {
                        if (ex != null && ex.alt.isNotEmpty()) SheetItem("Swap to ${ex.alt}", "arrow.left.arrow.right", Theme.green) { sheet = null; app.swapExercise(s.exI) }
                        SheetItem("Did something else…", "pencil.line", Theme.green) { swapDraft = ""; sheet = SheetState(s.exI, "swap") }
                        SheetItem("How-to video", "play.rectangle") {
                            sheet = null
                            openUrl(ctx, "https://www.youtube.com/results?search_query=" + URLEncoder.encode("how to ${ex?.name ?: ""} proper form", "UTF-8"))
                        }
                        SheetItem("Add set", "plus") { sheet = null; app.adjustSets(s.exI, 1) }
                        SheetItem("Remove set", "minus", enabled = canDrop) { sheet = null; app.adjustSets(s.exI, -1) }
                        val cue = LocalStore.backup.aiSettings.cueNotes[cueKey(ex?.name ?: "")]
                        SheetItem(if (cue == null) "Note or photo" else "Edit note", "note.text") { cueDraft = cue ?: ""; editingCue = s.exI; sheet = null }
                        SheetItem("Remove exercise", "trash", Theme.red) { sheet = SheetState(s.exI, "remove") }
                    }
                    "swap" -> {
                        val save = {
                            val name = swapDraft.trim()
                            if (name.isNotEmpty()) app.renameExercise(s.exI, name)
                            sheet = null
                        }
                        CoachTextField(swapDraft, { swapDraft = it.take(60) }, "What did you do instead?", onIme = save)
                        VGap(8.dp)
                        BigButton("Swap it in", enabled = swapDraft.isNotBlank()) { save() }
                    }
                    else -> {
                        if (rows.any { it.isLogged }) IconLabel("exclamationmark.triangle", "Its logged sets go too.", Theme.muted)
                        VGap(8.dp)
                        BigButton("Remove exercise", danger = true) { sheet = null; app.removeExercise(s.exI) }
                    }
                }
                VGap(12.dp)
            }
        }
    }

    viewer?.let { MediaViewer(it) { viewer = null } }
}

/** What today is: its name, the muscles it works, how long and how recovered
 *  you are. The coach's reasoning waits behind the brain. */
@Composable
private fun Overview(p: Plan) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                p.sessionType.uppercase(), color = Theme.amber, autoSize = TextAutoSize.StepBased(24.sp, 40.sp, 1.sp), style = Theme.head(40f, FontWeight.Bold),
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.heightIn(max = 96.dp).semantics { heading() },
            )
            Wrap(11.dp, 4.dp) {
                p.recoveryScore?.let { IconStat("heart.fill", "$it", "Recovery", "recovery", scoreColor(it), scoreColor(it), 15f) }
                if (p.estTimeMin > 0) IconStat("clock", "${p.estTimeMin}", "Minutes", "min", size = 15f)
                if (p.reasoning.isNotEmpty()) InfoButton(p.reasoning, "Why this session", "brain.head.profile", Theme.amberText, "why")
            }
        }
        WorksPair(p.exercises.map { it.name }, 124.dp)
    }
}

/** Warm-up, cardio, cool-down: a figure doing it and what to do. */
@Composable
private fun Step(figure: String, lines: List<String>, spoken: String) = WCard {
    Row(
        Modifier.clearAndSetSemantics { contentDescription = "$spoken: ${lines.joinToString(", ")}" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconWell(figure, Theme.green, 40.dp)
        T(lines.joinToString(" · "), Theme.body(14.5f), Theme.textBody)
    }
}

@Composable
private fun PlateLine(target: Double) {
    val gym = LocalStore.backup.aiSettings
    val info = Helpers.plateBreakdown(target, gym.barKg ?: Helpers.defaultBarKg, Helpers.parsePlates(gym.plates) ?: Helpers.defaultPlates) ?: return
    val kg = Helpers::fmtKg
    var s = if (info.perSide.isEmpty())
        "${kg(target)}kg → bar only (${kg(info.bar)}kg${if (target < info.bar) " — lighter than the bar" else ""})"
    else "${kg(target)}kg → ${kg(info.bar)}kg bar + ${info.perSide.joinToString(" + ") { kg(it) }} per side"
    if (info.perSide.isNotEmpty() && !info.exact) s += " · closest load ${kg(info.loaded)}kg"
    T(s, Theme.meta(13f), Theme.amber)
}

/** plates · tips: a small picture button with its word. */
@Composable
private fun SmallIcon(icon: String, word: String, on: Boolean, label: String, onClick: () -> Unit) {
    val tint = if (on) Theme.amber else Theme.muted
    Row(
        Modifier.clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = label }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(sf(icon), null, tint = tint, modifier = Modifier.size(17.dp))
        Caption(word, tint, 12f)
    }
}

// ── Make it harder ──────────────────────────────────────────────────

@Composable
private fun HarderCard(h: HarderState, onClose: () -> Unit, onApply: (Int, Gemini.IntensifyOption) -> Unit) = WCard {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(sf("flame.fill"), "Push harder", tint = Theme.amber, modifier = Modifier.size(22.dp))
        Fill()
        CIconButton("xmark", "Close", onClick = onClose)
    }
    h.caution?.let { T(it, Theme.body(13.5f), Theme.amber) }
    if (h.loading) Box(Modifier.fillMaxWidth().semantics { contentDescription = "Picking upgrades" }, contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), Theme.amber, 3.dp) }
    h.error?.let { T(it, Theme.body(14f), Theme.amber) }
    h.options.forEachIndexed { i, o ->
        val applied = i in h.applied
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ExercisePicture(o.exercise?.name ?: o.target, size = 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T(harderLabel(o), Theme.body(14.5f))
                if (o.why.isNotEmpty()) T(o.why, Theme.meta(12f), Theme.muted)
            }
            CIconButton(if (applied) "checkmark.circle.fill" else "plus.circle", if (applied) "Added" else "Add it", if (applied) Theme.muted else Theme.green, 26.dp, enabled = !applied) { onApply(i, o) }
        }
    }
    if (!h.loading && h.error == null && h.options.isEmpty()) T("Nothing to add today — finish strong.", Theme.body(14f), Theme.muted)
}

@Composable
private fun HarderButton(onClick: () -> Unit) {
    Row(
        Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(Theme.radius))
            .drawBehind {
                drawRoundRect(Theme.amber.copy(alpha = 0.5f), cornerRadius = CornerRadius(Theme.radius.toPx()),
                    style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))))
            }
            .clickable(onClick = onClick).semantics { contentDescription = "Make it harder" }.padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(sf("flame.fill"), null, tint = Theme.amber, modifier = Modifier.size(20.dp))
        T("Harder", Theme.head(16f, FontWeight.SemiBold), Theme.amber)
    }
}

/** [[i]] or [[i, partner]] in plan order — like the web's renderedIdx walk. */
private fun groupedExercises(exs: List<Plan.Exercise>): List<List<Int>> {
    val seen = HashSet<Int>()
    val out = ArrayList<List<Int>>()
    exs.forEachIndexed { i, ex ->
        if (i in seen) return@forEachIndexed
        val partner = if (ex.superset.isEmpty()) null else exs.indices.firstOrNull { it != i && exs[it].superset == ex.superset }
        if (partner != null && partner > i) { seen.add(i); seen.add(partner); out.add(listOf(i, partner)) }
        else { seen.add(i); out.add(listOf(i)) }
    }
    return out
}

private fun harderLabel(o: Gemini.IntensifyOption): String {
    fun w(ex: Plan.Exercise) = if (ex.suggestedWeight.isEmpty()) "" else " @ ${ex.suggestedWeight}"
    return when (o.kind) {
        "add" -> o.exercise?.let { "Add ${it.name} — ${it.sets}×${it.reps}${w(it)}" } ?: "Add an exercise"
        "extraSet" -> "One more set of ${o.target}"
        else -> o.exercise?.let { "Swap ${o.target} → ${it.name} — ${it.sets}×${it.reps}${w(it)}" } ?: "Swap ${o.target}"
    }
}

@Composable
private fun WCard(content: @Composable () -> Unit) {
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

/** kg, reps, min, km: 76 dp, less on a narrow phone. */
@Composable
private fun RowScope.NumField(value: String, placeholder: String, decimal: Boolean = true, onChange: (String) -> Unit) {
    SetField(value, placeholder, decimal, 15f, Modifier.weight(1f, fill = false), onChange)
}

@Composable
private fun SmallChip(title: String, on: Boolean = false, onClick: () -> Unit) {
    T(title, Theme.body(13f, if (on) FontWeight.SemiBold else FontWeight.Normal), if (on) Theme.bg else Theme.text,
        Modifier.clip(CircleShape).background(if (on) Theme.green else Theme.bgPill).clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 7.dp), maxLines = 1)
}

@Composable
private fun SheetItem(title: String, icon: String, color: Color = Theme.text, enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(sf(icon), null, tint = if (enabled) color else Theme.dim, modifier = Modifier.size(22.dp))
        T(title, Theme.body(16f), if (enabled) color else Theme.dim)
    }
}

private fun loadBitmap(f: File, maxSide: Int): Bitmap? = try {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, o)
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / sample > maxSide) sample *= 2
    BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
} catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

/** Your own form photo or clip, in the place of the body picture. */
@Composable
private fun MediaThumb(m: MediaStore.Item) {
    val bmp by produceState<Bitmap?>(null, m.file.path, m.file.lastModified()) { value = if (m.isVideo) null else withContext(Dispatchers.IO) { loadBitmap(m.file, 300) } }
    Box(Modifier.size(60.dp).clip(RoundedCornerShape(Theme.radiusSm)).background(Theme.bgPill), contentAlignment = Alignment.Center) {
        bmp?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (m.isVideo) Icon(sf("play.fill"), null, tint = Color.White, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun MediaViewer(m: MediaStore.Item, onClose: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (m.isVideo) {
                AndroidView({ c ->
                    VideoView(c).apply {
                        setVideoPath(m.file.path)
                        setMediaController(MediaController(c).also { it.setAnchorView(this) })
                        setOnPreparedListener { it.isLooping = true; start() }
                    }
                }, Modifier.fillMaxSize().align(Alignment.Center), onRelease = { it.stopPlayback() })
            } else {
                val bmp by produceState<Bitmap?>(null, m.file.path) { value = withContext(Dispatchers.IO) { loadBitmap(m.file, 2048) } }
                bmp?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
            }
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 36.dp, end = 12.dp).size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f))
                    .clickable(onClick = onClose).semantics { contentDescription = "Close photo" },
                contentAlignment = Alignment.Center,
            ) { Icon(sf("xmark"), null, tint = Color.White, modifier = Modifier.size(22.dp)) }
        }
    }
}

@Composable
private fun RestBar(timer: RestTimer, modifier: Modifier, onSkip: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timer) { while (true) { now = System.currentTimeMillis(); delay(250) } }
    val remaining = ceil((timer.endsAt - now) / 1000.0).toInt()
    val frac = (remaining / timer.total).coerceIn(0.0, 1.0).toFloat()
    val over = remaining <= 0
    val fill by animateFloatAsState(if (over) 1f else frac, tween(250, easing = LinearEasing), label = "rest")
    // a glass capsule; the amber fill drains as the rest runs out and turns green at GO
    Box(
        modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().height(60.dp).glass()
            .clip(CircleShape).semantics { contentDescription = "Rest timer" },
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fill.coerceAtLeast(0.12f)).clip(CircleShape).background((if (over) Theme.green else Theme.amber).copy(alpha = 0.3f)))
        Row(Modifier.fillMaxSize().padding(start = 22.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val r = maxOf(remaining, 0)
            T(if (over) "GO" else fmt("%d:%02d", r / 60, r % 60), Theme.data(24f), if (over) Theme.green else Theme.text)
            T(if (over) "Next set · ${timer.exName}" else timer.exName, Theme.body(14f), Theme.textBody, Modifier.weight(1f), maxLines = 1)
            OutlineButton("Skip", color = Theme.text, onClick = onSkip)
        }
    }
}
