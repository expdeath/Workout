package com.expdeath.coach.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.DirectionsBike
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.NordicWalking
import androidx.compose.material.icons.filled.Pool
import androidx.compose.material.icons.filled.Rowing
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.SportsGymnastics
import androidx.compose.material.icons.filled.Stairs
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.expdeath.coach.stats.Muscles
import java.util.Collections
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** The colours the pictures are drawn in (the phone's Theme and the watch
 *  app use the same ones). */
object Ink {
    val amber = Color(0xFFF59E0B)
    val amberText = Color(0xFFFBBF24)
    val green = Color(0xFF56E5A9)
    val red = Color(0xFFF26D5B)
    val dim = Color(0xFF4E5869)
    /** the inset wells the small pictures sit in */
    val well = Color(0xFF0A0E16)
}

/** A spot on the body picture: the muscles exercises train (finer than the
 *  seven groups of Muscles.groupOf) and the joints that can hurt. */
enum class BodySpot(private val said: String? = null) {
    Chest, Shoulders, RearDelts("shoulders"), Traps("upper back"), Lats("back"), LowerBack("lower back"),
    Biceps, Triceps, Forearms, Abs, Obliques("sides"),
    Quads, Hamstrings, Glutes, Calves,
    Neck, Elbows, Wrists, Hips, Knees, Ankles;

    /** What you'd say out loud — sore spots go to the coach as these words. */
    val spoken: String get() = said ?: name.lowercase()
}

enum class BodySide { Front, Back }

/** A person drawn in simple shapes, front and back (BodyMap.swift): 100 wide,
 *  204 tall, the body centred on x = 50. One picture instead of a line of
 *  text — what an exercise works, what a session covers, where it's sore. */
object Body {
    /** A closed outline of curves; the same outline is drawn and tapped. */
    class Outline(private val start: Offset, private val curves: List<Pair<Offset, Offset>>) { // end point, control point
        val path: Path by lazy {
            Path().apply {
                moveTo(start.x, start.y)
                for ((end, c) in curves) quadraticTo(c.x, c.y, end.x, end.y)
                close()
            }
        }

        private val polygon: List<Offset> by lazy {
            var from = start
            curves.flatMap { (end, c) ->
                val a = from
                from = end
                (1..STEPS).map { val t = it / STEPS.toFloat(); val u = 1 - t; a * (u * u) + c * (2 * u * t) + end * (t * t) }
            }
        }

        val bounds: Rect by lazy { Rect(polygon.minOf { it.x }, polygon.minOf { it.y }, polygon.maxOf { it.x }, polygon.maxOf { it.y }) }

        fun mirrored() = Outline(flip(start), curves.map { (end, c) -> flip(end) to flip(c) })

        operator fun contains(p: Offset): Boolean {
            var inside = false
            var b = polygon.last()
            for (a in polygon) {
                if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
                b = a
            }
            return inside
        }

        private fun flip(o: Offset) = Offset(100 - o.x, o.y)

        private companion object { const val STEPS = 8 }
    }

    class Part(val spot: BodySpot?, val outline: Outline, val joint: Boolean = false)

    /** everything, without the empty margin beside the hands */
    val whole = Rect(9f, 1f, 91f, 203f)
    val upper = Rect(0f, 1f, 100f, 109f)
    val lower = Rect(0f, 84f, 100f, 202f)
    /** head to hips */
    val torso = Rect(9f, 1f, 91f, 119f)

    val skin = Color(0xFF2A3244)
    val idle = Color(0xFF3D475C)

    // ── The drawing ──

    /** Draws one side (x > 50) and mirrors it. */
    private fun both(s: BodySpot, o: Outline, joint: Boolean = false) = listOf(Part(s, o, joint), Part(s, o.mirrored(), joint))

    /** A closed smooth outline: start, then end x, y + control x, y each. */
    private fun shape(x: Double, y: Double, vararg curves: List<Double>) =
        Outline(at(x, y), curves.map { at(it[0], it[1]) to at(it[2], it[3]) })

    private fun c(x: Double, y: Double, cx: Double, cy: Double) = listOf(x, y, cx, cy)
    private fun at(x: Double, y: Double) = Offset(x.toFloat(), y.toFloat())

