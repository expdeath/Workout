package com.expdeath.coach.wear

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.rounded.Link
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import com.expdeath.coach.ui.Body
import com.expdeath.coach.ui.BodyFigure
import com.expdeath.coach.ui.BodyPair
import com.expdeath.coach.ui.Ink
import com.expdeath.coach.ui.MuscleMap
import com.expdeath.coach.ui.activityIcon
import com.expdeath.coach.ui.figureIcon
import com.expdeath.coach.watchlink.WExercise
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import kotlinx.coroutines.delay

// The watch's look: the phone's colours and pictures (../figure) on black,
// glass on the buttons only, and a picture before a word wherever one will do.

internal object W {
    val bg = Color(0xFF000000)
    val card = Color(0xFF131B2E)
    val pill = Color(0xFF1A1F2B)
    /** a notch of the ring that isn't done yet */
    val track = Color(0xFF2B3140)
    val text = Color(0xFFF8FAFC)
    val muted = Color(0xFF8391A7)
    val dim = Ink.dim
    val amber = Ink.amber
    val green = Ink.green
    val red = Ink.red
    val data = FontFamily(Font(R.font.barlow_condensed_bold, FontWeight.Bold), Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold))
    val head = FontFamily(Font(R.font.space_grotesk_bold, FontWeight.Bold), Font(R.font.space_grotesk_medium, FontWeight.Medium))
}

internal fun num(size: Int, color: Color = W.text) = TextStyle(fontFamily = W.data, fontWeight = FontWeight.Bold, fontSize = size.sp, color = color)
internal fun head(size: Int, color: Color = W.text, weight: FontWeight = FontWeight.Bold) = TextStyle(fontFamily = W.head, fontWeight = weight, fontSize = size.sp, color = color)

/** The same picture on every watch: laid out for a 227 dp screen, scaled to
 *  the one it's on. The one-screen pages also hold back very large text,
 *  which would push the buttons off the glass (the list grows freely). */
@Composable
internal fun FitScreen(maxText: Float = 1.1f, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    val k = (LocalConfiguration.current.screenWidthDp / 227f).coerceIn(0.8f, 1.1f)
    CompositionLocalProvider(LocalDensity provides Density(d.density * k, d.fontScale.coerceAtMost(maxText)), content = content)
}

/** The clock, ticking `every` ms in step with `anchor` — and only while
 *  COACH is on the watch's screen. */
@Composable
internal fun rememberNow(anchor: Long, every: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, anchor, every) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(Math.floorMod(anchor - now, every).takeIf { it > 0 } ?: every)
            }
        }
    }
    return now
}

// ── Glass (the phone app's ui/Glass.kt, for the wrist) ─────────
// The backdrop — black with a faint amber glow — is the glass's only source:
// the buttons bend it, never the live screen, so it stays cheap to draw.

internal val LocalGlass = staticCompositionLocalOf<HazeState?> { null }

/** Black with a faint amber glow at the top (still near-black for OLED). */
internal fun Modifier.backdrop(): Modifier = drawBehind {
    drawRect(Brush.radialGradient(listOf(W.amber.copy(alpha = 0.16f), Color.Black), center = Offset(size.width / 2, 0f), radius = size.width * 0.9f))
}

private fun glassStyle(shape: RoundedCornerShape, tint: Color?) = GlassStyle {
    shape(shape)
    tint(tint ?: W.bg.copy(alpha = 0.72f))
    backgroundColor(W.bg)
    fallbackColor(tint ?: W.pill)
}

/** This element as glass; `tint` for the coloured actions (Done, Next). */
@Composable
internal fun Modifier.glass(shape: RoundedCornerShape, tint: Color? = null): Modifier {
    val source = LocalGlass.current ?: return this.background(tint ?: W.pill, shape)
    val input = remember(source) { HazeInput.Sources(source) }
    val style = remember(shape, tint) { glassStyle(shape, tint) }
    return this.hazeGlass(input, style).clip(shape)
}

// ── Buttons ──────────────────────────────────────────────────────

/** A wide button: icon and one word. */
@Composable
internal fun Pill(icon: ImageVector, label: String, bg: Color? = null, fg: Color = W.text, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.glass(RoundedCornerShape(50), bg).clickable(onClick = onClick).heightIn(min = 38.dp).padding(horizontal = 16.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), fg)
        Text(label, style = head(15, fg), maxLines = 1)
    }
}

