package com.startline.app.domain

import com.startline.app.data.Profile
import com.startline.app.data.Race
import com.startline.app.data.RacePriority
import com.startline.app.data.Sport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Схемы периодизации, волна разгрузок и приоритет старта/подводки. */
class PeriodizationTest {

    private val monday = LocalDate.of(2026, 11, 23)

    private fun profile(loadWeeks: Int = 3, periodization: String = "VOLUME_FIRST") = Profile(
        userId = 1,
        loadWeeksBeforeUnload = loadWeeks,
        periodization = periodization,
    )

    private val volumeFirst = PeriodizationScheme.VOLUME_FIRST

    @Test
    fun fourSchemesAreAvailableWithDistinctBlocks() {
        assertEquals(4, PeriodizationScheme.entries.size)
        assertEquals(4, PeriodizationScheme.entries.map { it.key }.toSet().size)
        for (scheme in PeriodizationScheme.entries) {
            assertTrue(scheme.label.isNotBlank())
            assertTrue(scheme.description.isNotBlank())
            assertTrue(scheme.recommendedFor.isNotBlank())
            assertTrue(scheme.blocks.isNotEmpty())
            assertTrue(scheme.cycleWeeks >= 4)
            assertTrue(scheme.sequenceLine.contains("→"))
        }
        assertEquals("Аэробный объём", volumeFirst.blocks.first().title)
        assertEquals("Специфика гонки", volumeFirst.blocks.last().title)
        assertEquals("Блок МПК №1", PeriodizationScheme.VO2_FIRST.blocks.first().title)
        assertEquals(1, PeriodizationScheme.VO2_FIRST.blocks.first().weeks)
        // Поляризованная: база → объём → МПК → специфика; двойной порог: 4 блока.
        assertEquals(4, PeriodizationScheme.POLARIZED.blocks.size)
        assertEquals(4, PeriodizationScheme.DOUBLE_THRESHOLD.blocks.size)
        assertEquals(TrainingFocus.THRESHOLD_VO2, PeriodizationScheme.DOUBLE_THRESHOLD.blocks.last().focus)
        assertEquals(PeriodizationScheme.VOLUME_FIRST, PeriodizationScheme.fromKey("unknown"))
        assertEquals(PeriodizationScheme.DOUBLE_THRESHOLD, PeriodizationScheme.fromKey("DOUBLE_THRESHOLD"))
    }

    @Test
    fun recoveryEveryNPlusOneWeeks() {
        val p = profile(loadWeeks = 2)
        val results = (0..5).map { w ->
            PeriodizationPlanner.weekBlock(
                scheme = volumeFirst,
                profile = p,
                weekStart = monday.plusWeeks(w.toLong()),
                planMonday = monday,
                weekIndexInPlan = w,
                anchorMonday = monday,
                targetRace = null,
            )
        }
        val recovery = results.map { it.isRecovery }
        assertEquals(listOf(false, false, true, false, false, true), recovery)
        val rec = results[2]
        assertEquals(TrainingFocus.RECOVERY, rec.focus)
        // Неделя 2 цикла — «Пороговый блок»; в разгрузку фокус блока сохраняется как baseFocus.
        assertEquals(TrainingFocus.THRESHOLD, rec.baseFocus)
        assertTrue(rec.title.contains("разгрузка", ignoreCase = true))
        assertEquals(0.72, rec.loadFactor, 0.0001)
        assertTrue(rec.title.startsWith("Пороговый блок"))
    }

    @Test
    fun progressionRaisesLoadFactorInNextCycle() {
        val p = profile(loadWeeks = 4)
        fun block(week: Int) = PeriodizationPlanner.weekBlock(
            scheme = volumeFirst,
            profile = p,
            weekStart = monday.plusWeeks(week.toLong()),
            planMonday = monday,
            weekIndexInPlan = week % 4,
            anchorMonday = monday,
            targetRace = null,
        )
        val first = block(0)
        val second = block(5) // следующий 5-недельный цикл, тот же блок, нагрузочная неделя
        assertFalse(first.isRecovery)
        assertFalse(second.isRecovery)
        assertEquals("Аэробный объём", first.title)
        assertEquals("Аэробный объём", second.title)
        assertTrue(second.loadFactor > first.loadFactor)
    }

    @Test
    fun raceWeeksOverrideScheme() {
        val p = profile(loadWeeks = 3)
        val race = Race(
            userId = 1, sport = Sport.RUN, name = "Марафон", date = monday.plusDays(20),
            priority = RacePriority.A, distanceKm = 42.2,
        )
        fun block(week: Int) = PeriodizationPlanner.weekBlock(
            scheme = volumeFirst,
            profile = p,
            weekStart = monday.plusWeeks(week.toLong()),
            planMonday = monday,
            weekIndexInPlan = week,
            anchorMonday = monday,
            targetRace = race,
        )
        val spec = block(0)
        assertEquals("Специфика гонки", spec.title)
        assertEquals(TrainingFocus.RACE_SPECIFIC, spec.focus)
        val taper = block(1)
        assertEquals("Подводка", taper.title)
        assertEquals(TrainingFocus.TAPER, taper.focus)
        assertEquals(0.62, taper.loadFactor, 0.0001)
        val raceWeek = block(2)
        assertEquals("Стартовая неделя", raceWeek.title)
        assertEquals(TrainingFocus.RACE, raceWeek.focus)
        assertEquals(0.45, raceWeek.loadFactor, 0.0001)
        // После старта блоки схемы продолжаются как обычно (с учётом разгрузки при необходимости).
        val after = block(3)
        assertFalse(after.title.contains("Старт"))
        assertFalse(after.title.contains("Подводк"))
    }

    @Test
    fun anchorMondayNormalizesToMondayOfAnchorWeek() {
        val p = Profile(userId = 1, waveAnchorEpochDay = monday.plusDays(3).toEpochDay())
        assertEquals(monday, PeriodizationPlanner.anchorMonday(p, monday.plusWeeks(2)))
        val fresh = Profile(userId = 1, waveAnchorEpochDay = 0L)
        assertEquals(monday, PeriodizationPlanner.anchorMonday(fresh, monday.plusDays(2)))
    }
}
