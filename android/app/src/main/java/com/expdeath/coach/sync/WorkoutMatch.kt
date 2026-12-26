package com.expdeath.coach.sync

import androidx.health.connect.client.records.ExerciseSessionRecord
import com.expdeath.coach.models.HealthRow
import com.expdeath.coach.models.JSONValue
import com.expdeath.coach.models.Plan
import com.expdeath.coach.models.Session
import com.expdeath.coach.models.SetLog
import com.expdeath.coach.models.toJson
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.stats.rounded
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/** Which of Health Connect's workouts are the same as one in COACH, and
 *  what to do about the rest (decided 2026-12-26: all of the history,
 *  everything counts, old COACH workouts included). No Health Connect
 *  calls here, so every rule is unit-tested. Port of WorkoutMatch in
 *  HealthWorkouts.swift; times are in ms. */
object WorkoutMatch {
    data class Item(
        /** Health Connect's own id */
        val uid: String,
        val start: Long,
        val end: Long,
        val minutes: Double,
        val type: String,
        val name: String,
        val km: Double? = null,
        val kcal: Double? = null,
        val heartRate: Double? = null,
        val source: String = "",
        /** 0: recorded by a watch (or COACH) · 1: by an app · 2: typed in */
        val rank: Int = 1,
        /** saved by COACH itself (phone or watch app) */
        val fromCoach: Boolean = false,
        /** the session the phone app saved it for */
        val sessionId: String? = null,
        /** its distance means something (Kind.travels) */
        val travels: Boolean = true,
        /** its numbers couldn't be read yet (`HealthWorkouts.numbers`) */
        val waiting: Boolean = false,
    )

    data class Export(val sessionId: String, val type: String, val start: Long, val end: Long)

    class Outcome {
        var add: List<Session> = emptyList()
        var enrich: List<Session> = emptyList()
        /** imported earlier, then logged by hand as well: the hand-made one stays */
        val dropImported = mutableListOf<String>()
        val removeFromHealth = LinkedHashSet<String>()
        val export = mutableListOf<Export>()
        var leftOut = 0
        /** COACH sessions that are in Health Connect already */
        var known = 0
        /** workouts whose energy, heart rate and distance are needed */
        val wants = HashSet<String>()
        /** new ones not added yet: their numbers couldn't be read */
        var waiting = 0
    }

    private const val DAY = 86_400_000L
    private const val MINUTE = 60_000L

    private fun day(ms: Long): String = Instant.ofEpochMilli(ms).atZone(Helpers.zone).toLocalDate().toString()

