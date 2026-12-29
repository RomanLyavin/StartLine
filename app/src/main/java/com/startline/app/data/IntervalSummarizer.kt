package com.startline.app.data

import kotlin.math.roundToInt

/**
 * Сворачивает список отрезков intervals.icu в компактную сводку рабочих повторов.
 * Разминка/заминка, если auto-детект пометил их как WORK, отсекаются по медианной
 * длительности повторов: длинные краевые отрезки не должны портить средний темп.
 */
object IntervalSummarizer {

    data class RawInterval(
        val type: String,
        val movingSec: Int,
        val avgSpeed: Double?,
        val avgHr: Int?,
        val label: String = "",
    )

    fun summarize(raw: List<RawInterval>): ActivityIntervals {
        val work = raw.filter {
            it.type.equals("WORK", ignoreCase = true) &&
                it.movingSec >= 45 &&
                (it.avgSpeed ?: 0.0) > 0.0
        }
        if (work.isEmpty()) return ActivityIntervals(0, 0, null, null, "")

        val durations = work.map { it.movingSec }.sorted()
        // Нижняя медиана: при чётном числе отрезков (например, 2 повтора + разминка + заминка)
        // не даёт длинным краевым отрезкам перетянуть выборку на себя.
        val median = durations[(durations.size - 1) / 2]
        val reps = if (work.size >= 3) {
            work.filter { it.movingSec >= median * 0.6 && it.movingSec <= median * 1.6 }.ifEmpty { work }
        } else {
            work
        }
        val totalSec = reps.sumOf { it.movingSec }
        if (totalSec <= 0) return ActivityIntervals(0, 0, null, null, "")

        val weightedSpeed = reps.sumOf { (it.avgSpeed ?: 0.0) * it.movingSec } / totalSec
        val paceSec = if (weightedSpeed > 0.0) 1000.0 / weightedSpeed else null
        val hr = reps.mapNotNull { r -> r.avgHr?.takeIf { it > 0 }?.let { it to r.movingSec } }
        val avgHr = if (hr.isNotEmpty()) {
            (hr.sumOf { it.first * it.second.toDouble() } / hr.sumOf { it.second }).roundToInt()
        } else {
            null
        }
        return ActivityIntervals(
            reps = reps.size,
            repSec = (totalSec.toDouble() / reps.size).roundToInt(),
            paceSec = paceSec,
            avgHr = avgHr,
            label = reps.firstOrNull { it.label.isNotBlank() }?.label.orEmpty(),
        )
    }
}
