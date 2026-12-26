package com.expdeath.coach.ui.screens

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.expdeath.coach.ai.Gemini
import com.expdeath.coach.app.AppSheet
import com.expdeath.coach.app.AppState
import com.expdeath.coach.models.JSONValue
import com.expdeath.coach.models.SavedWorkout
import com.expdeath.coach.models.Session
import com.expdeath.coach.models.Workouts
import com.expdeath.coach.persistence.LocalStore
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.sync.Cloud
import com.expdeath.coach.ui.BigButton
import com.expdeath.coach.ui.CIconButton
import com.expdeath.coach.ui.CapsText
import com.expdeath.coach.ui.Caption
import com.expdeath.coach.ui.CoachCard
import com.expdeath.coach.ui.CoachScreen
import com.expdeath.coach.ui.CoachSwitch
import com.expdeath.coach.ui.CoachTextField
import com.expdeath.coach.ui.ConfirmDialog
import com.expdeath.coach.ui.DayBody
import com.expdeath.coach.ui.DayDots
import com.expdeath.coach.ui.ErrorBox
import com.expdeath.coach.ui.ExercisePicture
import com.expdeath.coach.ui.Fill
import com.expdeath.coach.ui.HGap
import com.expdeath.coach.ui.Hairline
import com.expdeath.coach.ui.IconLabel
import com.expdeath.coach.ui.IconStat
import com.expdeath.coach.ui.IconWell
import com.expdeath.coach.ui.InfoButton
import com.expdeath.coach.ui.MoreMenu
import com.expdeath.coach.ui.OutlineButton
import com.expdeath.coach.ui.RoundIconButton
import com.expdeath.coach.ui.ScreenHeader
import com.expdeath.coach.ui.SegGroup
import com.expdeath.coach.ui.T
import com.expdeath.coach.ui.TextButtonC
import com.expdeath.coach.ui.Theme
import com.expdeath.coach.ui.WorkoutCard
import com.expdeath.coach.ui.panel
import com.expdeath.coach.ui.sf
import com.expdeath.coach.ui.tap
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** My workouts — ports Workouts.jsx: the saved-workout library (yours and
 *  your trainer's), the weekday schedule, daily add-ons, and the coach that
 *  builds them from a program, a photo of one, or a description. Everything
 *  is account state in Firestore, shared with the other apps. */
@Composable
fun WorkoutsScreen(app: AppState, openId: String?) {
    val opened = remember(openId) { openId?.let { Workouts.get(it) } }
    var mode by remember { mutableStateOf(if (opened != null) "edit" else "list") }
    var draft by remember { mutableStateOf(opened ?: SavedWorkout()) }
    var drafts by remember { mutableStateOf(listOf<SavedWorkout>()) }
    var coachMsg by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<SavedWorkout?>(null) }
    val scope = rememberCoroutineScope()

    fun back() = when (mode) {
        "list" -> app.screen = app.workoutsFrom
        "review" -> mode = "build"
        else -> mode = "list"
    }
    // the editor, builder and review step back inside this screen first
    BackHandler(mode != "list") { back() }

    fun save() {
        val saved = Workouts.save(draft)
        LocalStore.logEvent("workout_saved", mapOf(
            "id" to JSONValue.Str(saved.id), "kind" to JSONValue.Str(saved.kind), "source" to JSONValue.Str(saved.source),
            "exercises" to JSONValue.Num(saved.exercises.size.toDouble()), "days" to JSONValue.Num(saved.days.size.toDouble()),
        ))
        mode = "list"
    }

    CoachScreen {
        key(mode) {
            Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (mode) {
                    "edit" -> WorkoutEditor(draft, { draft = it }, ::save) { mode = "list" }
                    "build" -> WorkoutBuilder(app.history, ::back) { res ->
                        drafts = res.workouts
                        coachMsg = res.message
                        mode = "review"
                    }
                    "review" -> Review(drafts, coachMsg, { drafts = it }, ::back) {
                        drafts.forEach { Workouts.save(it) }
                        LocalStore.logEvent("workouts_imported", mapOf("count" to JSONValue.Num(drafts.size.toDouble()), "source" to JSONValue.Str(drafts.firstOrNull()?.source ?: "")))
                        drafts = emptyList()
                        mode = "list"
                    }
                    else -> {
                        val all = Workouts.list()
                        ScreenHeader("My workouts", onBack = ::back)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            BigButton("Build with coach", Modifier.weight(1f), icon = "brain.head.profile") { if (Cloud.aiReady) mode = "build" else app.sheet = AppSheet.Pro }
                            OutlineButton("New", Modifier.heightIn(min = 54.dp), "plus") { draft = SavedWorkout(exercises = listOf(SavedWorkout.Exercise())); mode = "edit" }
                        }
                        if (all.any { it.days.isNotEmpty() || it.isAddOn }) WeekPlan(all)
                        if (all.isEmpty()) HowItWorks()
                        // sessions first, then add-ons
                        for (w in all.filter { !it.isAddOn } + all.filter { it.isAddOn }) {
                            LibraryCard(w, { draft = w; mode = "edit" }, { deleting = w }) { scope.launch { app.startSavedWorkout(w.id) } }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { w -> ConfirmDialog("Delete ${w.name}?", "Delete", { deleting = null }) { Workouts.delete(w.id) } }
}

@Composable
private fun LibraryCard(w: SavedWorkout, onEdit: () -> Unit, onDelete: () -> Unit, onStart: () -> Unit) {
    Box(Modifier.tap(onEdit)) {
        WorkoutCard(
            w.name, w.exercises.map { it.name }, w.exercises, if (w.isAddOn) Theme.green else Theme.amber,
            badges = {
                if (!w.isAddOn || w.source == "trainer") WorkoutBadges(w)
                DayDots(if (w.isAddOn && w.days.isEmpty()) Workouts.weekOrder else w.days)
            },
            corner = { MoreMenu("Options for ${w.name}", listOf(Triple("Edit", "pencil", onEdit), Triple("Delete", "trash", onDelete)), dangerLast = true) },
        ) { if (!w.isAddOn) RoundIconButton("play.fill", "Start ${w.name}", 52.dp, word = "Start", onClick = onStart) }
    }
}

/** An empty library: photo or words in, workouts out. */
@Composable
private fun HowItWorks() {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconWell("camera.fill", size = 58.dp)
            Icon(sf("arrow.right"), null, tint = Theme.dim)
            IconWell("brain.head.profile", size = 58.dp)
            Icon(sf("arrow.right"), null, tint = Theme.dim)
            IconWell("dumbbell.fill", Theme.green, 58.dp)
        }
        T("A photo of a program becomes your workouts.", Theme.body(15f), Theme.muted, align = TextAlign.Center)
    }
}

/** Whose it is and whether the coach may change it: a person with a name,
 *  and a wand (adapts) or a lock (kept as written). */
@Composable
fun WorkoutBadges(w: SavedWorkout) {
    if (w.source == "trainer") IconStat("person.fill", w.trainer.ifEmpty { "Trainer" }, "Trainer", tint = Theme.green)
    if (!w.isAddOn) {
        val tint = if (w.adapt) Theme.amberText else Theme.muted
        Row(
            Modifier.clearAndSetSemantics { contentDescription = if (w.adapt) "The coach adapts it" else "Kept exactly as written" },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(sf(if (w.adapt) "wand.and.stars" else "lock.fill"), null, tint = tint, modifier = Modifier.size(15.dp))
            Caption(if (w.adapt) "adapts" else "fixed", tint, 12f)
        }
    }
}

/** Mon–Sun: the muscles each day works (add-ons as a green dot). */
@Composable
private fun WeekPlan(all: List<SavedWorkout>) {
    val today = LocalDate.now(Helpers.zone).dayOfWeek.value % 7
    Row(Modifier.fillMaxWidth().panel().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (d in Workouts.weekOrder) {
            val s = all.filter { !it.isAddOn && d in it.days }
            val a = all.filter { it.isAddOn && (it.days.isEmpty() || d in it.days) }
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(Theme.radiusSm)).background(if (d == today) Theme.amberBg else Color.Transparent)
                    .clearAndSetSemantics { contentDescription = "${Workouts.weekdays[d]}: ${(s + a).joinToString(", ") { it.name }.ifEmpty { "rest" }}" }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CapsText(Workouts.weekdays[d].take(1), if (d == today) Theme.amberText else Theme.muted, 12f)
                DayBody(s.flatMap { w -> w.exercises.map { it.name } }, 68.dp)
                Box(Modifier.size(6.dp).clip(CircleShape).background(if (a.isEmpty()) Color.Transparent else Theme.green))
            }
        }
    }
}

