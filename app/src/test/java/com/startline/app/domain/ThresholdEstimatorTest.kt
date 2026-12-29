package com.startline.app.domain

import com.startline.app.data.Activity
import com.startline.app.data.ActivityIntervals
import com.startline.app.data.Sport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ThresholdEstimatorTest {

    private val today = LocalDate.of(2026, 12, 29)

    private fun run(
        name: String,
        date: LocalDate,
        distanceKm: Double,
        movingSec: Int,
        avgHr: Int? = null,
        rpe: Int? = null,
        isRace: Boolean = false,
        intervals: ActivityIntervals? = null,
    ) = Activity(
        id = "id-$name-${date.toEpochDay()}",
        userId = 1,
        sport = Sport.RUN,
        name = name,
        date = date,
        startLocal = "${date}T09:00:00",
        startEpoch = 0L,
        distanceM = distanceKm * 1000.0,
        movingSec = movingSec,
        elapsedSec = movingSec,
        load = 50.0,
        avgHr = avgHr,
        maxHr = null,
        avgSpeed = distanceKm * 1000.0 / movingSec,
        elevationM = null,
        calories = null,
        avgPower = null,
        normPower = null,
        ctl = null,
        atl = null,
        isRace = isRace,
        rpe = rpe,
        intervals = intervals,
    )

    @Test
    fun raceBasisMatchesUserExampleAndAgoText() {
        val race = run(
            name = "Гонка 10 км",
            date = LocalDate.of(2026, 11, 20),
            distanceKm = 10.0,
            movingSec = 2500, // 4:10 /км
            avgHr = 170,
            isRace = true,
        )
        val estimate = ThresholdEstimator.estimate(listOf(race), today)
        assertEquals(255, estimate.paceSec) // 4:10 × 1.015 = 4:13.7 → 4:15
        assertEquals(168, estimate.lthrRun) // 10 км ≈ 41 мин → пульс гонки − 2
        assertEquals(
            "Текущий темп ПАНО примерно 4:15 /км, на основании гонки 20.11.2026 (1 мес. 9 дней назад).",
            estimate.paceSummary,
        )
        assertEquals(
            "Текущий пульс ПАНО примерно 168 уд/мин, на основании гонки 20.11.2026 (1 мес. 9 дней назад).",
            estimate.hrSummary,
        )
        assertEquals(1, estimate.raceCount)
        assertEquals(0, estimate.intervalCount)
        assertEquals("гонки 20.11.2026", estimate.paceBasis)
    }

    @Test
    fun intervalBasisUsesWorkIntervalsAndRpe() {
        val date = today.minusDays(5)
        val quality = run(
            name = "Пороговая работа 5×6",
            date = date,
            distanceKm = 9.0,
            movingSec = 3000,
            avgHr = 135,
            rpe = 5,
            intervals = ActivityIntervals(reps = 5, repSec = 360, paceSec = 250.0, avgHr = 167, label = "1"),
        )
        val estimate = ThresholdEstimator.estimate(listOf(quality), today)
        assertEquals(250, estimate.paceSec) // 4:10 /км
        assertEquals(167, estimate.lthrRun)
        assertNotNull(estimate.paceBasis)
        assertTrue(estimate.paceBasis!!.startsWith("интервальной тренировки"))
        assertTrue(estimate.paceSummary!!.contains("на основании интервальной тренировки"))
        assertTrue(estimate.paceSummary!!.contains("(5 дней назад)"))
        assertEquals(0, estimate.raceCount)
        assertEquals(1, estimate.intervalCount)
    }

    @Test
    fun tempoLabelBelowThresholdShiftsPaceSlightlyFaster() {
        val quality = run(
            name = "4х2' активно (до ПАНО)",
            date = today.minusDays(3),
            distanceKm = 7.0,
            movingSec = 2400,
            rpe = 5,
            intervals = ActivityIntervals(reps = 4, repSec = 120, paceSec = 255.0, avgHr = 165),
        )
        val estimate = ThresholdEstimator.estimate(listOf(quality), today)
        // «до ПАНО» — чуть медленнее порога, значит порог примерно на 4 с/км быстрее.
        assertEquals(250, estimate.paceSec)
        // Отрезки 2 мин — пульс не успевает выйти на порог, поправка +3.
        assertEquals(168, estimate.lthrRun)
    }

    @Test
    fun excludesHardIntervalsAndJunkRaces() {
        val list = listOf(
            run(
                "Интервалы МПК 7х3'", today.minusDays(4), 9.5, 3858, avgHr = 128, rpe = 8,
                intervals = ActivityIntervals(7, 180, 225.0, 172),
            ),
            run(
                "Интервалы выше ПАНО 10х2'", today.minusDays(6), 9.3, 2672, avgHr = 151, rpe = 7,
                intervals = ActivityIntervals(10, 120, 240.0, 168),
            ),
            // «Активно (до ПАНО)» с RPE 4 — ещё не пороговая работа, в расчёт не идёт.
            run(
                "4х2' активно (до ПАНО)", today.minusDays(3), 7.2, 2296, avgHr = 147, rpe = 4,
                intervals = ActivityIntervals(4, 121, 328.7, 159),
            ),
            // Медленный «виртуальный забег» и слишком короткий старт не годятся как основание.
            run("Evening Вирт. забег", today.minusDays(20), 4.86, 2594, avgHr = 122, isRace = true),
            run("Короткий старт", today.minusDays(10), 0.407, 40, avgHr = 140, isRace = true),
            // Меньше 2 повторов — не интервальная сессия.
            run(
                "Пороговая работа", today.minusDays(2), 7.0, 2400, rpe = 5,
                intervals = ActivityIntervals(1, 600, 250.0, 168),
            ),
        )
        val estimate = ThresholdEstimator.estimate(list, today)
        assertFalse(estimate.hasData)
        assertEquals(0, estimate.raceCount)
        assertEquals(0, estimate.intervalCount)
    }

    @Test
    fun freshIntervalOutweighsOldRaceAndBothAreCounted() {
        val oldRace = run("Старая гонка 10 км", today.minusDays(200), 10.0, 2400, avgHr = 170, isRace = true)
        val freshQuality = run(
            "Пороговая работа 5×6", today.minusDays(4), 9.0, 3000, avgHr = 135, rpe = 5,
            intervals = ActivityIntervals(5, 360, 260.0, 168),
        )
        val estimate = ThresholdEstimator.estimate(listOf(oldRace, freshQuality), today)
        assertEquals(1, estimate.raceCount)
        assertEquals(1, estimate.intervalCount)
        assertTrue(estimate.paceBasis!!.contains("интервальной тренировки"))
        // Свежая сессия весит больше, но старая гонка чуть сдвигает среднее.
        assertTrue(estimate.paceSec!! in 255..260)
    }

    @Test
    fun raceDistanceFactorsAtBoundaries() {
        assertEquals(240.0 * 1.055, ThresholdEstimator.raceToThresholdPace(240.0, 5.0), 1e-9)
        assertEquals(240.0 * 1.015, ThresholdEstimator.raceToThresholdPace(240.0, 10.0), 1e-9)
        assertEquals(240.0 * 0.975, ThresholdEstimator.raceToThresholdPace(240.0, 21.0975), 1e-9)
        assertEquals(240.0 * 0.93, ThresholdEstimator.raceToThresholdPace(240.0, 42.195), 1e-9)
        // Между 5 и 10 км фактор плавно снижается.
        val mid = ThresholdEstimator.raceToThresholdPace(240.0, 7.5)
        assertTrue(mid < 240.0 * 1.055 && mid > 240.0 * 1.015)
    }

    @Test
    fun raceHrAdjustsByDuration() {
        assertEquals(174, ThresholdEstimator.raceHrToLthr(180, 20 * 60))
        assertEquals(176, ThresholdEstimator.raceHrToLthr(180, 35 * 60))
        assertEquals(178, ThresholdEstimator.raceHrToLthr(180, 45 * 60))
        assertEquals(180, ThresholdEstimator.raceHrToLthr(180, 80 * 60))
        assertEquals(185, ThresholdEstimator.raceHrToLthr(180, 190 * 60))
    }

    @Test
    fun agoTextPluralization() {
        assertEquals("сегодня", ThresholdEstimator.agoText(today, today))
        assertEquals("1 день назад", ThresholdEstimator.agoText(today.minusDays(1), today))
        assertEquals("2 дня назад", ThresholdEstimator.agoText(today.minusDays(2), today))
        assertEquals("5 дней назад", ThresholdEstimator.agoText(today.minusDays(5), today))
        assertEquals("1 мес. назад", ThresholdEstimator.agoText(today.minusDays(30), today))
        assertEquals("1 мес. 9 дней назад", ThresholdEstimator.agoText(LocalDate.of(2026, 11, 20), today))
        assertEquals("1 год 1 мес. назад", ThresholdEstimator.agoText(today.minusDays(400), today))
    }

    @Test
    fun noDataGivesEmptyEstimate() {
        val estimate = ThresholdEstimator.estimate(emptyList(), today)
        assertFalse(estimate.hasData)
        assertEquals(null, estimate.paceSummary)
        assertEquals(null, estimate.hrSummary)
    }
}
