package com.startline.app.domain

import com.startline.app.data.Activity
import com.startline.app.data.Workout
import java.time.temporal.ChronoUnit

/**
 * Сопоставляет плановые тренировки с фактическими активностями (план ↔ факт):
 * тот же вид спорта, дата ±1 день, длительность в пределах 40–200 % от плановой.
 * Каждая активность засчитывается не более чем одной тренировке.
 */
object PlanMatcher {
    private const val MIN_DURATION_RATIO = 0.4
    private const val MAX_DURATION_RATIO = 2.0
    private const val DAY_WINDOW = 1L

    fun match(workouts: List<Workout>, activities: List<Activity>): Map<Long, Activity> {
        if (workouts.isEmpty() || activities.isEmpty()) return emptyMap()
        val usedActivityIds = HashSet<String>()
        val result = LinkedHashMap<Long, Activity>()
        for (w in workouts.sortedBy { it.date }) {
            val plannedMinutes = w.durationMin.coerceAtLeast(1).toDouble()
            var bestActivity: Activity? = null
            var bestScore = Double.MAX_VALUE
            for (a in activities) {
                if (a.id in usedActivityIds || a.sport != w.sport) continue
                val dayDiff = kotlin.math.abs(ChronoUnit.DAYS.between(w.date, a.date).toDouble())
                if (dayDiff > DAY_WINDOW) continue
                val minutes = a.movingSec / 60.0
                if (minutes <= 0.0) continue
                val ratio = minutes / plannedMinutes
                if (ratio < MIN_DURATION_RATIO || ratio > MAX_DURATION_RATIO) continue
                val score = dayDiff * 1000.0 + kotlin.math.abs(minutes - plannedMinutes) / plannedMinutes
                if (score < bestScore) {
                    bestScore = score
                    bestActivity = a
                }
            }
            if (bestActivity != null) {
                usedActivityIds.add(bestActivity.id)
                result[w.id] = bestActivity
            }
        }
        return result
    }
}
