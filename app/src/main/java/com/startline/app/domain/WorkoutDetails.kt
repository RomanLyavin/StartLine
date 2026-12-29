package com.startline.app.domain

import com.startline.app.data.Profile
import com.startline.app.data.Workout

/** Один блок подробной схемы плановой тренировки (разминка / основная часть / заминка). */
data class WorkoutBlock(
    val title: String,
    val duration: String,
    val detail: String,
)

data class WorkoutScheme(
    val blocks: List<WorkoutBlock>,
    val intervalText: String?,
    val restText: String?,
    val zoneText: String?,
)

/**
 * Собирает подробную схему плановой тренировки из её структуры (повторы, отрезок, отдых,
 * целевая зона) и текста описания. Работает и для старых сохранённых тренировок: длительности
 * разминки/заминки извлекаются из описания, а при отсутствии берутся разумные значения по типу.
 */
object WorkoutDetails {

    private val warmupRegex = Regex("""Разминка\s*:?\s*(\d+)\s*мин""", RegexOption.IGNORE_CASE)
    private val cooldownRegex = Regex("""Заминка\s*:?\s*(\d+)\s*мин""", RegexOption.IGNORE_CASE)

    fun build(workout: Workout, profile: Profile? = null): WorkoutScheme {
        val warmupMin = warmupRegex.find(workout.description)?.groupValues?.get(1)?.toIntOrNull()
            ?: defaultWarmupMin(workout)
        val cooldownMin = cooldownRegex.find(workout.description)?.groupValues?.get(1)?.toIntOrNull()
            ?: defaultCooldownMin(workout)
        val zone = if (workout.zoneIndex in 1..5) "Z${workout.zoneIndex}" else null

        val blocks = if (workout.reps > 0 && workout.repSec > 0) {
            val rest = if (workout.restSec > 0) {
                "${durationLabel(workout.restSec)} — трусцой или очень легко (Z1)"
            } else {
                "без паузы"
            }
            listOf(
                WorkoutBlock(
                    title = "Разминка",
                    duration = "$warmupMin мин",
                    detail = "Легко (Z1–Z2), постепенно поднять пульс и дыхание; в конце 2–3 коротких ускорения.",
                ),
                WorkoutBlock(
                    title = "Основная часть",
                    duration = "${workout.reps} × ${durationLabel(workout.repSec)}",
                    detail = "${workout.target}. Отдых между отрезками: $rest. Держите ровный темп и контролируйте усилие по RPE и пульсу.",
                ),
                WorkoutBlock(
                    title = "Заминка",
                    duration = "$cooldownMin мин",
                    detail = "Очень легко (Z1), восстановить дыхание и пульс; спокойная растяжка.",
                ),
            )
        } else {
            val mainDetail = buildString {
                append(workout.target)
                when (workout.type) {
                    "strength" -> append(". Тяжёлая силовая: техника важнее отказа; отдых 2–3 мин между подходами.")
                    "race" -> append(". Разложите силы по дистанции, питание и темп — по плану старта.")
                    "opener" -> append(". Короткие ускорения в темпе старта, без накопления усталости.")
                    "easy", "long", "recovery", "endurance" ->
                        append(". Ровное усилие, дыхание под контролем; при превышении пульсового потолка замедлитесь.")
                    else -> append(". Ровная работа в целевой зоне, без ускорений в конце.")
                }
            }
            listOf(
                WorkoutBlock(
                    title = "Разминка",
                    duration = "$warmupMin мин",
                    detail = "Очень легко (Z1), суставная разминка и постепенное включение в работу.",
                ),
                WorkoutBlock(
                    title = "Основная часть",
                    duration = "${workout.durationMin} мин",
                    detail = mainDetail,
                ),
                WorkoutBlock(
                    title = "Заминка",
                    duration = "$cooldownMin мин",
                    detail = "Очень легко (Z1), восстановительное дыхание и растяжка.",
                ),
            )
        }

        return WorkoutScheme(
            blocks = blocks,
            intervalText = if (workout.reps > 0 && workout.repSec > 0) {
                "${workout.reps} × ${durationLabel(workout.repSec)}"
            } else {
                null
            },
            restText = if (workout.restSec > 0) durationLabel(workout.restSec) else null,
            zoneText = zone,
        )
    }

    fun durationLabel(sec: Int): String = when {
        sec <= 0 -> "—"
        sec % 60 == 0 -> "${sec / 60} мин"
        sec >= 60 -> "${sec / 60} мин ${sec % 60} сек"
        else -> "$sec сек"
    }

    private fun defaultWarmupMin(w: Workout): Int = when {
        w.type == "strength" -> 10
        w.type == "race" || w.type == "opener" -> 15
        w.reps > 0 -> 15
        else -> 5
    }

    private fun defaultCooldownMin(w: Workout): Int = when {
        w.type == "strength" -> 5
        w.reps > 0 -> 10
        else -> 5
    }
}
