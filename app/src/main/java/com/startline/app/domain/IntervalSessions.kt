package com.startline.app.domain

import com.startline.app.data.Activity
import com.startline.app.data.Sport

/**
 * Отбор беговых тренировок, для которых стоит загрузить отрезки из intervals.icu,
 * и проверка, что сессия похожа на пороговую (а не на МПК/спринт/лёгкий бег).
 */
object IntervalSessions {

    private val fetchMarkers = listOf(
        "интервал", "пано", "порог", "мпк", "vo2", "threshold", "interval",
        "темп", "активно", "отрезк", "ускорен", "фартлек", "fartlek", "повтор",
    )
    private val repPattern = Regex("""\d+\s*[xх×]\s*\d""")
    private val intervalOnlyMarkers = listOf(
        "интервал", "мпк", "vo2", "отрезк", "повтор", "фартлек", "fartlek", "ускорен",
    )
    private val hardMarkers = listOf(
        "мпк", "vo2", "максимальн", "выше пано", "выше  пано", "выше порога", "спринт", "быстр",
    )
    private val thresholdMarkers = listOf(
        "пано", "порог", "threshold", "темп", "активно", "крейсер", "cruise", "lt2", "анаэроб",
    )

    /**
     * Название явно описывает интервальную работу (интервалы/МПК/отрезки/повторы/…).
     * Если intervals.icu не отдал рабочих отрезков, такую тренировку нельзя считать
     * ровным бегом: при ручном включении она не должна подменять гонку общим темпом.
     */
    fun looksLikeIntervals(a: Activity): Boolean {
        val n = a.name.lowercase()
        return intervalOnlyMarkers.any { n.contains(it) } || repPattern.containsMatchIn(n)
    }

    /** В названии есть признак интервальной/пороговой работы (приоритет при загрузке отрезков). */
    fun hasSessionMarker(a: Activity): Boolean {
        val n = a.name.lowercase()
        return fetchMarkers.any { n.contains(it) } || repPattern.containsMatchIn(n)
    }

    /** Кандидат на загрузку отрезков: структурированная беговая тренировка, не гонка. */
    fun shouldFetchIntervals(a: Activity): Boolean {
        if (a.sport != Sport.RUN || a.isRace) return false
        if (a.movingSec < 600 || a.distanceM < 1500) return false
        return hasSessionMarker(a) || a.includeInCalc || (a.rpe ?: 0) >= 7
    }

    /**
     * Пороговая (или близкая к порогу) сессия по названию, RPE и сводке отрезков.
     * Если RPE задан, доверяем ему: пороговая работа — это RPE 5–7; RPE 4 и ниже —
     * ещё аэробная/умеренная работа, RPE 8+ — уже МПК/гонка. Без RPE нужен явный маркер
     * («порог», «ПАНО», threshold, LT2 и т. п.).
     */
    fun isThresholdLike(a: Activity): Boolean {
        val intervals = a.intervals ?: return false
        if (!intervals.structured) return false
        if (intervals.reps < 2 || intervals.repSec < 120 || intervals.paceSec == null) return false
        val n = a.name.lowercase()
        if (hardMarkers.any { n.contains(it) }) return false
        val rpe = a.rpe
        return if (rpe != null) {
            rpe in 5..7
        } else {
            thresholdMarkers.any { n.contains(it) }
        }
    }
}
