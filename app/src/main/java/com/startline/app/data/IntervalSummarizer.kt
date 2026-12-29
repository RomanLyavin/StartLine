package com.startline.app.data

import kotlin.math.roundToInt

/**
 * Сворачивает список отрезков intervals.icu в сводку тренировки.
 *
 * Повторяющиеся рабочие отрезки отделяются от длинных краевых WORK-сегментов
 * (разминка/заминка), паузы RECOVERY суммируются. Тренировка считается явно
 * структурированной (`structured=true`), только если найдено ≥ 2 повторяющихся
 * рабочих отрезка и есть паузы или отсечённые разминка/заминка; иначе это
 * ровный бег (или одиночный отрезок), который при ручном включении учитывается
 * как гонка.
 */
object IntervalSummarizer {

    data class RawInterval(
        val type: String,
        val movingSec: Int,
        val avgSpeed: Double?,
        val avgHr: Int?,
        val label: String = "",
    )

    private data class WorkItem(val order: Int, val raw: RawInterval)

    fun summarize(raw: List<RawInterval>): ActivityIntervals {
        fun isRecovery(it: RawInterval) =
            it.type.equals("RECOVERY", ignoreCase = true) && it.movingSec >= 10

        val work = raw.withIndex()
            .filter { (_, it) ->
                it.type.equals("WORK", ignoreCase = true) &&
                    it.movingSec >= 45 &&
                    (it.avgSpeed ?: 0.0) > 0.0
            }
            .map { WorkItem(it.index, it.value) }
        if (work.isEmpty()) {
            // intervals.icu для ровного бега отдаёт один RECOVERY-сегмент на всю тренировку —
            // это не пауза и не интервалы, поэтому сводку считаем пустой.
            return ActivityIntervals(
                reps = 0, repSec = 0, paceSec = null, avgHr = null, label = "",
                restCount = 0, restSec = 0, structured = false,
            )
        }

        // RECOVERY до первого и после последнего WORK — разминка/заминка (так их отдаёт intervals.icu);
        // RECOVERY между рабочими отрезками — паузы.
        val firstWorkOrder = work.first().order
        val lastWorkOrder = work.last().order
        val warmupRecovery = raw.subList(0, firstWorkOrder).filter(::isRecovery)
        val cooldownRecovery = raw.drop(lastWorkOrder + 1).filter(::isRecovery)
        val betweenRecovery = raw.subList(firstWorkOrder, lastWorkOrder + 1).filter(::isRecovery)
        val restCount = betweenRecovery.size
        val restSec = betweenRecovery.sumOf { it.movingSec }

        val durations = work.map { it.raw.movingSec }.sorted()
        // Нижняя медиана: при чётном числе отрезков (например, 2 повтора + разминка + заминка)
        // не даёт длинным краевым отрезкам перетянуть выборку на себя.
        val median = durations[(durations.size - 1) / 2]
        val repeated = if (work.size >= 3) {
            work.filter { it.raw.movingSec >= median * 0.6 && it.raw.movingSec <= median * 1.6 }
                .ifEmpty { work }
        } else {
            work
        }

        val firstRep = repeated.first().order
        val lastRep = repeated.last().order
        val excludedBefore = work.filter { it.order < firstRep }
        val excludedAfter = work.filter { it.order > lastRep }
        val warmupSec = warmupRecovery.sumOf { it.movingSec } + excludedBefore.sumOf { it.raw.movingSec }
        val cooldownSec = cooldownRecovery.sumOf { it.movingSec } + excludedAfter.sumOf { it.raw.movingSec }
        val structured = repeated.size >= 2 && (restCount > 0 || warmupSec > 0 || cooldownSec > 0)

        val totalSec = repeated.sumOf { it.raw.movingSec }
        // Одиночный WORK-отрезок (например, intervals.icu отдал один сегмент на весь ровный бег) —
        // это не интервальная тренировка: сводку повторов не заполняем.
        if (totalSec <= 0 || repeated.size < 2) {
            return ActivityIntervals(
                0, 0, null, null, "",
                warmupSec, cooldownSec, restCount, restSec, structured = false,
            )
        }

        val weightedSpeed = repeated.sumOf { (it.raw.avgSpeed ?: 0.0) * it.raw.movingSec } / totalSec
        val paceSec = if (weightedSpeed > 0.0) 1000.0 / weightedSpeed else null
        val hr = repeated.mapNotNull { item ->
            item.raw.avgHr?.takeIf { it > 0 }?.let { it to item.raw.movingSec }
        }
        val avgHr = if (hr.isNotEmpty()) {
            (hr.sumOf { it.first * it.second.toDouble() } / hr.sumOf { it.second }).roundToInt()
        } else {
            null
        }
        return ActivityIntervals(
            reps = repeated.size,
            repSec = (totalSec.toDouble() / repeated.size).roundToInt(),
            paceSec = paceSec,
            avgHr = avgHr,
            label = repeated.firstOrNull { it.raw.label.isNotBlank() }?.raw?.label.orEmpty(),
            warmupSec = warmupSec,
            cooldownSec = cooldownSec,
            restCount = restCount,
            restSec = restSec,
            structured = structured,
        )
    }
}
