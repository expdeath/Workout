package com.expdeath.coach

import androidx.health.connect.client.records.ExerciseSessionRecord
import com.expdeath.coach.models.Checkin
import com.expdeath.coach.models.HealthRow
import com.expdeath.coach.models.JSONValue
import com.expdeath.coach.models.Plan
import com.expdeath.coach.models.Session
import com.expdeath.coach.models.SetLog
import com.expdeath.coach.models.forCoach
import com.expdeath.coach.models.toJson
import com.expdeath.coach.persistence.LocalStore
import com.expdeath.coach.stats.Calories
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.stats.Stats
import com.expdeath.coach.sync.Cloud
import com.expdeath.coach.sync.HealthDays
import com.expdeath.coach.sync.WorkoutMatch
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which Health Connect workouts become sessions, which are the same as
 *  one already logged, and what COACH saves back (port of
 *  HealthWorkoutsTests.swift). */
class HealthWorkoutsTest {
    private fun at(day: String, h: Double): Long =
        LocalDate.parse(day).atStartOfDay(Helpers.zone).toInstant().toEpochMilli() + (h * 3_600_000).toLong()

    private val now = at("2026-12-20", 20.0)

    private fun item(
        day: String, h: Double, min: Int, type: String = "Run", kcal: Double? = null, watch: Boolean = true, coach: Boolean = false, id: String? = null,
    ) = WorkoutMatch.Item(
        uid = "$day-$h-$min-$type-$watch-$coach", start = at(day, h), end = at(day, h) + min * 60_000L, minutes = min.toDouble(), type = type,
        name = if (type == "Run") "Running" else "Strength training", kcal = kcal, heartRate = 121.4, source = if (watch) "Samsung Health" else "Strava",
        rank = if (watch) 0 else 1, fromCoach = coach, sessionId = id,
    )

    private fun lifted(day: String, h: Double, min: Int? = 60, finished: Boolean = true) = Session(
        id = "$day#${at(day, h)}", date = day, startedAt = at(day, h).toDouble(), checkin = Checkin(),
        plan = Plan(sessionType = "Push", exercises = listOf(Plan.Exercise(name = "Bench Press"))),
        log = listOf(listOf(SetLog("60", "8", true))), finished = finished, durationMin = min,
    )

    private fun plan(
        items: List<WorkoutMatch.Item>, sessions: List<Session>, inProgress: Session? = null, deleted: Set<String> = emptySet(), since: Long? = null, max: Int = 1500,
    ) = WorkoutMatch.plan(items, sessions, inProgress, deleted, since, max, now)

    @Test fun anOutsideWorkoutArrivesOnce() {
        val run = item("2026-12-18", 7.0, 31, kcal = 320.4)
        val first = plan(listOf(run), emptyList())
        assertEquals(1, first.add.size)
        val s = first.add[0]
        assertEquals("Run", s.plan.sessionType); assertEquals(31, s.durationMin); assertEquals(320, s.kcal); assertEquals(121, s.avgHr)
        assertTrue(s.isFromHealth); assertNull("nobody rated it", s.fin); assertNull(s.plan.recoveryScore)
        assertTrue("never sent back to where it came from", first.export.isEmpty())
        assertTrue("already here", plan(listOf(run), listOf(s)).add.isEmpty())
        assertTrue("deleted in COACH stays deleted", plan(listOf(run), emptyList(), deleted = setOf(s.id)).add.isEmpty())
        assertTrue(plan(listOf(run), listOf(s)).export.isEmpty())
    }

    @Test fun theWatchRecordingOfACoachWorkoutIsNotASecondOne() {
        val push = lifted("2026-12-18", 18.0)
        val p = plan(listOf(item("2026-12-18", 18.1, 55, "Strength", kcal = 410.0)), listOf(push))
        assertTrue(p.add.isEmpty()); assertTrue("Health Connect has it", p.export.isEmpty())
        assertEquals(listOf(410), p.enrich.map { it.kcal }); assertEquals(push.id, p.enrich[0].id); assertEquals(push.log, p.enrich[0].log)
        // stopped and restarted: two pieces of one session
        val two = plan(listOf(item("2026-12-18", 18.0, 25, "Strength", kcal = 200.0), item("2026-12-18", 18.5, 25, "Strength", kcal = 180.0)), listOf(push))
        assertTrue(two.add.isEmpty()); assertEquals(listOf(380), two.enrich.map { it.kcal })
        // another workout that day is its own
        assertEquals(1, plan(listOf(item("2026-12-18", 7.0, 30)), listOf(push)).add.size)
    }

    @Test fun aWorkoutStillGoingInCoachIsNotImported() {
        val p = plan(listOf(item("2026-12-20", 19.0, 50, "Strength")), emptyList(), inProgress = lifted("2026-12-20", 19.0, min = null, finished = false))
        assertTrue(p.add.isEmpty()); assertTrue(p.export.isEmpty())
    }