    /** A limb: tapered, rounded at both ends, fuller on the way down. */
    private fun limb(ax: Double, ay: Double, bx: Double, by: Double, wa: Double, wb: Double, outer: Double = 1.25, inner: Double = 1.1): Outline {
        val l = hypot(bx - ax, by - ay)
        val dx = (bx - ax) / l
        val dy = (by - ay) / l
        val mx = ax + (bx - ax) * 0.4
        val my = ay + (by - ay) * 0.4
        val wm = wa * 0.6 + wb * 0.4
        // outwards is (dy, −dx) on the x > 50 side
        fun off(x: Double, y: Double, w: Double, along: Double = 0.0) = at(x + dy * w + dx * along, y - dx * w + dy * along)
        return Outline(off(ax, ay, wa / 2), listOf(
            off(bx, by, wb / 2) to off(mx, my, wm / 2 * outer * 1.12),
            off(bx, by, -wb / 2) to off(bx, by, 0.0, wb * 0.55),
            off(ax, ay, -wa / 2) to off(mx, my, -wm / 2 * inner * 1.12),
            off(ax, ay, wa / 2) to off(ax, ay, 0.0, -wa * 0.5),
        ))
    }

    private fun ellipse(x: Double, y: Double, rx: Double, ry: Double): Outline {
        fun p(eighths: Double, k: Double = 1.0) = at(x + rx * k * cos(eighths * PI / 4), y + ry * k * sin(eighths * PI / 4))
        return Outline(p(0.0), (1..8).map { p(it.toDouble()) to p(it - 0.5, 1 / cos(PI / 8)) })
    }

    private fun box(x: Double, y: Double, w: Double, h: Double, r: Double): Outline {
        val corners = listOf(c(x + w - r, y, x + w, y), c(x + w, y + h - r, x + w, y + h), c(x + r, y + h, x, y + h), c(x, y + r, x, y))
        val after = listOf(at(x + w, y + r), at(x + w - r, y + h), at(x, y + h - r), at(x + r, y))
        var from = at(x + r, y)
        return Outline(from, corners.flatMapIndexed { i, k ->
            val edge = at(k[0], k[1])
            val side = edge to (from + edge) / 2f
            from = after[i]
            listOf(side, after[i] to at(k[2], k[3]))
        })
    }

    private val head = Part(null, ellipse(50.0, 13.5, 8.2, 10.5), joint = true)
    private val neck = Part(BodySpot.Neck, shape(45.6, 23.0, c(54.4, 23.0, 50.0, 26.5), c(56.5, 31.5, 54.6, 29.0), c(43.5, 31.5, 50.0, 34.0), c(45.6, 23.0, 45.4, 29.0)), joint = true)
    private val arm = both(BodySpot.Elbows, ellipse(79.8, 79.0, 3.7, 3.7), true) +
        both(BodySpot.Forearms, limb(80.2, 81.0, 85.4, 103.5, 7.8, 4.4, outer = 1.75, inner = 1.25)) +
        both(BodySpot.Wrists, limb(86.4, 107.0, 88.0, 115.0, 5.2, 3.4), true)
    private val deltoid = shape(66.2, 34.6, c(79.4, 46.0, 78.0, 35.0), c(76.6, 57.0, 80.4, 52.5), c(69.6, 47.0, 71.0, 54.0), c(66.2, 34.6, 67.4, 40.0))
    private val upperArm = limb(74.4, 57.5, 79.2, 77.0, 8.2, 6.6, outer = 1.5, inner = 1.7)
    private val feet = both(BodySpot.Ankles, shape(59.0, 191.4, c(64.4, 191.4, 61.7, 190.0), c(68.4, 199.6, 65.8, 196.6), c(59.6, 200.6, 64.6, 202.4), c(59.0, 191.4, 58.2, 196.0)), true)