/** A round button: icon, and its word inside under it. */
@Composable
internal fun RoundWord(icon: ImageVector, word: String, desc: String = word, tint: Color = W.text, size: Dp = 48.dp, onClick: () -> Unit) {
    Column(
        Modifier.size(size).glass(RoundedCornerShape(50)).clickable(onClick = onClick).semantics { contentDescription = desc },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(19.dp), tint)
        Text(word, style = head(10, W.muted, FontWeight.Medium), maxLines = 1, modifier = Modifier.clearAndSetSemantics {})
    }
}

/** − and +: a small circle, a finger-sized target around it. */
@Composable
internal fun Round(label: String, desc: String, onClick: () -> Unit) {
    Box(Modifier.size(width = 38.dp, height = 52.dp).clickable(interactionSource = null, indication = null, onClick = onClick).semantics { contentDescription = desc }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp).glass(RoundedCornerShape(50)), contentAlignment = Alignment.Center) { Text(label, style = num(22)) }
    }
}

// ── Pictures ─────────────────────────────────────────────────────

/** An icon with its number: ♥ 118. TalkBack says `label`. */
@Composable
internal fun Stat(icon: ImageVector, value: String, label: String, tint: Color = W.muted, color: Color = W.muted) {
    Row(Modifier.clearAndSetSemantics { contentDescription = label }, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(13.dp), tint)
        Text(value, style = num(15, color), maxLines = 1)
    }
}

/** What an exercise works, or someone doing it when it isn't about muscles. */
@Composable
internal fun ExercisePicture(name: String, sessionType: String, size: Dp, done: Boolean = false) {
    val m = remember(name) { MuscleMap.of(name) }
    val tint = if (done) W.green else W.amber
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.26f)).background(W.card),
        contentAlignment = if (m != null) Alignment.BottomCenter else Alignment.Center,
    ) {
        if (m != null) BodyFigure(size * 0.94f, m.side, Body.lit(m.main, m.helps, tint), m.crop)
        else Icon(remember(name) { figureIcon(activityIcon(name, sessionType)) } ?: Icons.Filled.FitnessCenter, null, Modifier.size(size * 0.58f), tint)
    }
}

/** Everything the workout trains, front and back; nothing when it isn't
 *  about muscles. */
@Composable
internal fun WorkoutBody(exercises: List<WExercise>, height: Dp, color: Color) {
    val names = exercises.map { it.name }
    val m = remember(names) { MuscleMap.ofSession(names) }
    if (m.main.isNotEmpty()) BodyPair(Body.lit(m.main, m.helps, color), height)
}

/** One dot per set: done, the one you're on, still to do. A link in front =
 *  it alternates with another exercise. */
@Composable
internal fun SetDots(ex: WExercise, current: Int?) {
    val said = if (current == null) "${ex.doneSets} of ${ex.sets.size} sets done" else "Set ${current + 1} of ${ex.sets.size}"
    Row(
        Modifier.clearAndSetSemantics { contentDescription = said + if (ex.superset.isNotEmpty()) ", superset" else "" },
        horizontalArrangement = Arrangement.spacedBy(if (ex.sets.size > 7) 2.dp else 4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ex.superset.isNotEmpty()) Icon(Icons.Rounded.Link, null, Modifier.size(12.dp), W.green)
        val dot = if (ex.sets.size > 7) 5.dp else 7.dp
        ex.sets.forEachIndexed { i, set ->
            Box(Modifier.size(dot).background(if (set.done) W.green else if (i == current) W.amber else W.track, CircleShape))
        }
    }
}

/** The whole workout around the edge: one notch per set, the done ones lit. */
@Composable
internal fun SetRing(done: Int, total: Int) {
    if (total <= 0) return
    Canvas(Modifier.fillMaxSize().padding(3.dp).semantics { contentDescription = "$done of $total sets done" }) {
        val line = 4.dp.toPx()
        val d = size.minDimension - line
        val at = Offset((size.width - d) / 2, (size.height - d) / 2)
        val gap = if (total > 40) 0f else 3f
        val each = 360f / total
        for (i in 0 until total) {
            drawArc(if (i < done) W.green else W.track, -90f + i * each + gap / 2, each - gap, false, at, Size(d, d), style = Stroke(line, cap = StrokeCap.Butt))
        }
    }
}