    private fun typed(type: String, minutes: Int, startedAt: Double, title: String = "", name: String = "Running") = Session(
        id = "2026-12-18#1", date = "2026-12-18", startedAt = startedAt, checkin = null,
        plan = Plan(sessionType = type, title = title, exercises = listOf(Plan.Exercise(name = name))),
        log = listOf(listOf(SetLog(done = true, time = "$minutes"))), finished = true, durationMin = minutes,
    )

    @Test fun typedInRunMatchesByDayAndLength() {
        val run = item("2026-12-18", 7.0, 32)
        val t = typed("Run", 30, at("2026-12-18", 21.0).toDouble())
        assertTrue(plan(listOf(run), listOf(t)).add.isEmpty())
        // imported first, typed in later: the typed one stays
        val imported = plan(listOf(run), emptyList()).add[0]
        assertEquals(listOf(imported.id), plan(listOf(run), listOf(imported, t)).dropImported)
        assertEquals("a much longer run is another run", 1, plan(listOf(run), listOf(t.copy(durationMin = 90))).add.size)
    }

    @Test fun aTypedCardioStandsForOneWorkoutNotAll() {
        val t = typed("Cardio", 30, 0.0, "Outdoor walk", "Outdoor Walk")
        assertEquals(1, plan(listOf(item("2026-12-18", 7.0, 30, "Walk"), item("2026-12-18", 17.0, 31, "Walk")), listOf(t)).add.size)
        assertEquals("a run isn't that walk", 1, plan(listOf(item("2026-12-18", 7.0, 30)), listOf(t)).add.size)
        // Strava's copy of the matched walk isn't a new one either
        assertTrue(plan(listOf(item("2026-12-18", 7.0, 30, "Walk"), item("2026-12-18", 7.01, 30, "Walk", watch = false)), listOf(t)).add.isEmpty())
    }

    @Test fun twoRecordingsOfOneTrainingDontDoubleTheEnergy() {
        val p = plan(
            listOf(item("2026-12-18", 18.0, 55, "Strength", kcal = 400.0), item("2026-12-18", 18.0, 54, "Strength", kcal = 390.0, watch = false)),
            listOf(lifted("2026-12-18", 18.0)),
        )
        assertEquals(listOf(400), p.enrich.map { it.kcal })
    }

    @Test fun onlyTheNewestWhenThereAreTooMany() {
        val items = (1..9).map { item("2026-12-0$it", 7.0, 30) }
        val p = plan(items, emptyList(), max = 4)
        assertEquals(listOf("2026-12-06", "2026-12-07", "2026-12-08", "2026-12-09"), p.add.map { it.date }); assertEquals(5, p.leftOut)
        assertTrue("a second sync doesn't add the older ones after all", plan(items, p.add, max = 4).add.isEmpty())
    }

    @Test fun twoAppsRecordingTheSameRunCountOnce() {
        val p = plan(listOf(item("2026-12-18", 7.0, 30, watch = false), item("2026-12-18", 7.02, 31)), emptyList())
        assertEquals(1, p.add.size); assertEquals("the watch's copy", "Samsung Health", p.add[0].originName)
        assertTrue("two minutes isn't a workout", plan(listOf(item("2026-12-18", 7.0, 2)), emptyList()).add.isEmpty())
    }

    /** Someone with an iPhone and an Android phone: the run came in from the
     *  other phone already, its start a few seconds off. */
    @Test fun aWorkoutTheOtherPhoneImportedIsNotASecondOne() {
        val there = plan(listOf(item("2026-12-18", 7.0, 31)), emptyList()).add[0]
        val here = item("2026-12-18", 7.004, 31)
        assertTrue(plan(listOf(here), listOf(there)).add.isEmpty())
        assertTrue("and it stays", plan(listOf(here), listOf(there)).dropImported.isEmpty())
        assertEquals("a run that evening is another one", 1, plan(listOf(item("2026-12-18", 19.0, 31)), listOf(there)).add.size)
    }

    @Test fun coachWorkoutsGoToHealthConnectOnce() {
        val push = lifted("2026-12-18", 18.0)
        assertEquals(listOf(WorkoutMatch.Export(push.id, "Push", at("2026-12-18", 18.0), at("2026-12-18", 19.0))), plan(emptyList(), listOf(push)).export)
        val copy = item("2026-12-18", 18.0, 60, "Strength", coach = true, id = push.id)
        val again = plan(listOf(copy), listOf(push))
        assertTrue(again.export.isEmpty()); assertEquals(1, again.known); assertTrue(again.add.isEmpty()); assertTrue(again.removeFromHealth.isEmpty())
        assertEquals("deleted in COACH", setOf(copy.uid), plan(listOf(copy), emptyList(), deleted = setOf(push.id)).removeFromHealth)
        assertTrue("not loaded here isn't the same as deleted", plan(listOf(copy), emptyList()).removeFromHealth.isEmpty())
        // the watch's recording arrives after ours: ours goes
        val watch = item("2026-12-18", 18.0, 58, "Strength")
        assertEquals(setOf(copy.uid), plan(listOf(copy, watch), listOf(push)).removeFromHealth)
    }