    val front: List<Part> = listOf(head, neck) +
        both(BodySpot.Traps, shape(56.0, 29.0, c(66.0, 33.6, 59.5, 32.0), c(56.0, 34.0, 61.0, 33.4), c(56.0, 29.0, 56.6, 31.5))) +
        both(BodySpot.Shoulders, deltoid) +
        both(BodySpot.Chest, shape(50.8, 37.0, c(64.6, 36.0, 57.5, 34.2), c(68.6, 48.4, 66.8, 41.4), c(58.0, 57.2, 66.4, 56.8), c(50.8, 53.8, 53.0, 57.0), c(50.8, 37.0, 50.8, 45.0))) +
        both(BodySpot.Biceps, upperArm) +
        arm +
        both(BodySpot.Abs, box(50.8, 59.0, 7.4, 7.6, 2.2)) + both(BodySpot.Abs, box(50.8, 68.0, 7.0, 7.6, 2.2)) +
        both(BodySpot.Abs, shape(50.8, 77.0, c(57.6, 77.0, 54.2, 76.4), c(56.4, 91.0, 58.0, 85.0), c(50.8, 96.0, 53.6, 95.6), c(50.8, 77.0, 50.8, 86.0))) +
        both(BodySpot.Obliques, shape(59.6, 59.4, c(67.6, 53.0, 64.4, 58.0), c(65.0, 72.0, 67.4, 63.0), c(67.2, 85.0, 64.8, 79.0), c(58.0, 91.0, 62.0, 89.6), c(59.6, 59.4, 59.6, 76.0))) +
        both(BodySpot.Hips, shape(57.6, 93.0, c(68.4, 87.0, 64.0, 91.6), c(70.4, 97.0, 70.0, 91.6), c(52.2, 103.4, 60.4, 98.6), c(57.6, 93.0, 55.6, 98.0)), true) +
        both(BodySpot.Quads, limb(65.0, 101.5, 65.0, 141.5, 11.0, 6.6, outer = 1.75, inner = 0.95)) +
        both(BodySpot.Quads, limb(55.6, 107.0, 58.2, 143.5, 8.2, 6.4, outer = 0.95, inner = 1.3)) +
        both(BodySpot.Knees, ellipse(61.7, 148.4, 4.6, 3.8), true) +
        both(BodySpot.Calves, shape(58.0, 154.6, c(66.0, 154.6, 62.0, 152.6), c(64.6, 187.4, 70.6, 167.0), c(59.6, 187.4, 62.0, 189.4), c(58.0, 154.6, 55.2, 168.0))) +
        feet

    val back: List<Part> = listOf(head, neck) +
        both(BodySpot.Traps, shape(50.8, 30.0, c(65.6, 34.6, 57.0, 33.6), c(57.4, 44.0, 61.0, 39.0), c(50.8, 62.0, 54.6, 52.0), c(50.8, 30.0, 50.8, 46.0))) +
        both(BodySpot.RearDelts, deltoid) +
        both(BodySpot.Triceps, upperArm) +
        arm +
        both(BodySpot.Lats, shape(59.6, 44.6, c(68.6, 48.4, 64.0, 48.6), c(65.8, 66.0, 70.0, 57.0), c(57.0, 80.4, 63.0, 75.0), c(52.4, 63.4, 53.0, 72.0), c(59.6, 44.6, 56.6, 54.0))) +
        both(BodySpot.LowerBack, shape(50.8, 66.0, c(55.4, 81.0, 51.6, 74.4), c(65.0, 77.0, 61.0, 80.6), c(66.4, 86.0, 65.0, 82.0), c(50.8, 91.0, 58.0, 87.0), c(50.8, 66.0, 50.8, 78.0))) +
        both(BodySpot.Glutes, shape(50.8, 93.4, c(66.8, 88.4, 58.6, 89.0), c(70.0, 103.0, 71.0, 95.0), c(58.4, 110.4, 67.0, 110.6), c(50.8, 104.0, 52.4, 109.6), c(50.8, 93.4, 50.8, 99.0))) +
        both(BodySpot.Hamstrings, limb(65.0, 113.4, 65.2, 142.5, 10.0, 6.2, outer = 1.6, inner = 0.95)) +
        both(BodySpot.Hamstrings, limb(56.0, 113.4, 58.4, 143.5, 7.6, 5.8, outer = 0.95, inner = 1.35)) +
        both(BodySpot.Knees, ellipse(61.7, 148.8, 4.4, 3.0), true) +
        both(BodySpot.Calves, limb(64.6, 155.0, 63.4, 177.0, 6.4, 3.6, outer = 2.2, inner = 0.95)) +
        both(BodySpot.Calves, limb(58.6, 155.0, 60.0, 175.0, 5.8, 3.6, outer = 0.95, inner = 1.9)) +
        both(BodySpot.Ankles, limb(61.8, 180.0, 61.8, 190.0, 5.0, 4.0), true) +
        feet

