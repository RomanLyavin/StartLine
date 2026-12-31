package com.startline.app.domain

import com.startline.app.data.Profile
import com.startline.app.data.Race
import com.startline.app.data.RacePriority
import com.startline.app.data.Sport
import com.startline.app.data.Workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Генератор плана: частота силовых, дни тренировок, велодни, разгрузочные недели,
 * схемы периодизации и адаптация по факту (ExecutionFeedback).
 */
class PlanEngineTest {

    // 23 ноября 2026 — понедельник, чтобы недели плана начинались с today.
    private val today = LocalDate.of(2026, 11, 23)

    // Для проверки частоты силовых разгрузка не должна попадать в 4-недельный план.
    private fun profile(everyWeeks: Int): Profile = Profile(
        userId = 1,
        trainingDays = 7,
        strengthDay = 4, // четверг → смещение 3 внутри недели
        strengthEveryWeeks = everyWeeks,
        loadWeeksBeforeUnload = 4,
    )

    private fun strengthSessions(everyWeeks: Int): List<Workout> =
        PlanEngine.generate(profile(everyWeeks), FatigueState(ctl = 60.0), emptyList(), today, weeks = 4)
            .filter { it.type == "strength" }

    private fun offsets(sessions: List<Workout>): List<Long> =
        sessions.map { ChronoUnit.DAYS.between(today, it.date) }

    private fun week(plan: List<Workout>, index: Int): List<Workout> {
        val start = today.plusWeeks(index.toLong())
        val end = start.plusDays(6)
        return plan.filter { !it.date.isBefore(start) && !it.date.isAfter(end) }
    }

    private fun offsetsInWeek(plan: List<Workout>, index: Int, type: String): List<Long> {
        val start = today.plusWeeks(index.toLong())
        return plan.filter { it.type == type && it.date in start..start.plusDays(6) }
            .map { ChronoUnit.DAYS.between(start, it.date) }
    }

    @Test
    fun everyWeekPutsStrengthInAllWeeks() {
        assertEquals(listOf(3L, 10L, 17L, 24L), offsets(strengthSessions(1)))
    }

    @Test
    fun everyTwoWeeksPutsStrengthOnlyInFirstAndThirdWeek() {
        assertEquals(listOf(3L, 17L), offsets(strengthSessions(2)))
    }

    @Test
    fun everyThreeWeeksPutsStrengthInFirstAndFourthWeek() {
        assertEquals(listOf(3L, 24L), offsets(strengthSessions(3)))
    }

    @Test
    fun everyFourWeeksPutsStrengthOnlyInFirstWeek() {
        assertEquals(listOf(3L), offsets(strengthSessions(4)))
    }

    @Test
    fun strengthFrequencyIsAnchoredToCalendarWeekNotBlockIndex() {
        // Если опорный день на середину блока (через неделю), силовая ставится на неделях 1 и 3.
        val sessions = PlanEngine.generate(
            profile(2), FatigueState(ctl = 60.0), emptyList(), today, weeks = 4,
            strengthAnchorDay = today.plusWeeks(1),
        ).filter { it.type == "strength" }
        assertEquals(listOf(10L, 24L), offsets(sessions))
    }

