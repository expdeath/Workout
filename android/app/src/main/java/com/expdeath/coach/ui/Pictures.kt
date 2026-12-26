package com.expdeath.coach.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.expdeath.coach.models.Workouts
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.stats.Stats
import com.expdeath.coach.stats.formatted
import com.expdeath.coach.stats.rounded

// Pictures that stand in for words (Pictures.swift): faces for how something
// feels, rings for how far along you are, an icon beside a number instead of
// a label — and an ⓘ for the explanations that used to sit on the screen.
// The body itself is in BodyMap.kt.

/** The same picture for the same thing everywhere. */
object Pic {
    const val EFFORT = "gauge.with.dots.needle.67percent"
    const val SETS = "square.stack.3d.up"
    const val REST = "timer"
    const val VOLUME = "scalemass"
}

/** How far along, as a ring around a picture. */
@Composable
fun Ring(fraction: Double, color: Color = Theme.amber, size: Dp = 44.dp, line: Dp = 4.dp, content: @Composable BoxScope.() -> Unit = {}) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = line.toPx()
            val box = Size(this.size.width - w, this.size.height - w)
            drawArc(Theme.bgHigh, 0f, 360f, false, Offset(w / 2, w / 2), box, style = Stroke(w))
            if (fraction > 0) drawArc(color, -90f, 360f * fraction.coerceIn(0.0, 1.0).toFloat(), false, Offset(w / 2, w / 2), box, style = Stroke(w, cap = StrokeCap.Round))
        }
        content()
    }
}

/** The one small word that names an icon. */
@Composable
fun Caption(word: String, color: Color = Theme.muted, size: Float = 11.5f, modifier: Modifier = Modifier) {
    FitText(word, Theme.meta(size, FontWeight.Medium), color, modifier, align = TextAlign.Center)
}

/** An icon with its word under it, for the bars: they keep their height, so
 *  the word doesn't grow with the system's text size. */
@Composable
fun BarIcon(icon: String, word: String, color: Color = Theme.text, modifier: Modifier = Modifier) {
    val fixed = 10 / LocalDensity.current.fontScale
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Icon(sf(icon), null, tint = color, modifier = Modifier.size(20.dp))
        Text(word, style = Theme.body(fixed, FontWeight.Medium), color = Theme.textBody, maxLines = 1, softWrap = false)
    }
}

/** A number with a picture and a small word: ⏱ 55 min. TalkBack says the
 *  full `label`. `word` stays empty when the value explains itself. */
@Composable
fun IconStat(icon: String, value: String, label: String, word: String = "", tint: Color = Theme.muted, color: Color = Theme.textBody, size: Float = 14f) {
    Row(
        Modifier.clearAndSetSemantics { contentDescription = "$label $value" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((size * 0.32f).dp),
    ) {
        Icon(sf(icon), null, tint = tint, modifier = Modifier.size((size * 1.15f).dp))
        Text(value, style = Theme.meta(size, FontWeight.Medium), color = color, maxLines = 1, softWrap = false)
        if (word.isNotEmpty()) Caption(word, size = size * 0.86f)
    }
}

/** An explanation that stays out of the way: a small ⓘ that opens it in a
 *  bubble. */
@Composable
fun InfoButton(text: String, label: String = "What's this?", icon: String = "info.circle", color: Color = Theme.muted, word: String = "", modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.clip(CircleShape).clickable { open = true }.semantics { contentDescription = label }
                .defaultMinSize(minWidth = 32.dp, minHeight = 32.dp).padding(horizontal = if (word.isEmpty()) 0.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        ) {
            Icon(sf(icon), null, tint = color, modifier = Modifier.size(18.dp))
            if (word.isNotEmpty()) Caption(word, color, 13f)
        }
        Bubble(open, text) { open = false }
    }
}

/** The bubble an ⓘ opens. */
@Composable
fun Bubble(open: Boolean, text: String, onDismiss: () -> Unit) {
    DropdownMenu(open, onDismiss, containerColor = Theme.bgHigh, shape = RoundedCornerShape(18.dp)) {
        T(text, Theme.body(14.5f), Theme.textBody, Modifier.width(290.dp).padding(horizontal = 16.dp, vertical = 8.dp))
    }
}

/** Lines things up left to right and wraps when they don't fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Wrap(spacing: Dp = 12.dp, lineSpacing: Dp = 6.dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(modifier, Arrangement.spacedBy(spacing), Arrangement.spacedBy(lineSpacing), Alignment.CenterVertically) { content() }
}

// ── Questions answered with pictures ────────────────────────────────

/** One question on one line: its icon (with its name in small letters) and
 *  the answers beside it. */
@Composable
fun AskRow(icon: String, title: String, tint: Color = Theme.amberText, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(62.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(sf(icon), null, tint = tint, modifier = Modifier.size(25.dp))
            FitText(title.uppercase(), Theme.caps(10f), Theme.muted)
        }
        content()
    }
}

