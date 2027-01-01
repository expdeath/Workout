package com.expdeath.coach.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.units.Energy
import com.expdeath.coach.app.AppState
import com.expdeath.coach.app.Screen
import com.expdeath.coach.models.Checkin
import com.expdeath.coach.models.JSONValue
import com.expdeath.coach.models.SavedWorkout
import com.expdeath.coach.models.Workouts
import com.expdeath.coach.persistence.LocalStore
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.sync.HealthIngest
import com.expdeath.coach.ui.AskRow
import com.expdeath.coach.ui.BigButton
import com.expdeath.coach.ui.Body
import com.expdeath.coach.ui.BodyFigure
import com.expdeath.coach.ui.BodyPicker
import com.expdeath.coach.ui.BodySide
import com.expdeath.coach.ui.BodySpot
import com.expdeath.coach.ui.CIconButton
import com.expdeath.coach.ui.CapsText
import com.expdeath.coach.ui.CoachCard
import com.expdeath.coach.ui.CoachScreen
import com.expdeath.coach.ui.CoachTextField
import com.expdeath.coach.ui.ErrorBox
import com.expdeath.coach.ui.ExercisePicture
import com.expdeath.coach.ui.FaceChoice
import com.expdeath.coach.ui.FitText
import com.expdeath.coach.ui.FoldToggle
import com.expdeath.coach.ui.HealthChips
import com.expdeath.coach.ui.IconChoice
import com.expdeath.coach.ui.MuscleMap
import com.expdeath.coach.ui.ReadinessBar
import com.expdeath.coach.ui.ScreenHeader
import com.expdeath.coach.ui.SegGroup
import com.expdeath.coach.ui.SliderNumber
import com.expdeath.coach.ui.StepSlider
import com.expdeath.coach.ui.T
import com.expdeath.coach.ui.Theme
import com.expdeath.coach.ui.WorksPair
import com.expdeath.coach.ui.moodColor
import com.expdeath.coach.ui.panel
import com.expdeath.coach.ui.sf

private val focuses = listOf(
    Triple("", "Auto", "brain.head.profile"), Triple("lift", "Lift", "dumbbell.fill"), Triple("cardio", "Cardio", "figure.run"),
    Triple("core", "Core", "figure.core.training"), Triple("stretch", "Stretch", "figure.flexibility"), Triple("surprise", "Surprise", "dice.fill"),
)

/** Ports CheckIn.jsx — the pre-session check-in, asked in pictures: a body
 *  for what you'll train, faces for how you feel, a body to tap where it's
 *  sore. Pre-set for a normal day (AppState.buildDefaultCheckin); submitting
 *  hands AppState.ci to the AI via generateWorkout. */
@Composable
fun CheckInScreen(app: AppState) {
    // auto-open the extras when health data was pre-filled
    var autoFilled by remember { mutableStateOf(!app.ci.health.isNullOrEmpty()) }
    var showMore by remember { mutableStateOf(autoFilled) }
    val ci = app.ci
    val all = Workouts.list()
    val sessions = all.filter { !it.isAddOn }
    val picked = sessions.firstOrNull { it.id == ci.templateId }
    fun set(f: (Checkin) -> Checkin) { app.ci = f(app.ci) }

    CoachScreen {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ScreenHeader("Check-in", onBack = { app.screen = Screen.Home }, "square.grid.2x2", "Library", "My workouts") { app.openWorkouts(Screen.CheckIn) }
            // why there is no session — up here, because the screen opens at its top
            if (app.error.isNotEmpty()) ErrorBox(app.error, Modifier.padding(horizontal = 16.dp))
            if (sessions.isNotEmpty()) WorkoutStrip(app, sessions, all)
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                for (a in all.filter { it.isAddOn }) AddOnRow(a, a.id in ci.addOnIds) { on -> set { it.copy(addOnIds = if (on) it.addOnIds + a.id else it.addOnIds - a.id) } }

                CoachCard(Modifier.animateContentSize(), padding = 12.dp) {
                    val e = ci.energy
                    val tint = moodColor(if (e >= 7) 1.0 else if (e >= 4) 0.0 else -1.0)
                    AskRow("battery.${if (e >= 9) 100 else if (e >= 7) 75 else if (e >= 5) 50 else if (e >= 3) 25 else 0}percent", "Energy", tint) {
                        StepSlider(e, color = tint, label = "Energy", modifier = Modifier.weight(1f)) { v -> set { it.copy(energy = v) } }
                        SliderNumber(e, tint, 26f)
                    }
                    AskRow("moon.zzz.fill", "Sleep") { FaceChoice(listOf("Great" to 1.0, "OK" to 0.0, "Poor" to -1.0), ci.sleep) { v -> set { it.copy(sleep = v) } } }
                    AskRow("figure.arms.open", "Soreness") { FaceChoice(listOf("None" to 1.0, "Light" to 0.0, "Very sore" to -1.0), ci.soreness) { v -> set { it.copy(soreness = v) } } }
                    if (ci.soreness != "None") Box(Modifier.padding(vertical = 6.dp)) { BodyPicker(ci.soreAreas) { v -> set { it.copy(soreAreas = v) } } }
                    AskRow("clock", "Minutes") {
                        Box(Modifier.weight(1f)) { SegGroup(listOf("30" to "30", "45" to "45", "60" to "60", "75" to "75+"), ci.timeAvail) { v -> set { it.copy(timeAvail = v) } } }
                    }
                }

                FoldToggle(showMore, "More", "Less", if (showMore) "Fewer details" else "More details") { showMore = !showMore }
                if (showMore) MoreDetails(app, picked, autoFilled, ::set) { autoFilled = true }

                ReadinessBar(Helpers.quickReadiness(ci), "Readiness", Modifier.padding(horizontal = 4.dp).padding(top = 6.dp))
                BigButton(picked?.let { "Start ${it.name}" } ?: "Build session") { app.generateWorkout(app.ci) }
            }
        }
    }
}