    @Test
    fun oneTrainingDayGivesOnlyLongAerobicSession() {
        val p = profile(1).copy(trainingDays = 1)
        val list = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 2)
        assertTrue(list.isNotEmpty())
        assertTrue(list.any { it.type == "long" })
        assertTrue(list.none { it.sport == Sport.STRENGTH })
        assertTrue(list.none { it.type in setOf("vo2", "threshold", "tempo", "sweetspot", "bike_vo2") })
    }

    @Test
    fun twoTrainingDaysGiveLongAndEasyOnly() {
        val p = profile(1).copy(trainingDays = 2)
        val list = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 2)
        assertTrue(list.any { it.type == "long" })
        assertTrue(list.any { it.type == "easy" })
        assertTrue(list.none { it.sport == Sport.STRENGTH })
        assertTrue(list.none { it.type in setOf("vo2", "threshold", "tempo", "sweetspot", "bike_vo2") })
    }

    @Test
    fun threeTrainingDaysIncludeAerobicEasyAndOneQualitySession() {
        val p = profile(1).copy(trainingDays = 3)
        val list = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 2)
        assertTrue(list.any { it.type == "long" })
        assertTrue(list.any { it.type == "easy" })
        assertTrue(list.any { it.type in setOf("tempo", "threshold", "vo2", "sweetspot", "bike_vo2") })
        assertTrue(list.none { it.sport == Sport.STRENGTH })
    }

    @Test
    fun qualityWorkoutsCarryIntervalStructure() {
        val p = profile(1).copy(trainingDays = 6, periodization = "VO2_FIRST")
        val vo2 = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1)
            .first { it.type == "vo2" }
        assertEquals(5, vo2.reps)
        assertEquals(180, vo2.repSec)
        assertEquals(120, vo2.restSec)
        assertEquals(5, vo2.zoneIndex)
        assertTrue(vo2.description.contains("5×3 мин"))
    }

    @Test
    fun descriptionsContainDetailedStructuredScheme() {
        val p = Profile(
            userId = 1, trainingDays = 5, longRunDay = 7, highIntensityDay = 2, strengthDay = 4,
            periodization = "NORWEGIAN_SINGLES", loadWeeksBeforeUnload = 4,
            thresholdPaceSec = 240, lthrRun = 170, hrMaxRun = 190,
        )
        val w0 = week(PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1), 0)
        val threshold = w0.first { it.type == "threshold" }
        assertTrue(threshold.description.contains("Разминка: 15 мин"))
        assertTrue(threshold.description.contains("Основная часть: ${threshold.reps}×"))
        assertTrue(threshold.description.contains("Отдых между отрезками: 2 мин — трусцой/очень легко"))
        assertTrue(threshold.description.contains("Заминка: 10 мин"))
        val easy = w0.first { it.type == "easy" }
        assertTrue(easy.description.contains("Разминка: 5 мин"))
        assertTrue(easy.description.contains("Основная часть:"))
        assertTrue(easy.description.contains("Заминка: 5 мин"))
        val long = w0.first { it.type == "long" }
        assertTrue(long.description.contains("Разминка:"))
        assertTrue(long.description.contains("Основная часть:"))
        assertTrue(long.description.contains("Заминка:"))
    }

    // ---------- разгрузочные недели ----------

    @Test
    fun defaultWaveMakesFourthWeekRecovery() {
        val p = Profile(userId = 1, trainingDays = 6, loadWeeksBeforeUnload = 3, longRunDay = 6, highIntensityDay = 2, strengthDay = 4)
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 4)
        for (i in 0..2) {
            val w = week(plan, i)
            assertTrue(w.isNotEmpty())
            assertTrue("week $i must be loading", w.none { it.phase.contains("разгрузка") })
        }
        val recovery = week(plan, 3)
        assertTrue(recovery.isNotEmpty())
        assertTrue(recovery.all { it.phase.contains("разгрузка") })
        assertTrue(recovery.none { it.sport == Sport.STRENGTH })
        assertTrue(recovery.none { it.type in setOf("vo2", "threshold", "tempo", "sweetspot", "bike_vo2") })
        // Объём и нагрузка разгрузочной недели заметно ниже нагрузочной.
        val loadBefore = week(plan, 2).sumOf { it.load }
        val loadRecovery = recovery.sumOf { it.load }
        assertTrue("recovery load $loadRecovery should be < 0.85 of $loadBefore", loadRecovery < loadBefore * 0.85)
        val durationBefore = week(plan, 2).sumOf { it.durationMin }
        val durationRecovery = recovery.sumOf { it.durationMin }
        assertTrue("recovery duration $durationRecovery should be < 0.9 of $durationBefore", durationRecovery < durationBefore * 0.9)
    }

    @Test
    fun unloadFrequencyTwoGivesRecoveryEveryThirdWeek() {
        val p = Profile(userId = 1, trainingDays = 6, loadWeeksBeforeUnload = 2, longRunDay = 6, highIntensityDay = 2, strengthDay = 4)
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 6)
        val recoveryWeeks = (0..5).filter { i -> week(plan, i).any { it.phase.contains("разгрузка") } }
        assertEquals(listOf(2, 5), recoveryWeeks)
    }

    @Test
    fun explicitAnchorShiftsRecoveryWave() {
        // Якорь на неделю раньше: при loadWeeks=3 разгрузка попадает на 3-ю неделю плана (индекс 2).
        val p = Profile(
            userId = 1, trainingDays = 6, loadWeeksBeforeUnload = 3,
            longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            waveAnchorEpochDay = today.minusWeeks(1).toEpochDay(),
        )
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 3)
        assertTrue(week(plan, 0).none { it.phase.contains("разгрузка") })
        assertTrue(week(plan, 1).none { it.phase.contains("разгрузка") })
        assertTrue(week(plan, 2).all { it.phase.contains("разгрузка") })
    }

    // ---------- велодни ----------

    @Test
    fun bikeDaysMaskPlacesBikeSessionsOnSelectedDays() {
        // Пн (бит 0) и Чт (бит 3) — велодни; 6 тренировок в неделю.
        val p = Profile(
            userId = 1, trainingDays = 6, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            loadWeeksBeforeUnload = 4, bikeDaysMask = 1 or 8,
        )
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1)
        val bikes = plan.filter { it.sport == Sport.BIKE }
        assertEquals(2, bikes.size)
        assertEquals(setOf(0L, 3L), bikes.map { ChronoUnit.DAYS.between(today, it.date) }.toSet())
        assertTrue(bikes.any { it.type == "sweetspot" })
        assertTrue(bikes.any { it.type == "long" })
        // Остальные занятия — бег/силовая и не стоят на велоднях.
        val others = plan.filter { it.sport != Sport.BIKE }
        assertTrue(others.none { ChronoUnit.DAYS.between(today, it.date) in setOf(0L, 3L) })
        assertEquals(4, others.size)
        assertTrue(others.any { it.sport == Sport.RUN && it.type == "long" })
    }

    @Test
    fun runDaysMaskPlacesRunsOnSelectedDays() {
        // Дни бега: Пн, Ср, Пт, Вс (биты 0, 2, 4, 6); силовая — отдельно в четверг.
        val p = Profile(
            userId = 1, trainingDays = 4, loadWeeksBeforeUnload = 4,
            runDaysMask = (1 shl 0) or (1 shl 2) or (1 shl 4) or (1 shl 6),
            longRunDay = 7, highIntensityDay = 2, strengthDay = 4, strengthEveryWeeks = 4,
        )
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1)
        val runs = plan.filter { it.sport == Sport.RUN }
        assertEquals(setOf(0L, 2L, 4L, 6L), runs.map { ChronoUnit.DAYS.between(today, it.date) }.toSet())
        assertEquals(4, runs.size)
        assertTrue(runs.any { it.type == "long" && ChronoUnit.DAYS.between(today, it.date) == 6L })
        assertTrue(plan.any { it.sport == Sport.STRENGTH && ChronoUnit.DAYS.between(today, it.date) == 3L })
    }

    @Test
    fun runDaysMaskBikeDayHasPriorityOverRunOnSameDay() {
        // Бег: Пн и Ср; вело: Ср. В среду должна остаться велотренировка, бег только в понедельник.
        val p = Profile(
            userId = 1, trainingDays = 2, loadWeeksBeforeUnload = 4,
            runDaysMask = (1 shl 0) or (1 shl 2), bikeDaysMask = 1 shl 2,
            longRunDay = 7, highIntensityDay = 2, strengthDay = 4, strengthEveryWeeks = 4,
        )
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1)
        val runs = plan.filter { it.sport == Sport.RUN }
        assertEquals(listOf(0L), runs.map { ChronoUnit.DAYS.between(today, it.date) })
        assertTrue(plan.any {
            it.sport == Sport.BIKE && ChronoUnit.DAYS.between(today, it.date) == 2L
        })
    }

    @Test
    fun bikeDaysKeepAtLeastOneRunDayWhenTwoTrainingDays() {
        val p = Profile(
            userId = 1, trainingDays = 2, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            bikeDaysMask = 0x7F,
        )
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1)
        assertEquals(2, plan.size)
        assertEquals(1, plan.count { it.sport == Sport.BIKE })
        val run = plan.first { it.sport == Sport.RUN }
        assertEquals("long", run.type)
        // Длинная пробежка не ставится на велодень (пн) — уходит на ближайший свободный день.
        assertNotEquals(0L, ChronoUnit.DAYS.between(today, run.date))
    }

    @Test
    fun singleTrainingDayWithBikeMaskGivesOnlyBike() {
        val p = Profile(userId = 1, trainingDays = 1, bikeDaysMask = 4) // среда
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1)
        assertEquals(1, plan.size)
        assertEquals(Sport.BIKE, plan[0].sport)
        assertEquals("endurance", plan[0].type)
    }

    @Test
    fun bikeVo2OnVo2Block() {
        val p = Profile(
            userId = 1, trainingDays = 5, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            periodization = "VO2_FIRST", loadWeeksBeforeUnload = 4, bikeDaysMask = 1 or 8,
        )
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1)
        val bike = plan.first { it.sport == Sport.BIKE && it.date == today }
        assertEquals("bike_vo2", bike.type)
        assertEquals(5, bike.reps)
        assertEquals(180, bike.repSec)
    }

    // ---------- схемы периодизации ----------

    @Test
    fun volumeFirstStartsAerobicAndEndsRaceSpecific() {
        // Нагрузочные недели (волна 3+1): 0,1,2 — нагрузочные, 3 — разгрузка, 4 — снова нагрузочная.
        val p = Profile(
            userId = 1, trainingDays = 6, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            periodization = "VOLUME_FIRST", loadWeeksBeforeUnload = 3,
        )
        // 5-недельный цикл: Аэробный объём, Развитие объёма, Пороговый блок, МПК и скорость, Специфика гонки.
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 5)
        val phases = listOf(0, 1, 2, 4).map { week(plan, it).first().phase }
        assertEquals(
            listOf("Аэробный объём", "Развитие объёма", "Пороговый блок", "Специфика гонки"),
            phases,
        )
        assertTrue(week(plan, 2).any { it.type == "threshold" })
        assertTrue(week(plan, 3).all { it.phase.contains("разгрузка") })
        assertTrue(week(plan, 4).any { it.type == "threshold" })
    }

    @Test
    fun vo2FirstStartsWithVo2Block() {
        val p = Profile(
            userId = 1, trainingDays = 6, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            periodization = "VO2_FIRST", loadWeeksBeforeUnload = 4,
        )
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 4)
        assertEquals("Блок МПК №1", week(plan, 0).first().phase)
        assertEquals("Блок МПК №2", week(plan, 1).first().phase)
        assertTrue(week(plan, 0).any { it.type == "vo2" })
        assertEquals("Аэробный объём", week(plan, 2).first().phase)
        assertTrue(week(plan, 2).any { it.type == "tempo" })
    }

    @Test
    fun doubleThresholdUsesTwoDoubleDays() {
        val p = Profile(
            userId = 1, trainingDays = 5, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            periodization = "DOUBLE_THRESHOLD", loadWeeksBeforeUnload = 4, thresholdPaceSec = 240,
        )
        val w0 = week(PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1), 0)
        assertEquals("Втягивание в порог", w0.first().phase)
        val threshold = w0.filter { it.type == "threshold" }
        // Два двойных дня: 2 сессии в день × 2 дня = 4 пороговые тренировки (утро + вечер).
        assertEquals(4, threshold.size)
        val byDate = threshold.groupBy { it.date }
        assertEquals(2, byDate.size)
        assertTrue(byDate.values.all { it.size == 2 })
        assertEquals(2, threshold.count { it.title.contains("(утро)") })
        assertEquals(2, threshold.count { it.title.contains("(вечер)") })
        assertTrue(threshold.any { it.title.contains("№1") && it.reps == 4 && it.repSec == 360 })
        assertTrue(threshold.any { it.title.contains("№1") && it.reps == 5 && it.repSec == 120 })
        assertTrue(threshold.any { it.title.contains("№2") && it.reps == 3 && it.repSec == 480 })
        assertTrue(threshold.any { it.title.contains("№2") && it.reps == 6 && it.repSec == 120 })
        assertEquals(1, w0.count { it.type == "strength" })
    }

    @Test
    fun doubleThresholdWithoutExtraQualityDayStaysSingle() {
        val p = Profile(
            userId = 1, trainingDays = 3, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            periodization = "DOUBLE_THRESHOLD", loadWeeksBeforeUnload = 4,
        )
        val w0 = week(PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1), 0)
        assertEquals(1, w0.count { it.type == "threshold" })
        assertTrue(w0.filter { it.type == "threshold" }.none { it.title.contains("утро") })
    }

    @Test
    fun norwegianSinglesGivesThreeThresholdSessionsOnFiveDays() {
        val p = Profile(
            userId = 1, trainingDays = 5, longRunDay = 7, highIntensityDay = 2, strengthDay = 4,
            periodization = "NORWEGIAN_SINGLES", loadWeeksBeforeUnload = 4, thresholdPaceSec = 240,
            lthrRun = 170, hrMaxRun = 190,
        )
        val w0 = week(PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1), 0)
        val threshold = w0.filter { it.type == "threshold" }
        assertEquals(3, threshold.size)
        assertEquals(3, threshold.map { it.date }.distinct().size)
        assertTrue(threshold.any { it.title.contains("3×8") })
        assertTrue(threshold.any { it.title.contains("5×6") })
        assertTrue(threshold.any { it.title.contains("10×3") })
        // Во втором блоке («Порог: 3 сессии») основная сессия — 3×10 мин.
        val nextWeek = week(PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 2), 1)
        assertTrue(nextWeek.any { it.type == "threshold" && it.title.contains("3×10") })
        assertTrue(threshold.all { it.description.contains("Чуть ниже верхнего порога") })
        assertTrue(threshold.joinToString { it.target }, threshold.all { it.target == "Темп 4:05–4:15 /км" })
        assertTrue(threshold.all { it.description.contains("RPE 5/10") })
        assertTrue(threshold.all { it.description.contains("пульс ≤ 160") })
        assertTrue(threshold.all { it.zoneIndex == 4 })
        // Лёгкий день содержит короткую быструю сессию, длительная — лёгкий бег.
        assertTrue(w0.any { it.type == "easy" && it.title.contains("короткие ускорения") })
        val long = w0.first { it.type == "long" }
        assertTrue(long.title.contains("лёгкая"))
        assertTrue(long.target.contains("≤70 % макс."))
    }

    @Test
    fun norwegianSinglesGivesTwoQualitySessionsOnFourDays() {
        val p = Profile(
            userId = 1, trainingDays = 4, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            periodization = "NORWEGIAN_SINGLES", loadWeeksBeforeUnload = 4,
        )
        val w0 = week(PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1), 0)
        assertEquals(2, w0.count { it.type == "threshold" })
        assertEquals(1, w0.count { it.type == "long" })
        assertEquals(1, w0.count { it.type == "easy" })
    }

    @Test
    fun thresholdTargetSlowsAndRepsDropWithFeedback() {
        val p = Profile(
            userId = 1, trainingDays = 5, longRunDay = 7, highIntensityDay = 2, strengthDay = 4,
            periodization = "NORWEGIAN_SINGLES", loadWeeksBeforeUnload = 4, thresholdPaceSec = 240,
        )
        val fb = ExecutionFeedback(
            needsAdjustment = true, kind = "partial", intensitySlowdown = 0.035, repsDelta = -1,
            weekFactor = 0.95, note = "тест",
        )
        val threshold = week(PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1, feedback = fb), 0)
            .first { it.type == "threshold" }
        // 240 × 1.035 = 248.4 с/км → 4:13–4:23; повторов на 1 меньше (3×10 → 2×10).
        assertEquals("Темп 4:13–4:23 /км", threshold.target)
        assertEquals(2, threshold.reps)
    }

    @Test
    fun easyAndLongRunsUse70PercentMaxHrCap() {
        val p = Profile(
            userId = 1, trainingDays = 5, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            hrMaxRun = 200, lthrRun = 170, loadWeeksBeforeUnload = 4,
        )
        val w0 = week(PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1), 0)
        val easy = w0.first { it.type == "easy" }
        val long = w0.first { it.type == "long" }
        assertEquals("Пульс до 140 (≤70 % макс.)", easy.target)
        assertEquals("Пульс до 140 (≤70 % макс.)", long.target)
        assertTrue(easy.description.contains("70 %"))
        assertTrue(long.description.contains("70 %"))
    }

    @Test
    fun norwegianSinglesRecoveryWeekReplacesThresholdWithEasy() {
        val p = Profile(
            userId = 1, trainingDays = 5, longRunDay = 7, highIntensityDay = 2, strengthDay = 4,
            periodization = "NORWEGIAN_SINGLES", loadWeeksBeforeUnload = 3,
        )
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 4)
        val recovery = week(plan, 3)
        assertTrue(recovery.isNotEmpty())
        assertTrue(recovery.all { it.phase.contains("разгрузка") })
        assertTrue(recovery.none { it.type in setOf("threshold", "vo2", "strength") })
    }

    @Test
    fun polarizedNeedsFourRunDaysForSecondQuality() {
        fun qualityCount(days: Int): Int {
            val p = Profile(
                userId = 1, trainingDays = days, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
                periodization = "POLARIZED", loadWeeksBeforeUnload = 4,
            )
            return week(PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1), 0)
                .count { it.type in setOf("vo2", "threshold", "tempo", "sweetspot") }
        }
        assertEquals(2, qualityCount(4))
        assertEquals(1, qualityCount(3))
    }

    @Test
    fun taperAndRaceWeeksOverrideScheme() {
        val p = Profile(userId = 1, trainingDays = 6, longRunDay = 6, highIntensityDay = 2, strengthDay = 4, loadWeeksBeforeUnload = 4)
        val raceDate = today.plusDays(20) // воскресенье третьей недели плана
        val race = Race(userId = 1, sport = Sport.RUN, name = "Тест", date = raceDate, priority = RacePriority.A, distanceKm = 10.0)
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), listOf(race), today, weeks = 4)
        assertEquals("Специфика гонки", week(plan, 0).first().phase)
        assertEquals("Подводка", week(plan, 1).first().phase)
        assertEquals("Стартовая неделя", week(plan, 2).first().phase)
        assertEquals("МПК и скорость", week(plan, 3).first().phase)
        // Неделя подводки: без силовой и тяжёлых качественных сессий, только открытие/лёгкие/длинная.
        assertTrue(week(plan, 1).none { it.sport == Sport.STRENGTH })
        assertTrue(week(plan, 1).none { it.type in setOf("vo2", "threshold", "tempo", "sweetspot", "bike_vo2") })
        assertTrue(week(plan, 1).any { it.type == "opener" })
        // В день старта — только старт, накануне — открытие и ничего тяжёлого.
        val dayOfRace = plan.filter { it.date == raceDate }
        assertEquals(1, dayOfRace.size)
        assertEquals("race", dayOfRace[0].type)
        val dayBefore = plan.filter { it.date == raceDate.minusDays(1) }
        assertTrue(dayBefore.any { it.type == "opener" })
        assertFalse(dayBefore.any { it.type in setOf("vo2", "threshold", "long", "strength", "tempo") })
        // После старта (в той же пересборке) план возвращается к обычным блокам.
        assertTrue(week(plan, 3).any { it.type == "vo2" })
    }

    @Test
    fun raceDayStartsFromTodayWhenRaceToday() {
        val p = Profile(userId = 1, trainingDays = 4, longRunDay = 6, highIntensityDay = 2, strengthDay = 4)
        val race = Race(userId = 1, sport = Sport.RUN, name = "Сегодня", date = today, priority = RacePriority.B, distanceKm = 5.0)
        val plan = PlanEngine.generate(p, FatigueState(ctl = 60.0), listOf(race), today, weeks = 1)
        val raceDay = plan.filter { it.date == today }
        assertEquals(listOf("race"), raceDay.map { it.type })
        assertEquals("Стартовая неделя", raceDay[0].phase)
    }

    // ---------- адаптация по факту выполнения ----------

    @Test
    fun feedbackSlowsPaceReducesRepsAndFirstWeekLoad() {
        val p = Profile(
            userId = 1, trainingDays = 6, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            periodization = "VO2_FIRST", loadWeeksBeforeUnload = 4, thresholdPaceSec = 300,
        )
        val baseline = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1)
        val feedback = ExecutionFeedback(
            needsAdjustment = true,
            kind = "partial",
            lastTitle = "Интервалы VO2max",
            plannedReps = 5,
            completedReps = 3,
            completionRatio = 0.6,
            intensitySlowdown = 0.035,
            powerFactor = 0.965,
            repsDelta = -1,
            weekFactor = 0.95,
            note = "тест",
        )
        val adapted = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1, feedback = feedback)
        val baseVo2 = baseline.first { it.type == "vo2" }
        val adaptedVo2 = adapted.first { it.type == "vo2" }
        assertEquals(5, baseVo2.reps)
        assertEquals(4, adaptedVo2.reps)
        assertEquals(180, adaptedVo2.repSec)
        assertTrue(adaptedVo2.description.contains("4×3 мин"))
        assertNotEquals(baseVo2.target, adaptedVo2.target)
        // Темп замедлен: числа в таргете «Темп M:SS–M:SS /км» стали больше.
        fun paceSeconds(target: String): List<Int> {
            val re = Regex("(\\d+):(\\d{2})")
            return re.findAll(target).map { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }.toList()
        }
        val basePace = paceSeconds(baseVo2.target)
        val adaptedPace = paceSeconds(adaptedVo2.target)
        assertEquals(2, basePace.size)
        assertTrue(adaptedPace[0] > basePace[0])
        assertTrue(adaptedPace[1] > basePace[1])
        assertTrue(adapted.sumOf { it.load } < baseline.sumOf { it.load } * 0.99)
    }

    @Test
    fun feedbackPowerFactorSlowsBikePower() {
        val p = Profile(
            userId = 1, trainingDays = 6, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            bikeDaysMask = 1, ftpWatts = 250, loadWeeksBeforeUnload = 4,
        )
        val baseline = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1)
        val adapted = PlanEngine.generate(
            p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1,
            feedback = ExecutionFeedback(
                needsAdjustment = true, kind = "partial", intensitySlowdown = 0.035,
                powerFactor = 0.965, repsDelta = -1, weekFactor = 0.95, note = "тест",
            ),
        )
        val baseBike = baseline.first { it.sport == Sport.BIKE }
        val adaptedBike = adapted.first { it.sport == Sport.BIKE }
        assertEquals("sweetspot", baseBike.type)
        assertEquals(3, baseBike.reps)
        assertEquals(2, adaptedBike.reps)
        assertNotEquals(baseBike.target, adaptedBike.target)
        // 250 Вт * 0.88 = 220 / 0.92 = 230; с поправкой 0.965: 212–222 Вт.
        assertTrue("base: ${baseBike.target}", baseBike.target.contains("220–230 Вт"))
        assertTrue("adapted: ${adaptedBike.target}", adaptedBike.target.contains("212–222 Вт"))
    }

    @Test
    fun inactiveFeedbackDoesNotChangePlan() {
        val p = Profile(userId = 1, trainingDays = 5, longRunDay = 6, highIntensityDay = 2, strengthDay = 4)
        val a = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 2)
        val b = PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 2, feedback = ExecutionFeedback())
        assertEquals(a, b)
    }

    @Test
    fun highIntensityStaysOnItsDayWhenMondayIsNotARunDay() {
        // Беговые дни: вт, чт, сб. highIntensityDay = вторник (2), длительная — суббота (6).
        val mask = (1 shl 1) or (1 shl 3) or (1 shl 5)
        val p = Profile(
            userId = 1, runDaysMask = mask, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            periodization = "VOLUME_FIRST", loadWeeksBeforeUnload = 4,
        )
        val w0 = week(PlanEngine.generate(p, FatigueState(ctl = 60.0), emptyList(), today, weeks = 1), 0)
        val tuesday = today.plusDays(1)
        val thursday = today.plusDays(3)
        val quality = setOf("vo2", "threshold", "tempo", "sweetspot", "bike_vo2")
        val tueRuns = w0.filter { it.date == tuesday && it.sport == Sport.RUN }
        assertTrue("во вторник должна быть качественная беговая: $tueRuns", tueRuns.any { it.type in quality })
        val thuRuns = w0.filter { it.date == thursday && it.sport == Sport.RUN }
        assertTrue("в четверг должен быть лёгкий бег: $thuRuns", thuRuns.any { it.type == "easy" })
    }

    @Test
    fun raceWithDisabledTaperDoesNotCreateTaperWeeks() {
        val p = Profile(
            userId = 1, trainingDays = 5, longRunDay = 6, highIntensityDay = 2, strengthDay = 4,
            periodization = "VOLUME_FIRST", loadWeeksBeforeUnload = 4,
        )
        // Гонка через 10 дней: без отключения тейпера неделя 0 — «Подводка».
        val raceDate = today.plusDays(10)
        val enabled = Race(
            userId = 1, sport = Sport.RUN, name = "Полумарафон", date = raceDate,
            priority = RacePriority.A,
        )
        val withTaper = week(PlanEngine.generate(p, FatigueState(ctl = 60.0), listOf(enabled), today, weeks = 2), 0)
        assertTrue(withTaper.any { it.phase.contains("Подводка") })
        val disabled = enabled.copy(taperDisabled = true)
        val withoutPlan = PlanEngine.generate(p, FatigueState(ctl = 60.0), listOf(disabled), today, weeks = 2)
        val withoutTaper = week(withoutPlan, 0)
        assertFalse(withoutTaper.any { it.phase.contains("Подводка") || it.phase.contains("Стартовая") })
        // Сама тренировка-старт в календаре остаётся (в неделе, где стоит дата старта).
        assertTrue(withoutPlan.any { it.type == "race" && it.date == raceDate })
    }
}