    fun plan(
        items: List<Item>, sessions: List<Session>, inProgress: Session?, deleted: Set<String>, since: Long?,
        maxImport: Int, now: Long = System.currentTimeMillis(),
    ): Outcome {
        val out = Outcome()
        val own = sessions.filter { !it.isFromHealth && it.id != inProgress?.id } + listOfNotNull(inProgress)
        val ownByDay = own.groupBy { it.date }
        val ids = sessions.mapTo(HashSet()) { it.id }
        val importedIds = sessions.filter { it.isFromHealth }.mapTo(HashSet()) { it.id }
        val outside = items.filter { it.sessionId == null } // the watch app's own file stands for its session, too
        // imported on the person's other phone, or here before its app moved the start
        val here = outside.mapTo(HashSet()) { sessionId(it) }
        val elsewhere = sessions.filter { it.isFromHealth && it.id !in here }.groupBy { it.date }

        /** days a workout touches (either may cross midnight) */
        fun days(i: Item) = sortedSetOf(day(i.start - DAY), day(i.start), day(i.end))

        // ── in: workouts COACH didn't record ──
        val settled = HashMap<String, MutableList<Item>>() // by start day: already matched or taken
        val settledIds = HashSet<String>()
        val taken = mutableListOf<Item>()
        val matched = HashSet<String>() // sessions Health Connect has a real recording of
        val enriched = HashMap<String, Session>()
        fun settle(i: Item) {
            settled.getOrPut(day(i.start)) { mutableListOf() }.add(i)
            settledIds.add(sessionId(i))
        }
        for (i in outside.sortedWith(compareBy({ it.rank }, { it.start }))) {
            val id = sessionId(i)
            // the same outing recorded by two apps: the watch's copy came first
            if (listOf(i.start - DAY, i.start, i.start + DAY).any { d -> settled[day(d)].orEmpty().any { overlap(it.start, it.end, i.start, i.end) >= 0.5 } }) {
                if (id in importedIds && id !in settledIds) out.dropImported.add(id)
                continue
            }
            // (a session known only by its day stands for one workout, not for every walk that day)
            val s = days(i).flatMap { ownByDay[it].orEmpty() }.firstOrNull { same(i, it, now) && (isTimed(it) || it.id !in matched) }
            if (s != null) {
                if (s.finished && s.kcal == null) {
                    val k = i.kcal
                    if (k == null) out.wants.add(i.uid)
                    else if (k >= 1) {
                        val e = enriched[s.id] ?: s
                        // one training recorded in two pieces adds up
                        enriched[s.id] = e.copy(kcal = (e.kcal ?: 0) + k.rounded().toInt(), avgHr = e.avgHr ?: i.heartRate?.rounded()?.toInt())
                    }
                }
                matched.add(s.id)
                settle(i)
                if (id in importedIds) out.dropImported.add(id)
                continue
            }
            // COACH's own file without its session (deleted, or not synced yet) · a moment's accidental recording
            if (i.fromCoach || i.minutes < 5) continue
            if (days(i).any { d -> elsewhere[d].orEmpty().any { overlap(it.startedAt.toLong(), it.startedAt.toLong() + (it.durationMin ?: 0) * MINUTE, i.start, i.end) >= 0.5 } }) continue
            settle(i)
            taken.add(i)
        }
        val newest = taken.sortedBy { it.start }.takeLast(maxImport)
        out.leftOut = taken.size - newest.size
        val new = newest.filter { sessionId(it) !in ids && sessionId(it) !in deleted }
        new.mapTo(out.wants) { it.uid }
        out.waiting = new.count { it.waiting }
        out.add = new.filter { !it.waiting }.map(::session)
        out.enrich = enriched.values.sortedBy { it.id }

        // ── out: sessions Health Connect doesn't have ──
        val inHealth = HashSet<String>()
        for (i in items) {
            val sid = i.sessionId ?: continue
            // deleted in COACH, or the real recording arrived after ours
            if (sid in inHealth || sid in deleted || sid in matched) out.removeFromHealth.add(i.uid) else inHealth.add(sid)
        }
        out.known = (inHealth + matched).size
        for (s in own) {
            if (!s.finished || s.id in inHealth || s.id in matched || s.id in deleted) continue
            val (start, end) = times(s, now) ?: continue
            if (end > now) continue
            // older than what was read: can't tell whether Health Connect has it
            if (since != null && start < since + DAY) continue
            // a watch's own recording can take a while to reach the phone
            if (isTimed(s) && now - end < 15 * MINUTE) continue
            out.export.add(Export(s.id, s.plan.sessionType, start, end))
        }
        return out
    }

    /** `startedAt` is when it began — not when it was typed in afterwards
     *  (quick cardio and past workouts). */
    fun isTimed(s: Session): Boolean =
        s.startedAt > 0 && s.backfilled != true &&
            !(s.checkin == null && family(s.plan.sessionType) != "strength" && s.plan.exercises.size == 1) &&
            day(s.startedAt.toLong()) == s.date

    fun same(i: Item, s: Session, now: Long = System.currentTimeMillis()): Boolean {
        if (isTimed(s)) {
            val start = s.startedAt.toLong()
            val end = if (s.finished) start + (s.durationMin ?: 60) * MINUTE else maxOf(now, start + MINUTE)
            return overlap(i.start, i.end, start, end) >= 0.5
        }
        // only the day is known: the same kind of training, about as long
        if (day(i.start) != s.date || !alike(family(i.type), family(s))) return false
        val m = s.durationMin ?: return true
        return abs(m - i.minutes) <= maxOf(10.0, i.minutes * 0.25)
    }