    fun parts(side: BodySide) = if (side == BodySide.Front) front else back

    private val frontSpots = front.mapNotNull { it.spot }.toSet()

    /** What an exercise is for lit fully, what helps a darker step of the
     *  same colour (solid, so overlapping shapes leave no seam). */
    fun lit(main: Set<BodySpot>, helps: Set<BodySpot> = emptySet(), color: Color = Ink.amber): Map<BodySpot, Color> =
        helps.associateWith { mix(Ink.well, color, 0.52f) } + main.associateWith { color }

    private fun mix(a: Color, b: Color, by: Float) =
        Color(a.red + (b.red - a.red) * by, a.green + (b.green - a.green) * by, a.blue + (b.blue - a.blue) * by)

    /** The side that shows more of what it works. */
    fun bestSide(main: Set<BodySpot>): BodySide {
        val onFront = main.count { it in frontSpots }
        return if (main.size - onFront > onFront) BodySide.Back else BodySide.Front
    }

    /** The spot under a finger (in drawing units): the shape it's on, else
     *  the closest one near it. */
    fun spotAt(p: Offset, side: BodySide): BodySpot? {
        val spots = parts(side).filter { it.spot != null }
        // last drawn is on top
        spots.lastOrNull { p in it.outline }?.let { return it.spot }
        fun gap(r: Rect) = hypot(max(max(r.left - p.x, 0f), p.x - r.right), max(max(r.top - p.y, 0f), p.y - r.bottom))
        return spots.map { it.spot to gap(it.outline.bounds) }.minBy { it.second }.takeIf { it.second < 9 }?.first
    }

    /** One part per spoken name; a name shown on both sides is offered once. */
    fun named(side: BodySide): List<Part> {
        val offered = if (side == BodySide.Front) emptySet() else frontSpots.map { it.spoken }.toSet()
        return parts(side).filter { it.spot != null && it.spot.spoken !in offered }.distinctBy { it.spot!!.spoken }
    }

    // ── Sore spots, kept as words ("chest, lower back") ──

    fun words(text: String): List<String> = text.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    fun toggled(word: String, text: String): String =
        words(text).let { if (word in it) it - word else it + word }.joinToString(", ")
}

/** One side of the body, `height` tall, with some spots lit. */
@Composable
fun BodyFigure(height: Dp, side: BodySide = BodySide.Front, lit: Map<BodySpot, Color> = emptyMap(), crop: Rect = Body.whole, modifier: Modifier = Modifier) {
    Canvas(modifier.size(height * (crop.width / crop.height), height).clipToBounds()) {
        val k = size.height / crop.height
        withTransform({
            scale(k, k, Offset.Zero)
            translate(-crop.left, -crop.top)
        }) {
            for (part in Body.parts(side)) drawPath(part.outline.path, part.spot?.let { lit[it] } ?: if (part.joint) Body.skin else Body.idle)
        }
    }
}

/** The front and back of the body side by side: a whole workout, or what's
 *  sore, in one look. `label` is what the picture says, for TalkBack
 *  ("" = decoration). */
@Composable
fun BodyPair(lit: Map<BodySpot, Color>, height: Dp = 120.dp, label: String = "", modifier: Modifier = Modifier) {
    Row(
        modifier.clearAndSetSemantics { if (label.isNotEmpty()) { contentDescription = label; role = Role.Image } },
        horizontalArrangement = Arrangement.spacedBy(height * 0.06f),
    ) {
        BodyFigure(height, BodySide.Front, lit)
        BodyFigure(height, BodySide.Back, lit)
    }
}

// ── Which muscles ───────────────────────────────────────────────────

/** What an exercise works, for the picture. When the stats know the group
 *  (Muscles.groupOf) that's the one used — the name only narrows it down
 *  within it, so a picture can't disagree with the charts. */
data class MuscleMap(val main: Set<BodySpot> = emptySet(), val helps: Set<BodySpot> = emptySet(), val side: BodySide = BodySide.Front) {
    /** Zoomed in on the half of the body that matters. */
    val crop: Rect get() = if (LOWER.containsAll(main)) Body.lower else Body.upper