/** Workout / daily add-on, and the weekdays it's on. */
@Composable
private fun KindAndDays(w: SavedWorkout, onChange: (SavedWorkout) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.weight(1f)) { SegGroup(listOf("session" to "Workout", "addon" to "Add-on"), w.kind) { onChange(w.copy(kind = it)) } }
            InfoButton("A workout shows up on Today on its days, or start it whenever you like. An add-on, like daily core, joins your session on its days — no days picked means every session.", "Workout or add-on?")
        }
        Row(Modifier.padding(vertical = 4.dp)) {
            for (d in Workouts.weekOrder) {
                val on = d in w.days
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(if (on) Theme.amber else Theme.bgPill)
                            .clickable { onChange(w.copy(days = if (on) w.days - d else w.days + d)) }.semantics { contentDescription = Workouts.weekdays[d]; selected = on },
                        contentAlignment = Alignment.Center,
                    ) { T(Workouts.weekdays[d].take(1), Theme.head(16f, FontWeight.Bold), if (on) Theme.onAmber else Theme.textBody, maxLines = 1) }
                }
            }
        }
    }
}

// ── Editor ──────────────────────────────────────────────────────────

@Composable
private fun WorkoutEditor(draft: SavedWorkout, onChange: (SavedWorkout) -> Unit, onSave: () -> Unit, onCancel: () -> Unit) {
    fun setEx(i: Int, f: (SavedWorkout.Exercise) -> SavedWorkout.Exercise) = onChange(draft.copy(exercises = draft.exercises.mapIndexed { j, e -> if (j == i) f(e) else e }))
    fun move(i: Int, dir: Int) {
        val j = i + dir
        if (j !in draft.exercises.indices) return
        val l = draft.exercises.toMutableList()
        val tmp = l[i]; l[i] = l[j]; l[j] = tmp
        onChange(draft.copy(exercises = l))
    }
    ScreenHeader(if (draft.id.isEmpty()) "New workout" else "Edit workout", onBack = onCancel)
    CoachCard {
        CoachTextField(draft.name, { onChange(draft.copy(name = it)) }, "Name, e.g. Leg day", capitalization = KeyboardCapitalization.Words)
        Box(Modifier.padding(top = 4.dp)) { KindAndDays(draft, onChange) }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(sf("person.fill"), "Who wrote it?", tint = Theme.muted, modifier = Modifier.size(24.dp))
            Box(Modifier.weight(1f)) { SegGroup(listOf("me" to "Me", "trainer" to "My trainer"), draft.source) { onChange(draft.copy(source = it)) } }
        }
        if (draft.source == "trainer") CoachTextField(draft.trainer, { onChange(draft.copy(trainer = it)) }, "Trainer's name", capitalization = KeyboardCapitalization.Words)
        if (!draft.isAddOn) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(sf(if (draft.adapt) "wand.and.stars" else "lock.fill"), null, tint = if (draft.adapt) Theme.amberText else Theme.muted, modifier = Modifier.size(24.dp))
            T("Coach adapts it", Theme.body(15f, FontWeight.Medium))
            InfoButton("On: on a tired or sore day the coach may ease or trim it, and tells you what changed.\n\nOff: kept exactly as written — the coach only fills in weights and flags recovery.", "What adapting means")
            Fill()
            CoachSwitch(draft.adapt, "Coach adapts it") { onChange(draft.copy(adapt = it)) }
        }
        CoachTextField(draft.notes, { onChange(draft.copy(notes = it)) }, "Notes", singleLine = false, maxLines = 5)
    }
    CoachCard {
        draft.exercises.forEachIndexed { i, e ->
            if (i > 0) Hairline(Modifier.padding(vertical = 4.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    ExercisePicture(e.name, size = 40.dp)
                    HGap(6.dp)
                    CoachTextField(e.name, { v -> setEx(i) { it.copy(name = v) } }, "Exercise", Modifier.weight(1f), capitalization = KeyboardCapitalization.Words)
                    CIconButton("chevron.up", "Move up", enabled = i > 0, modifier = Modifier.width(32.dp)) { move(i, -1) }
                    CIconButton("chevron.down", "Move down", enabled = i < draft.exercises.size - 1, modifier = Modifier.width(32.dp)) { move(i, 1) }
                    CIconButton("xmark", "Remove exercise", modifier = Modifier.width(32.dp)) { onChange(draft.copy(exercises = draft.exercises.filterIndexed { j, _ -> j != i })) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Small("Sets", e.sets.toString(), "3", Modifier.weight(1f), KeyboardType.Number) { v -> setEx(i) { it.copy(sets = v.filter { c -> c.isDigit() }.take(2).toIntOrNull() ?: 3) } }
                    Small("Reps", e.reps, "8-10", Modifier.weight(1f)) { v -> setEx(i) { it.copy(reps = v) } }
                    Small("Weight", e.weight, "auto", Modifier.weight(1f)) { v -> setEx(i) { it.copy(weight = v) } }
                    Small("Rest", e.rest, "90s", Modifier.weight(1f)) { v -> setEx(i) { it.copy(rest = v) } }
                }
                CoachTextField(e.notes, { v -> setEx(i) { it.copy(notes = v) } }, "Cue", style = Theme.body(14f), padH = 10.dp, padV = 8.dp, bordered = false)
            }
        }
        OutlineButton("Add exercise", Modifier.fillMaxWidth().padding(top = 6.dp), "plus") { onChange(draft.copy(exercises = draft.exercises + SavedWorkout.Exercise())) }
    }
    BigButton("Save workout", enabled = draft.name.isNotBlank() && draft.exercises.any { it.name.isNotBlank() }, onClick = onSave)
}

