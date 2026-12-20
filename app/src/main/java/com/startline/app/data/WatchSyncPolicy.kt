package com.startline.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Политика окна загрузки для сервисов часов: первая синхронизация — 120 дней,
 * повторные — с перекрытием 3 дня (чтобы не пропустить запоздавшие записи).
 */
object WatchSyncPolicy {
    const val INITIAL_DAYS = 120L
    const val OVERLAP_DAYS = 3L

    fun oldest(lastSyncAt: Long, today: LocalDate): LocalDate {
        val floor = today.minusDays(INITIAL_DAYS)
        if (lastSyncAt <= 0L) return floor
        val lastDate = Instant.ofEpochMilli(lastSyncAt).atZone(ZoneId.systemDefault()).toLocalDate()
            .coerceAtMost(today)
        return maxOf(floor, lastDate.minusDays(OVERLAP_DAYS))
    }
}