    companion object {
        private val LOWER = setOf(BodySpot.Quads, BodySpot.Hamstrings, BodySpot.Calves, BodySpot.Glutes)

        // asked for on every redraw of a list, so each name is worked out once
        private val cache: MutableMap<String, MuscleMap?> = Collections.synchronizedMap(object : LinkedHashMap<String, MuscleMap?>() {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MuscleMap?>) = size > 500
        })

        /** null for cardio and anything unknown (they get a figure). */
        fun of(name: String): MuscleMap? {
            if (cache.containsKey(name)) return cache[name]
            return work(name).also { cache[name] = it }
        }

        private fun work(name: String): MuscleMap? {
            val n = name.lowercase()
            fun has(p: String) = Regex(p).containsMatchIn(n)
            fun front(main: BodySpot, vararg helps: BodySpot) = MuscleMap(setOf(main), helps.toSet())
            fun back(main: Set<BodySpot>, vararg helps: BodySpot) = MuscleMap(main, helps.toSet(), BodySide.Back)
            return when (Muscles.groupOf(name)) {
                "Chest" -> front(BodySpot.Chest, BodySpot.Shoulders)
                "Shoulders" -> when {
                    has("rear|reverse") -> back(setOf(BodySpot.RearDelts), BodySpot.Traps)
                    has("raise") -> front(BodySpot.Shoulders)
                    else -> front(BodySpot.Shoulders, BodySpot.Traps)
                }
                "Back" -> when {
                    has("shrug") -> back(setOf(BodySpot.Traps))
                    has("face pull") -> back(setOf(BodySpot.RearDelts, BodySpot.Traps))
                    has("deadlift") -> back(setOf(BodySpot.LowerBack, BodySpot.Glutes), BodySpot.Hamstrings, BodySpot.Traps, BodySpot.Lats)
                    has("back extension|hyperextension") -> back(setOf(BodySpot.LowerBack), BodySpot.Glutes)
                    else -> back(setOf(BodySpot.Lats), BodySpot.Traps, BodySpot.RearDelts)
                }
                "Legs" -> when {
                    has("calf|calves") -> back(setOf(BodySpot.Calves))
                    has("curl|hamstring|nordic") -> back(setOf(BodySpot.Hamstrings))
                    has("rdl|romanian|deadlift|swing") -> back(setOf(BodySpot.Hamstrings, BodySpot.Glutes), BodySpot.LowerBack)
                    has("thrust|glute|bridge|abductor") -> back(setOf(BodySpot.Glutes), BodySpot.Hamstrings)
                    has("extension") -> front(BodySpot.Quads)
                    else -> front(BodySpot.Quads, BodySpot.Calves)
                }
                "Core" -> front(BodySpot.Abs, BodySpot.Obliques)
                "Arms" -> when {
                    has("tricep|pushdown|push[- ]?down|skull|kickback|extension") -> back(setOf(BodySpot.Triceps))
                    has("forearm|wrist") -> front(BodySpot.Forearms)
                    else -> front(BodySpot.Biceps, BodySpot.Forearms)
                }
                // the stats' rules only know a press by "bench" or "incline"; the
                // picture can still tell a flat, dumbbell or machine press
                else -> if (has("(flat|decline|dumbbell|db|barbell|machine|floor|smith).*press")) front(BodySpot.Chest, BodySpot.Shoulders) else null
            }
        }

        /** A whole session: everything its exercises work, on both sides. */
        fun ofSession(names: List<String>): MuscleMap {
            val maps = names.mapNotNull { of(it) }
            var main = maps.flatMap { it.main }.toSet()
            // the two shoulder drawings are the same muscle seen from each side
            if (BodySpot.Shoulders in main || BodySpot.RearDelts in main) main = main + setOf(BodySpot.Shoulders, BodySpot.RearDelts)
            return MuscleMap(main, maps.flatMap { it.helps }.toSet() - main)
        }

        /** The spots of one of the stats' seven groups. */
        fun ofGroup(group: String): Set<BodySpot> = when (group) {
            "Chest" -> setOf(BodySpot.Chest)
            "Shoulders" -> setOf(BodySpot.Shoulders, BodySpot.RearDelts)
            "Back" -> setOf(BodySpot.Lats, BodySpot.Traps, BodySpot.LowerBack)
            "Legs" -> setOf(BodySpot.Quads, BodySpot.Hamstrings, BodySpot.Glutes, BodySpot.Calves)
            "Core" -> setOf(BodySpot.Abs, BodySpot.Obliques)
            "Arms" -> setOf(BodySpot.Biceps, BodySpot.Triceps, BodySpot.Forearms)
            else -> emptySet()
        }
    }
}

