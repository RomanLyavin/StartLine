package com.startline.app.domain

import com.startline.app.data.Activity
import com.startline.app.data.Sport
import com.startline.app.data.Workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PlanMatcherTest {

    private val today = LocalDate.of(2026, 12, 17)

    private fun workout(id: Long, date: LocalDate = today, minutes: Int = 50, sport: Sport = Sport.RUN) = Workout(
        id = id, userId = 1, sport = sport, date = date, type = "easy",
        title = "Лёгкий бег", description = "", durationMin = minutes, target = "", load = 30.0, phase = "База",
    )

    private fun activity(id: String, date: LocalDate = today, minutes: Int = 50, sport: Sport = Sport.RUN) = Activity(
        id = id, userId = 1, sport = sport, name = "run", date = date, startLocal = "", startEpoch = 0,
        distanceM = 8000.0, movingSec = minutes * 60, elapsedSec = minutes * 60, load = 30.0,
        avgHr = 140, maxHr = 160, avgSpeed = 2.7, elevationM = null, calories = null,
        avgPower = null, normPower = null, ctl = null, atl = null,
    )

    @Test
    fun matchesSameDaySameSportWithinDurationWindow() {
        val matches = PlanMatcher.match(listOf(workout(1L)), listOf(activity("a1")))
        assertEquals("a1", matches[1L]?.id)
    }

    @Test
    fun allowsOneDayShiftButNotTwo() {
        val oneDay = PlanMatcher.match(listOf(workout(1L)), listOf(activity("a1", today.plusDays(1))))
        assertTrue(oneDay.containsKey(1L))
        val twoDays = PlanMatcher.match(listOf(workout(1L)), listOf(activity("a1", today.plusDays(2))))
        assertFalse(twoDays.containsKey(1L))
    }

    @Test
    fun rejectsWrongSportAndDurationsOutOfRange() {
        assertTrue(PlanMatcher.match(listOf(workout(1L)), listOf(activity("bike", sport = Sport.BIKE))).isEmpty())
        assertTrue(PlanMatcher.match(listOf(workout(1L, minutes = 50)), listOf(activity("short", minutes = 10))).isEmpty())
        assertTrue(PlanMatcher.match(listOf(workout(1L, minutes = 50)), listOf(activity("long", minutes = 150))).isEmpty())
    }

    @Test
    fun eachActivityIsUsedAtMostOnce() {
        val workouts = listOf(workout(1L), workout(2L))
        val matches = PlanMatcher.match(workouts, listOf(activity("a1")))
        assertEquals(1, matches.size)
        assertTrue(matches.containsKey(1L))
        assertFalse(matches.containsKey(2L))
    }
}
