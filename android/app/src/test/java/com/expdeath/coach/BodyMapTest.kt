package com.expdeath.coach

import androidx.compose.ui.geometry.Offset
import com.expdeath.coach.stats.Stats
import com.expdeath.coach.ui.Body
import com.expdeath.coach.ui.BodySide
import com.expdeath.coach.ui.BodySpot
import com.expdeath.coach.ui.MuscleMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The body picture: which muscles an exercise lights up, and tapping it
 *  (port of BodyMapTests.swift). */
class BodyMapTest {
    @Test fun exercisesLightTheRightMuscles() {
        assertEquals(setOf(BodySpot.Chest), MuscleMap.of("Flat Dumbbell Press")?.main)
        assertEquals(setOf(BodySpot.Chest), MuscleMap.of("Incline Machine Press")?.main)
        assertEquals(setOf(BodySpot.Quads), MuscleMap.of("Leg Press")?.main)
        assertEquals(setOf(BodySpot.Hamstrings, BodySpot.Glutes), MuscleMap.of("Romanian Deadlift")?.main)
        assertEquals(setOf(BodySpot.Triceps), MuscleMap.of("Cable Triceps Pushdown")?.main)
        assertEquals(setOf(BodySpot.Shoulders), MuscleMap.of("Overhead Press")?.main)
        assertNull(MuscleMap.of("Outdoor Walk"))
        assertNull(MuscleMap.of(""))
    }

    /** A picture never contradicts the group the charts count it under. */
    @Test fun picturesAgreeWithTheCharts() {
        for (n in listOf("Bench Press", "Face Pull", "Deadlift", "Shrug", "Leg Curl", "Hip Thrust", "Calf Raise", "Plank", "Hammer Curl", "Rear Delt Fly", "Lat Pulldown", "Arnold Press")) {
            val group = MuscleMap.ofGroup(Stats.muscleGroupOf(n))
            val main = MuscleMap.of(n)?.main.orEmpty()
            assertTrue("$n: $main vs $group", main.any { it in group })
        }
    }

    @Test fun theSpotUnderAFinger() {
        assertEquals(BodySpot.Chest, Body.spotAt(Offset(60f, 46f), BodySide.Front))
        assertEquals("both sides", BodySpot.Chest, Body.spotAt(Offset(40f, 46f), BodySide.Front))
        assertEquals(BodySpot.Knees, Body.spotAt(Offset(61.7f, 148.4f), BodySide.Front))
        assertEquals(BodySpot.LowerBack, Body.spotAt(Offset(58f, 84f), BodySide.Back))
        assertNull("far from the body", Body.spotAt(Offset(5f, 190f), BodySide.Front))
        // every spot can be hit somewhere
        assertEquals(BodySpot.entries.toSet(), (Body.front + Body.back).mapNotNull { it.spot }.toSet())
    }

    /** Words typed on the web that aren't on the picture survive a tap. */
    @Test fun tappingKeepsOtherWords() {
        assertEquals("chest", Body.toggled("chest", ""))
        assertEquals("left pinky, chest, lower back", Body.toggled("lower back", "Left pinky, chest"))
        assertEquals("left pinky", Body.toggled("chest", "Left pinky, chest"))
    }
}