/** A person doing it, for what the body picture can't show. */
fun activityIcon(name: String, sessionType: String? = null): String {
    val n = "$name ${sessionType ?: ""}".lowercase()
    fun has(p: String) = Regex(p).containsMatchIn(n)
    return when {
        has("stretch|mobility|yoga|pose|pigeon|foam|cat[- ]?cow|opener|cobra") -> "figure.flexibility"
        has("bike|cycl|\\bride\\b|spin") -> "figure.outdoor.cycle"
        has("hik|ruck") -> "figure.hiking"
        has("walk") -> "figure.walk"
        has("stair|step") -> "figure.stair.stepper"
        has("elliptical|cross[- ]?trainer") -> "figure.elliptical"
        has("\\brow|\\berg\\b") -> "figure.indoor.rowing"
        has("swim") -> "figure.pool.swim"
        has("rope") -> "figure.jumprope"
        has("run|jog|sprint|treadmill") -> "figure.run"
        has("cardio") -> "figure.mixed.cardio"
        else -> "figure.strengthtraining.traditional"
    }
}

/** The icons for those names (Material's twins of the SF Symbols). */
fun figureIcon(name: String): ImageVector? = when (name) {
    "figure.run" -> Icons.AutoMirrored.Filled.DirectionsRun
    "figure.walk" -> Icons.AutoMirrored.Filled.DirectionsWalk
    "figure.hiking" -> Icons.Filled.Hiking
    "figure.flexibility", "figure.cooldown" -> Icons.Filled.SelfImprovement
    "figure.outdoor.cycle" -> Icons.Filled.DirectionsBike
    "figure.stair.stepper" -> Icons.Filled.Stairs
    "figure.elliptical" -> Icons.Filled.NordicWalking
    "figure.indoor.rowing" -> Icons.Filled.Rowing
    "figure.pool.swim" -> Icons.Filled.Pool
    "figure.mixed.cardio" -> Icons.AutoMirrored.Filled.DirectionsRun
    "figure.core.training", "figure.jumprope" -> Icons.Filled.SportsGymnastics
    "figure.strengthtraining.traditional" -> Icons.Filled.FitnessCenter
    else -> null
}

// ── Faces ───────────────────────────────────────────────────────────

fun moodColor(mood: Double): Color = if (mood > 0.33) Ink.green else if (mood < -0.33) Ink.red else Ink.amberText

/** How it feels, as a face: 1 good … 0 so-so … −1 bad. `blank` = not
 *  answered yet: a dashed face with no mouth. */
@Composable
fun Face(mood: Double, size: Dp = 32.dp, color: Color? = null, blank: Boolean = false) {
    val ink = color ?: if (blank) Ink.dim else moodColor(mood)
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val line = maxOf(w * 0.075f, 1.5.dp.toPx())
        drawCircle(
            ink, radius = w / 2 - line / 2 - 0.5f,
            style = Stroke(line, cap = StrokeCap.Round, pathEffect = if (blank) PathEffect.dashPathEffect(floatArrayOf(w * 0.11f, w * 0.13f)) else null),
        )
        for (x in listOf(0.36f, 0.64f)) {
            drawRoundRect(ink, Offset(w * (x - 0.042f), w * 0.33f), Size(w * 0.084f, w * 0.15f), CornerRadius(w * 0.042f))
        }
        if (blank) return@Canvas
        val y = w * (0.655f - 0.05f * mood.toFloat())
        val mouth = Path().apply { moveTo(w * 0.31f, y); quadraticTo(w * 0.5f, y + w * 0.27f * mood.toFloat(), w * 0.69f, y) }
        drawPath(mouth, ink, style = Stroke(line, cap = StrokeCap.Round))
    }
}

/** 1–4 easy, 7 working, 10 all out. */
fun effortMood(rpe: Int): Double = ((7.0 - rpe) / 3).coerceIn(-1.0, 1.0)