    /** Shared time as a part of the shorter one. */
    fun overlap(a0: Long, a1: Long, b0: Long, b1: Long): Double {
        val shared = minOf(a1, b1) - maxOf(a0, b0)
        val shorter = minOf(a1 - a0, b1 - b0)
        return if (shared <= 0 || shorter <= 0) 0.0 else shared.toDouble() / shorter
    }

    private val cardioKinds = setOf("run", "cycle", "walk", "hike", "cardio")

    /** "Cardio" may be any kind of cardio. */
    fun alike(a: String, b: String): Boolean = a == b || (a in cardioKinds && b in cardioKinds && (a == "cardio" || b == "cardio"))

    private val words = listOf("walk" to "walk", "run" to "run", "jog" to "run", "cycl" to "cycle", "bike" to "cycle", "hik" to "hike")

    /** A session typed as just "Cardio" often says which in its name. */
    fun family(s: Session): String {
        val f = family(s.plan.sessionType)
        if (f != "cardio") return f
        val name = (s.plan.exercises.map { it.name } + s.plan.title).joinToString(" ").lowercase()
        return words.firstOrNull { it.first in name }?.second ?: f
    }

    fun family(type: String): String = when (val t = type.lowercase()) {
        "run", "cycle", "walk", "hike", "cardio" -> t
        "stretch & mobility", "active recovery" -> "stretch"
        else -> "strength"
    }

    /** When it happened, for Health Connect. No known length → null (not guessed). */
    fun times(s: Session, now: Long = System.currentTimeMillis()): Pair<Long, Long>? {
        val m = s.durationMin ?: return null
        if (s.plan.sessionType == "Rest Day" || s.plan.sessionType.isEmpty() || m <= 0) return null
        val length = m * MINUTE
        val at = s.startedAt.toLong()
        if (isTimed(s)) return at to at + length
        // logged the same day, right after: it ended then
        if (at > 0 && day(at) == s.date) return at - length to at
        // only the day is known: noon
        val noon = Helpers.noonDate(s.date)?.toEpochMilli() ?: return null
        return if (noon + length <= now) noon to noon + length else now - length to now
    }

    fun sessionId(i: Item): String = "${day(i.start)}#${i.start}"

    fun session(i: Item): Session {
        val min = maxOf(i.minutes.rounded().toInt(), 1)
        val dist = i.km?.takeIf { it >= 0.05 }?.let { Helpers.fmtKg((it * 100).rounded() / 100) } ?: ""
        val plan = Plan(
            sessionType = i.type, title = if (dist.isEmpty()) i.name else "${dist}km ${i.type.lowercase()}",
            reasoning = "Recorded by ${i.source.ifEmpty { "another app" }}, from Health Connect.",
            exercises = listOf(Plan.Exercise(name = i.name, sets = 1)), estTimeMin = min,
        )
        return Session(
            id = sessionId(i), date = day(i.start), startedAt = i.start.toDouble(), checkin = null, plan = plan,
            log = listOf(listOf(SetLog(done = true, time = "$min", dist = dist))), finished = true, durationMin = min,
            origin = Session.FROM_HEALTH, originName = i.source,
            kcal = i.kcal?.takeIf { it >= 1 }?.rounded()?.toInt(), avgHr = i.heartRate?.rounded()?.toInt(),
        )
    }

    /** COACH's session type, a name every app recognises as cardio where it
     *  is (Stats.isCardio reads the name), and whether its distance means
     *  something — the steps between two sets of squats don't. */
    data class Kind(val type: String, val name: String, val travels: Boolean = false)

