package com.expdeath.coach

import com.expdeath.coach.models.FinishInfo
import com.expdeath.coach.models.HealthRow
import com.expdeath.coach.models.JSONValue
import com.expdeath.coach.models.Plan
import com.expdeath.coach.models.SavedWorkout
import com.expdeath.coach.models.Session
import com.expdeath.coach.models.SetLog
import com.expdeath.coach.models.Workouts
import com.expdeath.coach.persistence.LocalStore
import com.expdeath.coach.stats.Dashboard
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.sync.Cloud
import com.expdeath.coach.sync.HealthIngest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Behaviour the web app has that the native apps must match
 *  (src/utils/healthIngest.js, src/utils/workouts.js). */
class ParityTest {
    @Before fun setUp() {
        Cloud.offline = true
        LocalStore.wipe()
    }

    @Test fun pastedHealthTextFillsTodaysNumbers() {
        HealthIngest.storeToday("  HRV: 48 RHR: 57 SleepHrs: 7.5 Steps: 8,432  ")
        val row = LocalStore.backup.health.first { it.date == Helpers.todayStr() }
        assertEquals(48.0, row.hrv!!, 0.0); assertEquals(57.0, row.rhr!!, 0.0)
        assertEquals(7.5, row.sleepH!!, 0.0); assertEquals(8432.0, row.steps!!, 0.0)
        assertEquals("HRV: 48 RHR: 57 SleepHrs: 7.5 Steps: 8,432", HealthIngest.todaysText())
    }

    @Test fun textWithoutNumbersPrefillsButWritesNoRow() {
        HealthIngest.storeToday("felt great, slept well")
        assertTrue(LocalStore.backup.health.isEmpty())
        assertEquals("felt great, slept well", HealthIngest.todaysText())
    }

    @Test fun clipboardHeuristicMatchesTheWeb() {
        assertTrue(HealthIngest.looksLikeHealthData("HRV 52 · RHR 57 · Steps 8400"))
        assertFalse(HealthIngest.looksLikeHealthData("buy milk"))
        assertFalse(HealthIngest.looksLikeHealthData("sleep well"))
        assertFalse(HealthIngest.looksLikeHealthData("HRV 5".repeat(200)))
    }

    @Test fun reparseFillsMissingFieldsAndRepairsDoubledSleep() {
        LocalStore.mergeHealth(HealthRow("2026-09-01", raw = "HRV: 50 RHR: 60"))
        LocalStore.mergeHealth(HealthRow("2026-09-02", sleepH = 15.0, raw = "SleepHrs: 54000"))
        HealthIngest.reparseRows()
        val h = LocalStore.backup.health.associateBy { it.date }
        assertEquals(50.0, h["2026-09-01"]!!.hrv!!, 0.0); assertEquals(60.0, h["2026-09-01"]!!.rhr!!, 0.0)
        assertEquals("doubled sleep repaired", 7.5, h["2026-09-02"]!!.sleepH!!, 0.0)
    }

    @Test fun savedWorkoutPlansRecordWhereTheyCameFrom() {
        val w = SavedWorkout(id = "w1", name = "Upper A", source = "trainer", trainer = "Sam", adapt = true,
            exercises = listOf(SavedWorkout.Exercise("Bench Press", 2, "6")))
        val p = Workouts.templateToPlan(w, emptyList())
        assertEquals(JSONValue.obj("id" to JSONValue.Str("w1"), "name" to JSONValue.Str("Upper A"), "source" to JSONValue.Str("trainer"),
            "trainer" to JSONValue.Str("Sam"), "adapt" to JSONValue.Bool(true)), p.fromWorkout)
        assertEquals("2 sets × 2.5 min, like the web (no 30-min floor)", 5, p.estTimeMin)
        val exact = Workouts.enforceExact(Plan(sessionType = "Push"), w, emptyList())
        assertEquals(JSONValue.Bool(false), exact.fromWorkout!!.obj!!["adapt"])
        // and it round-trips through the stored session JSON
        assertEquals(p.fromWorkout, Plan.fromJson(p.toJson())!!.fromWorkout)
        assertNull(Plan.fromJson(Plan(sessionType = "Push").toJson())!!.fromWorkout)
    }

    /** Today's card after the workout: what you did, never what was planned. */
    @Test fun aFinishedWorkoutShowsWhatWasDone() {
        val push = Plan(sessionType = "Push", estTimeMin = 55, exercises = listOf(
            Plan.Exercise(name = "Bench Press", sets = 2, reps = "8", rpe = "8", suggestedWeight = "60kg"),
            Plan.Exercise(name = "Lateral Raise", sets = 3, reps = "15", suggestedWeight = "10kg")))
        val s = Session("t1", "2026-01-08", 0.0, null, push,
            listOf(listOf(SetLog(weight = "60", reps = "8", done = true), SetLog(weight = "62.5", reps = "8", done = true)), listOf(SetLog(), SetLog(), SetLog())),
            finished = true, fin = FinishInfo(rpe = 9))
        assertEquals("too short to time: no minutes rather than the plan's 55", Dashboard.Done(0.0, 0.0, 980, 9), Dashboard.done(s))
        assertEquals(41.0, Dashboard.done(s.copy(durationMin = 41)).min, 0.0)
        assertEquals("the picture leaves out the raises you skipped", listOf("Bench Press"), Dashboard.trained(s))
        assertEquals("still going: the whole plan", listOf("Bench Press", "Lateral Raise"), Dashboard.trained(s.copy(finished = false)))
        assertEquals("nothing ticked: what it was meant to be", listOf("Bench Press", "Lateral Raise"), Dashboard.trained(s.copy(log = emptyList())))
        val run = Session("t2", "2026-01-08", 0.0, null, Plan(sessionType = "Cardio", estTimeMin = 30, exercises = listOf(Plan.Exercise(name = "Easy Run", sets = 1, reps = "30 min"))),
            listOf(listOf(SetLog(done = true, time = "31", dist = "4.2"))), finished = true, fin = FinishInfo(rpe = 5), durationMin = 34)
        assertEquals("a run: the time and distance you logged", Dashboard.Done(31.0, 4.2, 0, 5), Dashboard.done(run))
        val withCore = run.copy(plan = run.plan.copy(exercises = run.plan.exercises + Plan.Exercise(name = "Plank", sets = 1, reps = "45s")), log = run.log + listOf(listOf(SetLog(done = true))))
        assertEquals("with core work after it: start to finish, and still the distance", Dashboard.Done(34.0, 4.2, 0, 5), Dashboard.done(withCore))
        assertEquals(31.0, Dashboard.done(withCore.copy(durationMin = null)).min, 0.0)
    }

    @Test fun emptyWorkoutStillEstimatesThirtyMinutes() =
        assertEquals(30, Workouts.templateToPlan(SavedWorkout(name = "Empty"), emptyList()).estTimeMin)
}
