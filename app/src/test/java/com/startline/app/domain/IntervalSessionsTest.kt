package com.startline.app.domain

import com.startline.app.data.Activity
import com.startline.app.data.ActivityIntervals
import com.startline.app.data.Sport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class IntervalSessionsTest {

    private fun run(
        name: String,
        rpe: Int? = null,
        intervals: ActivityIntervals? = null,
        isRace: Boolean = false,
    ) = Activity(
        id = "i",
        userId = 1,
        sport = Sport.RUN,
        name = name,
        date = LocalDate.of(2026, 12, 20),
        startLocal = "2026-12-20T09:00:00",
        startEpoch = 0L,
        distanceM = 8000.0,
        movingSec = 2400,
        elapsedSec = 2400,
        load = 50.0,
        avgHr = 150,
        maxHr = null,
        avgSpeed = 3.3,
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

    private val interval = ActivityIntervals(
        reps = 5, repSec = 360, paceSec = 250.0, avgHr = 168,
        warmupSec = 600, cooldownSec = 600, restCount = 4, restSec = 480, structured = true,
    )

    @Test
    fun intervalNamesAreRecognizedSeparatelyFromSteadyRuns() {
        assertTrue(IntervalSessions.looksLikeIntervals(run("Интервалы МПК 7х3'")))
        assertTrue(IntervalSessions.looksLikeIntervals(run("4х2' активно (до ПАНО)")))
        assertTrue(IntervalSessions.looksLikeIntervals(run("Отрезки 5×1000")))
        assertFalse(IntervalSessions.looksLikeIntervals(run("Легко (74% макс, 64% резерва)")))
        assertFalse(IntervalSessions.looksLikeIntervals(run("Длит. горки легко")))
    }

    @Test
    fun fetchesStructuredAndHardRunsButNotRacesOrShortRuns() {
        assertTrue(IntervalSessions.shouldFetchIntervals(run("Интервалы 5х6'")))
        assertTrue(IntervalSessions.shouldFetchIntervals(run("Обычная пробежка", rpe = 8)))
        assertTrue(IntervalSessions.hasSessionMarker(run("4х2' активно (до ПАНО)")))
        assertFalse(IntervalSessions.shouldFetchIntervals(run("Интервалы 5х6'", isRace = true)))
        assertFalse(IntervalSessions.shouldFetchIntervals(run("Обычная пробежка", rpe = 5)))
    }

    @Test
    fun manuallyIncludedRunIsFetchedEvenWithoutMarkersOrHighRpe() {
        val ordinary = run("Обычная пробежка", rpe = 4)
        assertFalse(IntervalSessions.shouldFetchIntervals(ordinary))
        assertTrue(IntervalSessions.shouldFetchIntervals(ordinary.copy(includeInCalc = true)))
    }

    @Test
    fun unstructuredIntervalsAreNotThresholdLike() {
        assertFalse(
            IntervalSessions.isThresholdLike(
                run("Пороговая работа 5×6", rpe = 5, intervals = interval.copy(structured = false))
            )
        )
    }

    @Test
    fun rpeFiveToSevenMakesIntervalSessionThresholdLike() {
        assertTrue(IntervalSessions.isThresholdLike(run("Работа 5×6", rpe = 5, intervals = interval)))
        assertTrue(IntervalSessions.isThresholdLike(run("Работа 5×6", rpe = 7, intervals = interval)))
        // RPE 4 — ещё аэробно/умеренно, RPE 8 — уже выше порога.
        assertFalse(IntervalSessions.isThresholdLike(run("4х2' активно (до ПАНО)", rpe = 4, intervals = interval)))
        assertFalse(IntervalSessions.isThresholdLike(run("Работа 5×6", rpe = 8, intervals = interval)))
    }

    @Test
    fun hardMarkersExcludeEvenWithRpe7() {
        assertFalse(IntervalSessions.isThresholdLike(run("Интервалы МПК 7х3'", rpe = 7, intervals = interval)))
        assertFalse(IntervalSessions.isThresholdLike(run("Интервалы выше ПАНО 10х2'", rpe = 7, intervals = interval)))
    }

    @Test
    fun withoutRpeRequiresThresholdMarkerAndEnoughWork() {
        assertTrue(IntervalSessions.isThresholdLike(run("Пороговая работа", rpe = null, intervals = interval)))
        assertFalse(IntervalSessions.isThresholdLike(run("Интервалы 5х6'", rpe = null, intervals = interval)))
        assertFalse(
            IntervalSessions.isThresholdLike(
                run("Пороговая работа", rpe = 5, intervals = interval.copy(reps = 1))
            )
        )
        assertFalse(
            IntervalSessions.isThresholdLike(
                run("Пороговая работа", rpe = 5, intervals = interval.copy(repSec = 60))
            )
        )
    }
}