    fun kind(exerciseType: Int): Kind = when (exerciseType) {
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> Kind("Run", "Running", true)
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> Kind("Cycle", "Cycling", true)
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> Kind("Walk", "Walking (cardio)", true)
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> Kind("Hike", "Hike", true)
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
        ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS -> Kind("Strength", "Strength training")
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> Kind("Stretch & Mobility", "Yoga")
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES -> Kind("Stretch & Mobility", "Pilates")
        ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING, ExerciseSessionRecord.EXERCISE_TYPE_GUIDED_BREATHING -> Kind("Stretch & Mobility", "Stretching")
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL, ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> Kind("Cardio", "Swimming", true)
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> Kind("Cardio", "Elliptical", true)
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING, ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> Kind("Cardio", "Rowing (cardio)", true)
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING, ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE -> Kind("Cardio", "Stairs (cardio)")
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> Kind("Cardio", "HIIT (cardio)")
        ExerciseSessionRecord.EXERCISE_TYPE_BOOT_CAMP -> Kind("Cardio", "Cross training (cardio)")
        ExerciseSessionRecord.EXERCISE_TYPE_DANCING -> Kind("Cardio", "Dance (cardio)")
        ExerciseSessionRecord.EXERCISE_TYPE_BOXING, ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS -> Kind("Cardio", "Martial arts (cardio)")
        ExerciseSessionRecord.EXERCISE_TYPE_TENNIS, ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON, ExerciseSessionRecord.EXERCISE_TYPE_SQUASH,
        ExerciseSessionRecord.EXERCISE_TYPE_TABLE_TENNIS, ExerciseSessionRecord.EXERCISE_TYPE_RACQUETBALL -> Kind("Cardio", "Racket sport (cardio)")
        ExerciseSessionRecord.EXERCISE_TYPE_SOCCER -> Kind("Cardio", "Football (cardio)")
        ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL -> Kind("Cardio", "Basketball (cardio)")
        ExerciseSessionRecord.EXERCISE_TYPE_CRICKET -> Kind("Cardio", "Cricket (cardio)")
        ExerciseSessionRecord.EXERCISE_TYPE_SKATING, ExerciseSessionRecord.EXERCISE_TYPE_ICE_SKATING, ExerciseSessionRecord.EXERCISE_TYPE_SKIING,
        ExerciseSessionRecord.EXERCISE_TYPE_SNOWBOARDING, ExerciseSessionRecord.EXERCISE_TYPE_SNOWSHOEING, ExerciseSessionRecord.EXERCISE_TYPE_PADDLING,
        ExerciseSessionRecord.EXERCISE_TYPE_WHEELCHAIR -> Kind("Cardio", "Other cardio", true)
        else -> Kind("Cardio", "Other cardio")
    }
}

/** The arithmetic behind the daily history (no Health Connect calls). */
object HealthDays {
    /** Asleep intervals (ms) → hours per night (18:00 the evening before →
     *  14:00), named by the day it ends on. */
    fun nights(intervals: List<Pair<Long, Long>>, zone: ZoneId = Helpers.zone): Map<String, Double> {
        val byDay = HashMap<String, MutableList<Pair<Double, Double>>>()
        for ((a, b) in intervals) {
            val day = Instant.ofEpochMilli(a).atZone(zone).plusHours(6).toLocalDate()
            val from = maxOf(a, day.minusDays(1).atTime(18, 0).atZone(zone).toInstant().toEpochMilli())
            val to = minOf(b, day.atTime(14, 0).atZone(zone).toInstant().toEpochMilli())
            if (from < to) byDay.getOrPut(day.toString()) { mutableListOf() }.add(from / 1000.0 to to / 1000.0)
        }
        return byDay.mapValues { HealthConnectSync.mergedDurationSec(it.value) / 3600 }
    }

    /** year → its days as JSON text: older years are one compact document
     *  each, so opening the app doesn't have to load thousands of them. */
    fun archives(rows: List<HealthRow>): Map<String, String> =
        rows.groupBy { it.date.take(4) }.mapValues { (_, days) -> JSONValue.Arr(days.sortedBy { it.date }.map { it.toJson() }).toJsonString(sortKeys = true) }
}
