package com.startline.app.domain

import com.startline.app.data.Activity
import com.startline.app.data.Sport
import com.startline.app.data.Workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Адаптация плана по факту выполнения качественных тренировок. */
class ExecutionAnalyzerTest {

    private val today = LocalDate.of(2026, 12, 10)

    private fun quality(
        date: LocalDate = today.minusDays(1),
        type: String = "threshold",
        sport: Sport = Sport.RUN,
        reps: Int = 6,
        durationMin: Int = 55,
        load: Double = 60.0,
        title: String = "Пороговая работа",
    ) = Workout(
        id = 1, userId = 1, sport = sport, date = date, type = type, title = title,
        description = "", durationMin = durationMin, target = "Темп 4:00–4:10 /км", load = load,
        phase = "Пороговый блок", reps = reps, repSec = 180, restSec = 120, zoneIndex = 4,
    )

    private fun activity(
        date: LocalDate = today.minusDays(1),
        sport: Sport = Sport.RUN,
        movingMin: Int = 38,
        load: Double = 42.0,
        id: String = "a1",
    ) = Activity(
        id = id, userId = 1, sport = sport, name = "Тренировка", date = date,
        startLocal = "", startEpoch = date.toEpochDay() * 86_400_000L, distanceM = 8000.0,
        movingSec = movingMin * 60, elapsedSec = movingMin * 60 + 120, load = load,
        avgHr = 165, maxHr = 175, avgSpeed = 3.5, elevationM = 20.0, calories = 500,
        avgPower = null, normPower = null, ctl = 60.0, atl = 65.0,
    )

    @Test
    fun partialExecutionIsDetectedAndSoftensNextQuality() {
        val workout = quality()
        val match = ExecutionAnalyzer.latestQualityMatch(listOf(workout), listOf(activity()), today)
        assertNotNull(match)
        val fb = ExecutionAnalyzer.evaluateDone(match!!.workout, match.activity)
        assertTrue(fb.needsAdjustment)
        assertEquals("partial", fb.kind)
        assertEquals(6, fb.plannedReps)
        assertEquals(4, fb.completedReps)
        assertEquals(0.035, fb.intensitySlowdown, 0.0001)
        assertEquals(0.965, fb.powerFactor, 0.0001)
        assertEquals(-1, fb.repsDelta)
        assertEquals(0.95, fb.weekFactor, 0.0001)
        assertTrue(fb.note.contains("4 из 6 повторов"))
        assertTrue(fb.note.contains("Пороговая работа"))
        assertTrue(fb.note.contains("3–4%"))
    }

    @Test
    fun fullExecutionClearsAdjustment() {
        val fb = ExecutionAnalyzer.evaluateDone(
            quality(),
            activity(movingMin = 55, load = 60.0),
        )
        assertFalse(fb.needsAdjustment)
        assertEquals("", fb.note)
        assertEquals(0.0, fb.intensitySlowdown, 0.0001)
        assertEquals(1.0, fb.powerFactor, 0.0001)
    }

    @Test
    fun eightySevenPercentIsStillFullAndNotPartialFromRounding() {
        // 5 повторов, выполнено 87 % объёма — округление не должно давать «4 из 5» = 80 %.
        val fb = ExecutionAnalyzer.evaluateDone(
            quality(reps = 5, durationMin = 55, load = 60.0),
            activity(movingMin = 48, load = 52.0),
        )
        assertFalse(fb.needsAdjustment)
        assertTrue(fb.completionRatio >= 0.85)
    }

    @Test
    fun partialWithoutRepsUsesVolumeShare() {
        val fb = ExecutionAnalyzer.evaluateDone(
            quality(reps = 0, durationMin = 60, load = 60.0, type = "bike_vo2", sport = Sport.BIKE),
            activity(movingMin = 30, load = 30.0, sport = Sport.BIKE),
        )
        assertTrue(fb.needsAdjustment)
        assertEquals("partial", fb.kind)
        assertEquals(0, fb.plannedReps)
        assertEquals(0, fb.repsDelta)
        assertTrue(fb.note.contains("50% объёма"))
    }

