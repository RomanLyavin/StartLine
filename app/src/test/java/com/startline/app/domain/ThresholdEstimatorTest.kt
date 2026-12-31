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
        includeInCalc: Boolean = false,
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
        includeInCalc = includeInCalc,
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
            includeInCalc = true,
            intervals = ActivityIntervals(
                reps = 5, repSec = 360, paceSec = 250.0, avgHr = 167, label = "1",
                warmupSec = 600, cooldownSec = 600, restCount = 4, restSec = 480, structured = true,
            ),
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
            includeInCalc = true,
            intervals = ActivityIntervals(
                reps = 4, repSec = 120, paceSec = 255.0, avgHr = 165,
                warmupSec = 600, cooldownSec = 600, restCount = 3, restSec = 360, structured = true,
            ),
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
                intervals = ActivityIntervals(7, 180, 225.0, 172, structured = true, restCount = 6, restSec = 360),
            ),
            run(
                "Интервалы выше ПАНО 10х2'", today.minusDays(6), 9.3, 2672, avgHr = 151, rpe = 7,
                intervals = ActivityIntervals(10, 120, 240.0, 168, structured = true, restCount = 9, restSec = 1080),
            ),
            // «Активно (до ПАНО)» с RPE 4 — ещё не пороговая работа, в расчёт не идёт.
            run(
                "4х2' активно (до ПАНО)", today.minusDays(3), 7.2, 2296, avgHr = 147, rpe = 4,
                intervals = ActivityIntervals(4, 121, 328.7, 159, structured = true, restCount = 3, restSec = 360),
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
            includeInCalc = true,
            intervals = ActivityIntervals(5, 360, 260.0, 168, structured = true, restCount = 4, restSec = 480),
        )
        val estimate = ThresholdEstimator.estimate(listOf(oldRace, freshQuality), today)
        assertEquals(1, estimate.raceCount)
        assertEquals(1, estimate.intervalCount)
        assertTrue(estimate.paceBasis!!.contains("интервальной тренировки"))
        // Свежая сессия весит больше, но старая гонка чуть сдвигает среднее.
        assertTrue(estimate.paceSec!! in 255..260)
    }

    private fun bike(
        name: String,
        date: LocalDate,
        movingSec: Int = 3600,
        avgPower: Int? = null,
        normPower: Int? = null,
        avgHr: Int? = null,
        rpe: Int? = null,
        isRace: Boolean = false,
        includeInCalc: Boolean = false,
        intervals: ActivityIntervals? = null,
    ) = Activity(
        id = "bike-$name-${date.toEpochDay()}",
        userId = 1,
        sport = Sport.BIKE,
        name = name,
        date = date,
        startLocal = "${date}T09:00:00",
        startEpoch = 0L,
        distanceM = 30_000.0,
        movingSec = movingSec,
        elapsedSec = movingSec,
        load = 50.0,
        avgHr = avgHr,
        maxHr = null,
        avgSpeed = null,
        elevationM = null,
        calories = null,
        avgPower = avgPower,
        normPower = normPower,
        ctl = null,
        atl = null,
        isRace = isRace,
        rpe = rpe,
        intervals = intervals,
        includeInCalc = includeInCalc,
    )

    @Test
    fun bikeAndRunThresholdsAreEstimatedSeparately() {
        val runRace = run(
            name = "Гонка 10 км", date = today.minusDays(20), distanceKm = 10.0,
            movingSec = 2500, avgHr = 170, isRace = true,
        )
        val bikeRace = bike(
            name = "Вело разделка", date = today.minusDays(10),
            movingSec = 3600, normPower = 250, avgHr = 160, isRace = true,
        )
        val estimate = ThresholdEstimator.estimate(listOf(runRace, bikeRace), today)
        assertTrue(estimate.hasRunData)
        assertTrue(estimate.hasBikeData)
        // Бег считается только по беговой гонке.
        assertEquals(255, estimate.paceSec)
        assertEquals(168, estimate.lthrRun)
        assertEquals(1, estimate.raceCount)
        // Вело считается только по велогонке: час на 250 Вт → множитель 0.98 → FTP 245,
        // пульс 60 мин → −2.
        assertEquals(245, estimate.ftpWatts)
        assertEquals(158, estimate.lthrBike)
        assertEquals(1, estimate.bikeRaceCount)
        assertTrue(estimate.ftpSummary!!.contains("FTP примерно 245 Вт"))
        assertTrue(estimate.bikeHrSummary!!.contains("пульс ПАНО (вело)"))
    }

    @Test
    fun bikeWithoutRunDataDoesNotInventRunThresholds() {
        val bikeRace = bike(
            name = "Критериум", date = today.minusDays(5),
            movingSec = 1800, avgPower = 280, avgHr = 172, isRace = true,
        )
        val estimate = ThresholdEstimator.estimate(listOf(bikeRace), today)
        assertTrue(estimate.hasBikeData)
        assertFalse(estimate.hasRunData)
        assertEquals(null, estimate.paceSec)
        assertEquals(null, estimate.lthrRun)
        assertEquals(null, estimate.paceSummary)
        assertNotNull(estimate.ftpWatts)
    }

    @Test
    fun manuallyIncludedBikeRideCountsForFtpAndHrByRpe() {
        val steady = bike(
            name = "Ровная вело 2 часа", date = today.minusDays(3),
            movingSec = 5400, normPower = 230, avgHr = 150, rpe = 5, includeInCalc = true,
        )
        val estimate = ThresholdEstimator.estimate(listOf(steady), today)
        assertEquals(1, estimate.bikeIncludedCount)
        // 90 мин → множитель 1.00 → FTP 230 Вт; RPE 5–6 — средний пульс идёт как ПАНО напрямую.
        assertEquals(230, estimate.ftpWatts)
        assertEquals(150, estimate.lthrBike)
        assertEquals(0, estimate.bikeRaceCount)
    }

    @Test
    fun easyBikeRideWithLowRpeDoesNotLowerLthr() {
        val easy = bike(
            name = "Легкая вело", date = today, movingSec = 3600,
            normPower = 180, avgHr = 125, rpe = 3, includeInCalc = true,
        )
        val estimate = ThresholdEstimator.estimate(listOf(easy), today)
        // 60 мин → множитель 0.98: 180 × 0.98 = 176.4 → 176.
        assertEquals(176, estimate.ftpWatts)
        assertEquals(null, estimate.lthrBike)
        assertEquals(null, estimate.bikeHrSummary)
    }

    @Test
    fun bikeIntervalsUseWorkHrAndPower() {
        val intervals = ActivityIntervals(
            reps = 4, repSec = 300, paceSec = null, avgHr = 165,
            warmupSec = 600, cooldownSec = 600, restCount = 3, restSec = 240, structured = true,
        )
        val quality = bike(
            name = "Вело порог 4×5", date = today.minusDays(2), movingSec = 3600,
            normPower = 260, avgHr = 140, rpe = 5, includeInCalc = true, intervals = intervals,
        )
        val estimate = ThresholdEstimator.estimate(listOf(quality), today)
        assertEquals(1, estimate.bikeIntervalCount)
        // 60 мин → множитель 0.98: 260 × 0.98 = 254.8 → 255.
        assertEquals(255, estimate.ftpWatts)
        assertEquals(165, estimate.lthrBike)
    }

    @Test
    fun bikePowerToFtpAppliesDurationFactor() {
        // 90 мин → 1.00; 30 мин → 0.95; 8 мин → 0.85; 5 ч → 0.85.
        assertEquals(250.0, ThresholdEstimator.bikePowerToFtp(250.0, 5400)!!, 1e-9)
        assertEquals(250.0 * 0.95, ThresholdEstimator.bikePowerToFtp(250.0, 1800)!!, 1e-9)
        assertEquals(250.0 * 0.85, ThresholdEstimator.bikePowerToFtp(250.0, 480)!!, 1e-9)
        assertEquals(250.0 * 0.85, ThresholdEstimator.bikePowerToFtp(250.0, 5 * 3600)!!, 1e-9)
        assertEquals(null, ThresholdEstimator.bikePowerToFtp(0.0, 3600))
        assertEquals(null, ThresholdEstimator.bikePowerToFtp(250.0, 300))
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
    fun marathonRaceContributesPaceButNotHr() {
        // Московский марафон 2026: 42.4 км за 3:24:38, средний пульс 152, sub_type=RACE/race=true.
        val marathon = run(
            name = "Московский марафон 2026",
            date = today.minusDays(93),
            distanceKm = 42.407,
            movingSec = 12278,
            avgHr = 152,
            rpe = 8,
            isRace = true,
        )
        val estimate = ThresholdEstimator.estimate(listOf(marathon), today)
        assertEquals(1, estimate.raceCount)
        assertNotNull(estimate.paceSec)
        assertTrue(estimate.paceSec!! in 265..275) // ~4:29/км
        assertEquals(null, estimate.lthrRun) // пульс марафона (> 2 ч) не используем для ПАНО
        assertEquals(null, estimate.hrSummary)
        assertTrue(estimate.paceSummary!!.contains("на основании гонки"))
    }

    @Test
    fun noDataGivesEmptyEstimate() {
        val estimate = ThresholdEstimator.estimate(emptyList(), today)
        assertFalse(estimate.hasData)
        assertEquals(null, estimate.paceSummary)
        assertEquals(null, estimate.hrSummary)
        assertEquals(0, estimate.includedCount)
    }

    @Test
    fun manuallyIncludedSteadyRunCountsAsRace() {
        // Парковый 5 км за 20:50 (4:10/км), RPE 8 — ровный бег без интервалов.
        val steady = run(
            name = "Parkrun темп",
            date = today.minusDays(4),
            distanceKm = 5.0,
            movingSec = 1250,
            avgHr = 176,
            rpe = 8,
            includeInCalc = true,
        )
        val estimate = ThresholdEstimator.estimate(listOf(steady), today)
        assertEquals(265, estimate.paceSec) // 4:10 × 1.055 = 4:23.75 → 4:25
        assertEquals(170, estimate.lthrRun) // 20.8 мин → пульс гонки − 6
        assertEquals(1, estimate.includedCount)
        assertEquals(0, estimate.raceCount)
        assertEquals(0, estimate.intervalCount)
        assertTrue(
            estimate.paceSummary!!.contains("на основании учтённой тренировки «Parkrun темп» 25.12.2026")
        )
    }

    @Test
    fun manuallyIncludedEasySteadyRunHasLowWeightAndNoHr() {
        // Реальный кейс i228034523: 5.3 км за 32:13 (6:05/км), RPE 4, средний пульс 140.
        val easy = run(
            name = "Легко (74% макс, 64% резерва)",
            date = today,
            distanceKm = 5.301,
            movingSec = 1933,
            avgHr = 140,
            rpe = 4,
            includeInCalc = true,
        )
        val alone = ThresholdEstimator.estimate(listOf(easy), today)
        assertEquals(1, alone.includedCount)
        assertNotNull(alone.paceSec)
        assertTrue(alone.paceSec!! in 375..390)
        // Лёгкий ровный бег с RPE 4 не должен подменять пульс ПАНО.
        assertEquals(null, alone.lthrRun)
        assertEquals(null, alone.hrSummary)

        // При наличии настоящей гонки основание остаётся гонкой, а лёгкий бег почти не тянет темп.
        val race = run(
            name = "Гонка 10 км", date = LocalDate.of(2026, 11, 20), distanceKm = 10.0,
            movingSec = 2500, avgHr = 170, isRace = true,
        )
        val combined = ThresholdEstimator.estimate(listOf(race, easy), today)
        assertEquals("гонки 20.11.2026", combined.paceBasis)
        assertEquals(1, combined.includedCount)
        // Лёгкий бег RPE 4 имеет минимальный вес и почти не сдвигает порог от гонки (4:15).
        assertTrue(combined.paceSec!! in 255..260)
        assertEquals(168, combined.lthrRun)
    }

    @Test
    fun manuallyIncludedIntervalSessionUsesWorkIntervalsAndRpe8() {
        val intervals = ActivityIntervals(
            reps = 7, repSec = 180, paceSec = 225.0, avgHr = 172,
            warmupSec = 900, cooldownSec = 600, restCount = 6, restSec = 360, structured = true,
        )
        val activity = run(
            name = "Интервалы МПК 7х3'", date = today.minusDays(2), distanceKm = 9.49, movingSec = 3858,
            avgHr = 128, rpe = 8, intervals = intervals, includeInCalc = true,
        )
        val estimate = ThresholdEstimator.estimate(listOf(activity), today)
        // RPE 8 → рабочий темп 3:45 + 15 с/км = 4:00; пульс 172 + 1 (отрезок 3 мин) − 2 (RPE 8) = 171.
        assertEquals(240, estimate.paceSec)
        assertEquals(171, estimate.lthrRun)
        assertEquals(1, estimate.intervalCount)
        assertEquals(0, estimate.includedCount)
        assertTrue(estimate.paceSummary!!.contains("на основании интервальной тренировки"))
    }

    @Test
    fun manuallyIncludedThresholdIntervalsRpe5UseWorkPaceDirectly() {
        val intervals = ActivityIntervals(
            reps = 5, repSec = 360, paceSec = 250.0, avgHr = 168,
            warmupSec = 900, cooldownSec = 600, restCount = 4, restSec = 480, structured = true,
        )
        val activity = run(
            name = "Пороговая работа 5×6", date = today.minusDays(3), distanceKm = 9.0, movingSec = 3000,
            avgHr = 135, rpe = 5, intervals = intervals, includeInCalc = true,
        )
        val estimate = ThresholdEstimator.estimate(listOf(activity), today)
        assertEquals(250, estimate.paceSec)
        assertEquals(168, estimate.lthrRun)
        assertEquals(1, estimate.intervalCount)
        assertEquals(0, estimate.includedCount)
    }

    @Test
    fun includedIntervalNamedWorkoutWithoutSegmentsIsNotCountedAsSteadyRace() {
        // i226482522: по названию интервалы, но intervals.icu не отдал рабочие отрезки —
        // нельзя считать общий темп 6:40/км «гонкой».
        val intervalNamed = run(
            name = "Интервалы МПК 7х3'", date = today.minusDays(2), distanceKm = 9.49, movingSec = 3858,
            avgHr = 128, rpe = 8, includeInCalc = true,
            intervals = ActivityIntervals(0, 0, null, null, structured = false),
        )
        val estimate = ThresholdEstimator.estimate(listOf(intervalNamed), today)
        assertFalse(estimate.hasData)
        assertEquals(0, estimate.includedCount)
        assertEquals(0, estimate.intervalCount)

        val plainSteady = run(
            name = "Легко (74% макс, 64% резерва)", date = today, distanceKm = 5.301, movingSec = 1933,
            avgHr = 140, rpe = 4, includeInCalc = true,
        )
        assertTrue(ThresholdEstimator.estimate(listOf(plainSteady), today).hasData)
    }

    @Test
    fun includedIntervalRpeOffsetsMonotonic() {
        assertTrue(ThresholdEstimator.includedIntervalPaceOffset(4) < ThresholdEstimator.includedIntervalPaceOffset(5))
        assertEquals(0.0, ThresholdEstimator.includedIntervalPaceOffset(5), 1e-9)
        assertTrue(ThresholdEstimator.includedIntervalPaceOffset(7) > 0.0)
        assertTrue(ThresholdEstimator.includedIntervalPaceOffset(10) > ThresholdEstimator.includedIntervalPaceOffset(8))
        assertEquals(8.0, ThresholdEstimator.includedIntervalPaceOffset(null), 1e-9)
    }
}