// ── What you'll train ───────────────────────────────────────────────

/** Today's workout: the coach plans it, or one of the saved ones (today's
 *  scheduled one pre-picked and marked with a calendar). */
@Composable
private fun WorkoutStrip(app: AppState, sessions: List<SavedWorkout>, all: List<SavedWorkout>) {
    val scheduled = Workouts.scheduledFor(Helpers.todayStr(), all).sessions.map { it.id }.toSet()
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WorkoutTile(app, "", "Coach", "Coach plans it") { Icon(sf("brain.head.profile"), null, tint = Theme.amberText, modifier = Modifier.size(52.dp)) }
        // today's first, so it's never off the edge
        for (w in sessions.sortedBy { it.id !in scheduled }) {
            val today = w.id in scheduled
            WorkoutTile(app, w.id, w.name, w.name + if (today) ", today" else "", today) { WorksPair(w.exercises.map { it.name }, 88.dp) }
        }
    }
}

@Composable
private fun WorkoutTile(app: AppState, id: String, name: String, spoken: String, today: Boolean = false, picture: @Composable () -> Unit) {
    val on = app.ci.templateId == id
    Box(
        Modifier.width(112.dp).panel(if (on) Theme.amberBg else Theme.bgCard, if (on) Theme.amber else Theme.border)
            .clickable { app.ci = app.ci.copy(templateId = id) }.semantics { contentDescription = spoken; selected = on },
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.height(88.dp), contentAlignment = Alignment.Center) { picture() }
            T(name, Theme.body(14f, if (on) FontWeight.Bold else FontWeight.Medium), if (on) Theme.amberText else Theme.textBody, maxLines = 1)
        }
        if (today) Icon(sf("calendar"), null, tint = Theme.amberText, modifier = Modifier.align(Alignment.TopEnd).padding(7.dp).size(16.dp))
    }
}

@Composable
private fun AddOnRow(a: SavedWorkout, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().panel(if (on) Theme.amberBg else Theme.bgCard, if (on) Theme.amber else Theme.border)
            .clickable { onChange(!on) }.semantics { contentDescription = "Add-on: ${a.name}"; selected = on }.padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExercisePicture(a.exercises.firstOrNull()?.name ?: a.name, size = 38.dp)
        T(a.name, Theme.body(15f, FontWeight.Medium), modifier = Modifier.weight(1f), maxLines = 1)
        Icon(sf(if (on) "checkmark.circle.fill" else "plus.circle"), null, tint = if (on) Theme.amber else Theme.muted, modifier = Modifier.size(26.dp))
    }
}

// ── More ────────────────────────────────────────────────────────────