/** One picture answer: lit in its colour when it's the chosen one. */
@Composable
private fun RowScope.Answer(on: Boolean, label: String, tint: Color, onClick: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(Theme.radiusSm)
    Column(
        Modifier.weight(1f).clip(shape).background(if (on) tint.copy(alpha = 0.14f) else Theme.bgPill)
            .border(1.dp, if (on) tint else Color.Transparent, shape).clickable(onClick = onClick)
            .semantics { contentDescription = label; selected = on }.padding(vertical = 7.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) { content() }
}

/** Good · so-so · bad as three faces: best first; the names are what's
 *  stored, and what TalkBack says. */
@Composable
fun RowScope.FaceChoice(options: List<Pair<String, Double>>, value: String, onChange: (String) -> Unit) {
    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((name, mood) in options) {
            val on = value == name
            val tint = moodColor(mood)
            Answer(on, name, tint, { onChange(name) }) {
                Face(mood, 30.dp, if (on) tint else Theme.dim)
                Caption(name, if (on) tint else Theme.muted)
            }
        }
    }
}

/** Choices as pictures, each with its word. */
@Composable
fun RowScope.IconChoice(options: List<Triple<String, String, String>>, value: String, onChange: (String) -> Unit) { // value, word, icon
    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((v, word, icon) in options) {
            val tint = if (value == v) Theme.amberText else Theme.muted
            Answer(value == v, word, Theme.amberText, { onChange(v) }) {
                Icon(sf(icon), null, tint = tint, modifier = Modifier.size(22.dp))
                Caption(word, tint, 10.5f)
            }
        }
    }
}

/** How hard it was: a face that goes from relaxed to wrecked as you slide. */
@Composable
fun EffortSlider(rpe: Int, onChange: (Int) -> Unit) {
    val tint = moodColor(effortMood(rpe))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) { Face(effortMood(rpe), 44.dp); Caption("Effort") }
        StepSlider(rpe, color = tint, label = "Effort", modifier = Modifier.weight(1f), onChange = onChange)
        SliderNumber(rpe, tint, 30f)
    }
}

/** The number beside a 1–10 slider (TalkBack reads it from the slider). */
@Composable
fun SliderNumber(value: Int, color: Color, size: Float) {
    Text("$value", style = Theme.data(size), color = color, textAlign = TextAlign.End, modifier = Modifier.width((size * 1.15f).dp).clearAndSetSemantics {})
}

/** Mon–Sun as seven dots, the days it's on lit (0 = Sunday … 6 = Saturday). */
@Composable
fun DayDots(days: Collection<Int>) {
    Row(
        Modifier.clearAndSetSemantics { contentDescription = if (days.isEmpty()) "Not scheduled" else Workouts.weekOrder.filter { it in days }.joinToString(", ") { Workouts.weekdays[it] } },
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        for (d in Workouts.weekOrder) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(if (d in days) Theme.amber else Theme.bgPill), contentAlignment = Alignment.Center) {
                Text(Workouts.weekdays[d].take(1), style = Theme.head(11f / LocalDensity.current.fontScale, FontWeight.Bold), color = if (d in days) Theme.onAmber else Theme.dim)
            }
        }
    }
}

/** A day's health numbers, each with its picture. */
@Composable
fun HealthChips(text: String, modifier: Modifier = Modifier) {
    val n = remember(text) { Stats.parseHealthNumbers(text) }
    fun round(v: Double) = Helpers.fmtKg((v * 10).rounded() / 10)
    fun whole(v: Double) = v.rounded().toInt().formatted()
    val all = listOfNotNull(
        n.sleepH?.let { listOf("bed.double.fill", "${round(it)} h", "Sleep", "sleep") },
        n.hrv?.let { listOf("waveform.path.ecg", "${round(it)} ms", "HRV", "HRV") },
        n.rhr?.let { listOf("heart.fill", whole(it), "Resting heart rate", "resting") },
        n.steps?.let { listOf("shoeprints.fill", whole(it), "Steps", "steps") },
        n.kcal?.let { listOf("bolt.heart.fill", "${whole(it)} cal", "Active calories", "active") },
        n.exerciseMin?.let { listOf("figure.run", "${whole(it)} min", "Exercise", "exercise") },
        n.distKm?.let { listOf("route", "${round(it)} km", "Distance", "distance") },
        n.vo2max?.let { listOf("lungs.fill", round(it), "VO2 max", "VO2") },
        n.spo2?.let { listOf("drop.fill", "${round(it)}%", "Blood oxygen", "oxygen") },
        n.respRate?.let { listOf("wind", "${round(it)}/min", "Breathing rate", "breaths") },
        n.wristC?.let { listOf("thermometer.medium", "${round(it)}°", "Wrist temperature", "wrist") },
    )
    // words it can't read as numbers still reach the coach: show them
    if (all.isEmpty()) T(text, Theme.meta(13f), Theme.muted, modifier, maxLines = 2)
    else Wrap(12.dp, 7.dp, modifier) { for ((icon, value, label, word) in all) IconStat(icon, value, label, word, Theme.green) }
}

/** Something folded away behind one word: MORE ⌄ */
@Composable
fun FoldToggle(open: Boolean, more: String, less: String, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().height(36.dp).tap(onClick).semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        CapsText(if (open) less else more)
        Chevron(open)
    }
}