    @Test fun nothingIsGuessedForHealthConnect() {
        assertTrue("unknown length", plan(emptyList(), listOf(lifted("2026-12-18", 18.0, min = null))).export.isEmpty())
        assertTrue("just finished: the watch's copy may be on its way", plan(emptyList(), listOf(lifted("2026-12-20", 18.9))).export.isEmpty())
        assertTrue("older than what was read", plan(emptyList(), listOf(lifted("2026-10-01", 18.0)), since = at("2026-11-20", 0.0)).export.isEmpty())
        assertEquals(1, plan(emptyList(), listOf(lifted("2026-10-01", 18.0))).export.size)
    }

    /** Health Connect answers energy and heart rate one workout at a time,
     *  so only the ones that need them are asked about — and one whose
     *  numbers didn't come isn't added half empty. */
    @Test fun numbersAreAskedForOnlyWhereTheyMatter() {
        val run = item("2026-12-18", 7.0, 31)
        val gym = item("2026-12-17", 18.0, 58, "Strength")
        val push = lifted("2026-12-17", 18.0)
        val p = plan(listOf(run, gym), listOf(push))
        assertEquals(setOf(run.uid, gym.uid), p.wants)
        assertTrue("both known already", plan(listOf(run, gym), listOf(push.copy(kcal = 300), p.add[0])).wants.isEmpty())
        val later = plan(listOf(run.copy(waiting = true)), emptyList())
        assertTrue(later.add.isEmpty()); assertEquals(1, later.waiting)
    }

    @Test fun cardioNamesAreRecognised() {
        for (t in 0..83) {
            val k = WorkoutMatch.kind(t)
            if (k.type == "Strength" || k.type == "Stretch & Mobility") assertFalse(k.name, Stats.isCardio(k.name)) else assertTrue(k.name, Stats.isCardio(k.name))
        }
        assertEquals("Run", WorkoutMatch.kind(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL).type)
        assertFalse("the steps between two sets of squats aren't a distance", WorkoutMatch.kind(ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING).travels)
    }

    @Test fun sessionSurvivesTheRoundTripAndMeasuredEnergyWins() {
        val s = plan(listOf(item("2026-12-18", 7.0, 31, kcal = 320.0).copy(km = 5.204)), emptyList()).add[0]
        assertEquals("5.2km run", s.plan.title); assertEquals("5.2", s.log[0][0].dist)
        val back = Session.fromJson(JSONValue.parse(s.toJson().toJsonString())!!)!!
        assertTrue(back.isFromHealth); assertEquals(320, back.kcal); assertEquals("Samsung Health", back.originName)
        assertEquals(320, Calories.estimate(back))
        assertEquals("counts like any other", Stats.weekStats(listOf(lifted("2026-12-18", 7.0))).thisWeek, Stats.weekStats(listOf(s)).thisWeek)
        assertEquals(1, listOf(s, s.copy(plan = s.plan.copy(sessionType = "Walk"))).forCoach.size)
    }

    @Test fun nightsAndYears() {
        val n = HealthDays.nights(listOf(
            at("2026-12-17", 23.0) to at("2026-12-18", 3.0), at("2026-12-18", 2.0) to at("2026-12-18", 7.0), at("2026-12-18", 16.0) to at("2026-12-18", 17.0),
        ))
        assertEquals("one night, overlap once, no afternoon nap", mapOf("2026-12-18" to 8.0), n)
        val a = HealthDays.archives(listOf(HealthRow("2023-05-02", steps = 9000.0), HealthRow("2023-05-01", hrv = 50.0), HealthRow("2024-01-01", rhr = 55.0)))
        assertEquals(listOf("2023", "2024"), a.keys.sorted())
        assertEquals(listOf("2023-05-01", "2023-05-02"), JSONValue.parse(a.getValue("2023"))!!.array!!.mapNotNull { HealthRow.fromJson(it)?.date })
    }

    @Test fun fillingHealthNeverOverwrites() {
        Cloud.offline = true
        LocalStore.wipe()
        try {
            LocalStore.mergeHealth(HealthRow("2026-05-01", hrv = 48.0))
            LocalStore.fillHealth(listOf(HealthRow("2026-05-01", hrv = 99.0, steps = 8000.0), HealthRow("2026-04-30", rhr = 57.0)))
            val h = LocalStore.backup.health
            assertEquals(listOf("2026-04-30", "2026-05-01"), h.map { it.date })
            assertEquals(48.0, h[1].hrv!!, 0.0); assertEquals(8000.0, h[1].steps!!, 0.0)
        } finally { LocalStore.wipe() }
    }
}
