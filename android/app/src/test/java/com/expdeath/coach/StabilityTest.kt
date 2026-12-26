package com.expdeath.coach

import com.expdeath.coach.models.FinishInfo
import com.expdeath.coach.models.Plan
import com.expdeath.coach.models.Session
import com.expdeath.coach.models.SetLog
import com.expdeath.coach.models.Backup
import com.expdeath.coach.models.JSONValue
import com.expdeath.coach.stats.Dashboard
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.sync.Cloud
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Things that once made the app stutter, lose typing or drop a workout
 *  (port of StabilityTests.swift). */
class StabilityTest {
    /** A workout still going at midnight stays open; yesterday's finished
     *  or forgotten ones don't come back. */
    @Test fun aWorkoutPastMidnightStays() {
        val midnight = LocalDate.now(Helpers.zone).atStartOfDay(Helpers.zone).toInstant().toEpochMilli()
        fun session(hoursBefore: Double, finished: Boolean = false): Session {
            val start = midnight - (hoursBefore * 3_600_000).toLong()
            val day = java.time.Instant.ofEpochMilli(start).atZone(Helpers.zone).toLocalDate().toString()
            return Session(id = "x", date = day, startedAt = start.toDouble(), checkin = null, plan = Plan(), log = emptyList(), finished = finished)
        }
        val halfPast = midnight + 30 * 60_000L
        assertTrue("started at 23:00, now 00:30", session(1.0).isCurrent(halfPast))
        assertFalse("finished yesterday", session(1.0, finished = true).isCurrent(halfPast))
        assertFalse("left open since yesterday morning", session(14.0).isCurrent(halfPast))
        assertFalse("three days ago", session(72.0).isCurrent(halfPast))
    }

    /** The rules look up a deletion marker for every session written and
     *  allow 20 lookups a batch: a backup of 40 workouts used to be refused. */
    @Test fun sessionsAreWrittenInBatchesTheRulesAccept() = assertTrue(Cloud.SESSIONS_PER_BATCH in 1..18)

    /** 120 sessions of five lifts: what a screen works out on every redraw
     *  has to stay quick. */
    @Test fun aLongLogStaysQuick() {
        val names = listOf(
            listOf("Bench Press", "Incline Press", "Lateral Raise", "Triceps Pushdown", "Dip"),
            listOf("Row", "Pulldown", "Curl", "Face Pull", "Shrug"), listOf("Squat", "Leg Press", "Leg Curl", "Calf Raise", "Lunge"),
        )
        val history = (0 until 120).map { i ->
            val day = Helpers.daysAgoStr((120 - i) * 2)
            val ex = names[i % 3]
            Session(
                id = "$day#1", date = day, startedAt = 0.0, checkin = null, plan = Plan(sessionType = "Push", exercises = ex.map { Plan.Exercise(name = it, sets = 4, reps = "8-12") }),
                log = ex.map { (0 until 4).map { n -> SetLog(weight = "${40 + i / 4}", reps = "${12 - n}", done = true) } },
                finished = true, fin = FinishInfo(7), durationMin = 60,
            )
        }
        Dashboard.notifications(history, null, null) // warm up
        val t = System.nanoTime()
        Dashboard.notifications(history, null, null)
        val ms = (System.nanoTime() - t) / 1e6
        assertTrue("the bell's inbox took $ms ms", ms < 400)
    }

    @Test fun aHealthWorkoutKeepsWhereItCameFrom() {
        val s = Session.fromJson(JSONValue.parse("""{"id":"2026-12-18#1","date":"2026-12-18","startedAt":1,"plan":{"sessionType":"Run"},"log":[],"finished":true,"origin":"health","originName":"Apple Watch","kcal":320,"avgHr":141}""")!!)!!
        assertTrue(s.isFromHealth); assertEquals("Apple Watch", s.originName); assertEquals(320, s.kcal); assertEquals(141, s.avgHr)
        val typed = Session.fromJson(JSONValue.parse("""{"id":"2026-12-18#2","date":"2026-12-18","startedAt":1,"plan":{"sessionType":"Run"},"log":[]}""")!!)!!
        assertFalse(typed.isFromHealth); assertNull(typed.kcal)
        assertEquals(0, Backup().sessions.size)
    }
}