    @Test
    fun missedQualityIsDetectedAndLowersNextWeekLoad() {
        val planned = quality(date = today.minusDays(2), title = "Интервалы VO2max", type = "vo2", reps = 5, load = 62.0)
        val older = quality(date = today.minusDays(5), title = "Пороговая", reps = 3, load = 60.0)
        val acts = listOf(activity(date = today.minusDays(5), movingMin = 55, load = 60.0, id = "old"))
        val missed = ExecutionAnalyzer.latestMissed(listOf(planned, older), acts, today)
        assertNotNull(missed)
        assertEquals("Интервалы VO2max", missed!!.title)
        val fb = ExecutionAnalyzer.evaluateMissed(missed)
        assertTrue(fb.needsAdjustment)
        assertEquals("missed", fb.kind)
        assertEquals(5, fb.plannedReps)
        assertEquals(0, fb.completedReps)
        assertEquals(0.02, fb.intensitySlowdown, 0.0001)
        assertEquals(0.98, fb.powerFactor, 0.0001)
        assertEquals(-1, fb.repsDelta)
        assertEquals(0.92, fb.weekFactor, 0.0001)
        assertTrue(fb.note.contains("Пропущена качественная тренировка"))
        assertTrue(fb.note.contains("−8%"))
    }

    @Test
    fun latestQualityMatchNeedsSameSportAndQualityType() {
        val bikePlan = quality(type = "sweetspot", sport = Sport.BIKE, reps = 3, durationMin = 62, load = 64.0)
        // Беговая активность в тот же день не закрывает вело-качественную.
        val runAct = activity(sport = Sport.RUN)
        assertNull(ExecutionAnalyzer.latestQualityMatch(listOf(bikePlan), listOf(runAct), today))
        val bikeAct = activity(sport = Sport.BIKE, id = "bike")
        val match = ExecutionAnalyzer.latestQualityMatch(listOf(bikePlan), listOf(runAct, bikeAct), today)
        assertNotNull(match)
        assertEquals("bike", match!!.activity.id)
        assertEquals("sweetspot", match.workout.type)
        // Лёгкая тренировка и старые активности в качественные не попадают.
        val easy = quality(type = "easy", date = today)
        assertNull(ExecutionAnalyzer.latestQualityMatch(listOf(easy), listOf(activity(date = today, id = "run")), today))
        val old = quality(date = today.minusDays(20), type = "threshold")
        assertNull(ExecutionAnalyzer.latestQualityMatch(listOf(old), listOf(activity(date = today.minusDays(20))), today))
    }

    @Test
    fun qualityMatchIsNewerThanOlderCompletedSession() {
        val doneEarlier = quality(date = today.minusDays(4), title = "Старая пороговая")
        val missedLater = quality(date = today.minusDays(1), title = "Пропущенная", type = "vo2")
        val acts = listOf(activity(date = today.minusDays(4), movingMin = 55, load = 60.0, id = "done"))
        val match = ExecutionAnalyzer.latestQualityMatch(listOf(doneEarlier, missedLater), acts, today)
        val missed = ExecutionAnalyzer.latestMissed(listOf(doneEarlier, missedLater), acts, today)
        assertNotNull(match)
        assertNotNull(missed)
        assertTrue(missed!!.date.isAfter(match!!.workout.date))
    }

    @Test
    fun handledMissedWorkoutsAreSkipped() {
        val newer = quality(date = today.minusDays(2), title = "Новая").copy(id = 10)
        val older = quality(date = today.minusDays(5), title = "Старая").copy(id = 11)
        val missed = ExecutionAnalyzer.latestMissed(listOf(newer, older), emptyList(), today, setOf(10L))
        assertNotNull(missed)
        assertEquals(11L, missed!!.id)
        assertNull(
            ExecutionAnalyzer.latestMissed(listOf(newer, older), emptyList(), today, setOf(10L, 11L))
        )
    }

    @Test
    fun feedbackJsonRoundTrip() {
        val fb = ExecutionFeedback(
            needsAdjustment = true, kind = "partial", lastTitle = "Интервалы «тест»",
            plannedReps = 5, completedReps = 3, completionRatio = 0.6,
            intensitySlowdown = 0.035, powerFactor = 0.965, repsDelta = -1,
            weekFactor = 0.95, note = "Тренировка не выполнена полностью",
        )
        assertEquals(fb, ExecutionFeedback.fromJson(fb.toJson()))
        val inactive = ExecutionFeedback()
        assertEquals(inactive, ExecutionFeedback.fromJson(inactive.toJson()))
        assertNull(ExecutionFeedback.fromJson(null))
        assertNull(ExecutionFeedback.fromJson("not json"))
    }
}