@Composable
private fun Small(label: String, value: String, placeholder: String, modifier: Modifier, keyboard: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        CapsText(label, Theme.dim, 10.5f)
        CoachTextField(value, onChange, placeholder, keyboard = keyboard, capitalization = KeyboardCapitalization.None, style = Theme.body(14f), padH = 10.dp, padV = 8.dp, bordered = false)
    }
}

// ── What the coach built ────────────────────────────────────────────

@Composable
private fun Review(drafts: List<SavedWorkout>, message: String, onChange: (List<SavedWorkout>) -> Unit, onBack: () -> Unit, onSave: () -> Unit) {
    ScreenHeader("Review", onBack = onBack)
    if (message.isNotEmpty()) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Theme.radius)).background(Theme.bgCard).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        IconWell("brain.head.profile", size = 32.dp)
        T(message, Theme.body(14f), Theme.textBody)
    }
    drafts.forEachIndexed { i, w ->
        CoachCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoachTextField(w.name, { v -> onChange(drafts.mapIndexed { j, d -> if (j == i) d.copy(name = v) else d }) }, modifier = Modifier.weight(1f), style = Theme.body(16f, FontWeight.SemiBold))
                CIconButton("xmark", "Remove") { onChange(drafts.filterIndexed { j, _ -> j != i }) }
            }
            KindAndDays(w) { nw -> onChange(drafts.mapIndexed { j, d -> if (j == i) nw else d }) }
            ExerciseSummary(w.exercises)
        }
    }
    BigButton(if (drafts.size > 1) "Save all ${drafts.size}" else "Save workout", enabled = drafts.isNotEmpty(), onClick = onSave)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TextButtonC("Start over", Theme.muted, onClick = onBack) }
}

