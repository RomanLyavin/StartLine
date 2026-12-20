package com.startline.app.domain

import com.startline.app.data.Activity
import com.startline.app.data.Sport
import com.startline.app.data.WellnessDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FatigueEngineTest {

    private val today = LocalDate.of(2026, 12, 17)

    private fun activity(daysAgo: Long, load: Double, id: String = "a$daysAgo") = Activity(
        id = id,
        userId = 1,
        sport = Sport.RUN,
        name = "run",
        date = today.minusDays(daysAgo),
        startLocal = "",
        startEpoch = 0,
        distanceM = 5000.0,
        movingSec = 1800,
        elapsedSec = 1800,
        load = load,
        avgHr = 140,
        maxHr = 160,
        avgSpeed = 2.8,
        elevationM = null,
        calories = null,
        avgPower = null,
        normPower = null,
        ctl = null,
        atl = null,
    )

    @Test
    fun emptyDataHasNoAssessment() {
        val f = FatigueEngine.compute(emptyList(), emptyList(), today)
        assertFalse(f.hasData)
        assertEquals("Нет данных", f.label)
        assertTrue(f.timeline.isEmpty())
    }

    @Test
    fun activitiesSetHasDataAndComputeLoad() {
        val f = FatigueEngine.compute(listOf(activity(0, 50.0), activity(2, 100.0)), emptyList(), today)
        assertTrue(f.hasData)
        assertEquals(150.0, f.load7, 0.01)
        assertEquals(150.0, f.load28, 0.01)
        assertEquals(4.0, f.acwr, 0.01)
        assertEquals("расчёт", f.source)
        assertTrue(f.ctl > 0.0)
        // Таймлайн — по одному дню от первой активности (2 дня назад) до сегодня, включая день без нагрузки.
        assertEquals(3, f.timeline.size)
        assertEquals(today.minusDays(2), f.timeline.first().date)
        assertEquals(today, f.timeline.last().date)
    }

    @Test
    fun staleWellnessOlderThanTwoDaysIsIgnored() {
        val stale = WellnessDay(
            date = today.minusDays(10),
            ctl = 999.0,
            atl = 1.0,
            rampRate = 77.0,
            restingHr = 30,
            weightKg = 70.0,
            sleepSecs = null,
            sleepScore = 99.0,
        )
        val f = FatigueEngine.compute(listOf(activity(0, 40.0)), listOf(stale), today)
        assertEquals("расчёт", f.source)
        assertTrue(f.ctl < 10.0)
        assertTrue(f.tsb > -10.0)
        assertNull(f.restingHrDelta)
        assertNull(f.sleepScore)
        assertTrue(f.hasData)
    }

    @Test
    fun freshWellnessOverridesComputedLoadAndReadiness() {
        val fresh = WellnessDay(
            date = today.minusDays(1),
            ctl = 70.0,
            atl = 55.0,
            rampRate = 4.0,
            restingHr = 50,
            weightKg = 70.0,
            sleepSecs = null,
            sleepScore = 82.0,
        )
        val f = FatigueEngine.compute(listOf(activity(0, 40.0)), listOf(fresh), today)
        assertEquals("intervals.icu", f.source)
        assertEquals(70.0, f.ctl, 0.001)
        assertEquals(55.0, f.atl, 0.001)
        assertEquals(15.0, f.tsb, 0.001)
        assertEquals(4.0, f.rampRate, 0.001)
        assertEquals(82.0, f.sleepScore!!, 0.001)
        assertEquals(0, f.restingHrDelta)
    }

    @Test
    fun firstActivityTodayStartsTimelineToday() {
        val f = FatigueEngine.compute(listOf(activity(0, 42.0)), emptyList(), today)
        assertEquals(1, f.timeline.size)
        assertEquals(today, f.timeline.first().date)
        assertTrue(f.ctl > 0.0)
    }

    @Test
    fun highTsbAndLowAcwrGivePositiveReadiness() {
        val fresh = WellnessDay(today, 60.0, 40.0, 0.0, 48, 70.0, null, 85.0)
        val steady = listOf(0L, 7L, 14L, 21L).map { activity(it, 30.0) }
        val f = FatigueEngine.compute(steady, listOf(fresh), today)
        assertEquals(20.0, f.tsb, 0.001)
        assertEquals(1.0, f.acwr, 0.01)
        assertEquals(RiskLevel.LOW, f.risk)
        assertTrue(f.readiness >= 80)
    }
}