@Composable
private fun MoreDetails(app: AppState, picked: SavedWorkout?, autoFilled: Boolean, set: ((Checkin) -> Checkin) -> Unit, onPasted: () -> Unit) {
    val ci = app.ci
    CoachCard(padding = 12.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BodyToggle("Tight back", if (ci.backTight) "✓ Lower back tight" else "Lower back tight?", ci.backTight, Theme.red, BodySide.Back, setOf(BodySpot.LowerBack)) { set { it.copy(backTight = !it.backTight) } }
            app.muscleGap?.let { gap ->
                val on = ci.prioritizeMuscle.isNotEmpty()
                val group = gap.group.lowercase()
                BodyToggle(
                    "${gap.lastDaysAgo} days", if (on) "✓ Prioritizing $group" else "Prioritize $group? ${gap.lastDaysAgo} days since last trained", on, Theme.amber,
                    if (gap.group == "Back") BodySide.Back else BodySide.Front, MuscleMap.ofGroup(gap.group),
                ) { set { it.copy(prioritizeMuscle = if (on) "" else gap.group) } }
            }
        }
        // a saved workout sets its own focus
        if (picked == null) AskRow("scope", "Focus") { IconChoice(focuses, ci.wish) { v -> set { it.copy(wish = v) } } }
        HealthAsk(app, autoFilled, set, onPasted)
        AskRow("scalemass.fill", "Weight") {
            CoachTextField(ci.bodyKg, { v -> set { it.copy(bodyKg = v.filter { c -> c.isDigit() || c == '.' }.take(6)) } }, "kg", Modifier.weight(1f).semantics { contentDescription = "Body weight, kg" }, keyboard = KeyboardType.Decimal)
        }
        AskRow("text.bubble.fill", "Note") { CoachTextField(ci.notes, { v -> set { it.copy(notes = v) } }, "Anything else?", Modifier.weight(1f)) }
    }
}

/** A yes/no shown on the body: the spot it's about, lit when it's on. */
@Composable
private fun RowScope.BodyToggle(title: String, spoken: String, on: Boolean, color: Color, side: BodySide, spots: Set<BodySpot>, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Theme.radiusSm)
    Row(
        Modifier.weight(1f).clip(shape).background(if (on) color.copy(alpha = 0.12f) else Theme.bgPill).border(1.dp, if (on) color else Color.Transparent, shape)
            .clickable(onClick = onClick).semantics { contentDescription = spoken; selected = on }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BodyFigure(62.dp, side, if (on) Body.lit(spots, color = color) else Body.lit(emptySet(), spots, color), Body.torso)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FitText(title, Theme.body(14f, FontWeight.Medium), if (on) color else Theme.textBody)
            Icon(sf(if (on) "checkmark.circle.fill" else "circle"), null, tint = if (on) color else Theme.dim, modifier = Modifier.size(20.dp))
        }
    }
}

/** Today's watch numbers as icons; the pencil opens the raw text. */
@Composable
private fun HealthAsk(app: AppState, autoFilled: Boolean, set: ((Checkin) -> Checkin) -> Unit, onPasted: () -> Unit) {
    val ctx = LocalContext.current
    var typing by remember { mutableStateOf(false) }
    val text = app.ci.health ?: ""
    val fromWatch = autoFilled && text.isNotEmpty()

    /** pasteHealth() + storeTodaysHealth(): today's health row keeps the raw
     *  text so Stats/AI context see it on later plans too. */
    fun paste() {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()
        if (clip.isNullOrEmpty()) return
        // today's text + every number it carries on today's row (storeTodaysHealth)
        val t = HealthIngest.storeToday(clip)
        LocalStore.logEvent("health_pasted", mapOf("chars" to JSONValue.Num(t.length.toDouble())))
        set { it.copy(health = t) }
        onPasted()
    }

    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(62.dp).semantics(mergeDescendants = true) { contentDescription = if (fromWatch) "Loaded from your watch" else "Health data" }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(sf("applewatch"), null, tint = if (fromWatch) Theme.green else Theme.muted, modifier = Modifier.size(25.dp))
            CapsText("Health", Theme.muted, 10f)
        }
        HealthChips(text, Modifier.weight(1f))
        Row {
            CIconButton("doc.on.clipboard", "Paste health data", word = "Paste") { paste() }
            CIconButton("pencil", "Edit health data", if (typing) Theme.amberText else Theme.muted, word = "Edit") { typing = !typing }
        }
    }
    if (typing) CoachTextField(text, { v -> set { it.copy(health = v) } }, "Sleep, HRV, resting HR…", singleLine = false, minLines = 3, maxLines = 8)
}