/** ≤1600px JPEG — only sent to Gemini to read, never stored. */
private fun jpeg(bmp: Bitmap): ByteArray {
    val scale = minOf(1f, 1600f / maxOf(bmp.width, bmp.height))
    val b = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
    return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}

/** Paste a program, add a photo of it, or describe what you want. */
@Composable
private fun WorkoutBuilder(history: List<Session>, onBack: () -> Unit, onBuilt: (Gemini.BuiltWorkouts) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf("trainer") }
    var trainer by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            photo = withContext(Dispatchers.IO) {
                try { ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE } } catch (_: Exception) { null }
            }
        }
    }
    ScreenHeader("Build with coach", onBack = onBack)
    CoachCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.weight(1f)) { SegGroup(listOf("trainer" to "Copy a program", "me" to "Describe it"), source) { source = it } }
            InfoButton(
                if (source == "trainer") "The coach copies the program exactly — every exercise, set and rep — and splits a multi-day plan into separate workouts."
                else "The coach builds it around your goals, equipment and history.", "How it works",
            )
        }
        if (source == "trainer") CoachTextField(trainer, { trainer = it }, "Trainer's name", capitalization = KeyboardCapitalization.Words)
        CoachTextField(text, { text = it }, if (source == "trainer") "Day A — Mon\nBench press 4x6 @ 70kg, rest 2 min\n…" else "Upper body with dumbbells, 45 min, Mon and Thu", singleLine = false, minLines = 5, maxLines = 12)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlineButton(if (photo == null) "Photo" else "Change", icon = "camera.fill") {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            photo?.let { p ->
                Image(p.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(Theme.radiusSm)))
                TextButtonC("Remove", Theme.muted, Theme.body(13.5f)) { photo = null }
            }
        }
        if (photo != null) IconLabel("lock.fill", "Read by the coach, not stored", Theme.dim, Theme.meta(12f), 13.dp)
        if (error.isNotEmpty()) ErrorBox(error)
        BigButton(if (busy) "The coach is reading it…" else "Build my workouts", Modifier.alpha(if (busy) 0.6f else 1f), enabled = !busy && (text.isNotBlank() || photo != null)) {
            scope.launch {
                busy = true; error = ""
                try {
                    val img = photo?.let { withContext(Dispatchers.Default) { jpeg(it) } }
                    val res = Gemini.buildWorkouts(text, img, source, history)
                    onBuilt(res.copy(workouts = res.workouts.map { it.copy(source = source, trainer = if (source == "trainer") trainer else "") }))
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    error = e.message?.ifEmpty { null } ?: "The coach couldn't build that — try again."
                }
                busy = false
            }
        }
    }
}
