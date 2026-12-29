package com.startline.app.domain

import com.startline.app.data.Sport
import com.startline.app.data.Workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WorkoutDetailsTest {

    private fun workout(
        type: String = "threshold",
        description: String,
        durationMin: Int = 55,
        reps: Int = 0,
        repSec: Int = 0,
        restSec: Int = 0,
        zoneIndex: Int = 4,
        target: String = "Темп 4:05–4:15 /км",
    ) = Workout(
        id = 1,
        userId = 1,
        sport = Sport.RUN,
        date = LocalDate.of(2026, 12, 30),
        type = type,
        title = "Пороговая работа",
        description = description,
        durationMin = durationMin,
        target = target,
        load = 80.0,
        phase = "Пороговый блок",
        reps = reps,
        repSec = repSec,
        restSec = restSec,
        zoneIndex = zoneIndex,
    )

    @Test
    fun intervalWorkoutBuildsThreeBlocksWithRest() {
        val w = workout(
            description = "Разминка: 15 мин легко (Z1–Z2).\n" +
                "Основная часть: 3×10 мин в Z4 чуть ниже ПАНО, Темп 4:05–4:15 /км. " +
                "Отдых между отрезками: 2 мин — трусцой/очень легко (Z1).\n" +
                "Заминка: 10 мин — очень легко (Z1), растяжка.",
            reps = 3,
            repSec = 600,
            restSec = 120,
        )
        val scheme = WorkoutDetails.build(w)
        assertEquals(listOf("Разминка", "Основная часть", "Заминка"), scheme.blocks.map { it.title })
        assertEquals("15 мин", scheme.blocks[0].duration)
        assertEquals("3 × 10 мин", scheme.blocks[1].duration)
        assertEquals("10 мин", scheme.blocks[2].duration)
        assertTrue(scheme.blocks[1].detail.contains("Темп 4:05–4:15 /км"))
        assertTrue(scheme.blocks[1].detail.contains("2 мин"))
        assertTrue(scheme.blocks[1].detail.contains("трусцой"))
        assertEquals("3 × 10 мин", scheme.intervalText)
        assertEquals("2 мин", scheme.restText)
        assertEquals("Z4", scheme.zoneText)
    }

    @Test
    fun oldFormatDescriptionIsParsedForWarmupAndCooldown() {
        val w = workout(
            description = "Разминка 15 мин, 3×10 мин в Z4 чуть ниже ПАНО, отдых 2 мин, заминка 10 мин.",
            reps = 3,
            repSec = 600,
            restSec = 120,
        )
        val scheme = WorkoutDetails.build(w)
        assertEquals("15 мин", scheme.blocks[0].duration)
        assertEquals("10 мин", scheme.blocks[2].duration)
    }

    @Test
    fun steadyWorkoutUsesDefaultsAndDuration() {
        val w = workout(
            type = "easy",
            description = "Основная часть: очень легко, пульс до 133.",
            durationMin = 45,
            zoneIndex = 2,
            target = "Пульс до 133 (≤70 % макс.)",
        )
        val scheme = WorkoutDetails.build(w)
        assertEquals("5 мин", scheme.blocks[0].duration)
        assertEquals("45 мин", scheme.blocks[1].duration)
        assertEquals("5 мин", scheme.blocks[2].duration)
        assertTrue(scheme.blocks[1].detail.contains("≤70 % макс."))
        assertNull(scheme.intervalText)
        assertNull(scheme.restText)
        assertEquals("Z2", scheme.zoneText)
    }

    @Test
    fun strengthWarmupDefaultsToTenMinutes() {
        val w = workout(
            type = "strength",
            description = "Тяжёлая силовая: 3–4×5–6.",
            durationMin = 40,
            zoneIndex = 0,
            target = "3–4×5–6 · 80–85 % 1ПМ",
        )
        val scheme = WorkoutDetails.build(w)
        assertEquals("10 мин", scheme.blocks[0].duration)
        assertTrue(scheme.blocks[1].detail.contains("силовая"))
        assertNull(scheme.zoneText)
    }
}
