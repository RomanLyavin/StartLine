package com.startline.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class WatchSyncPolicyTest {

    private val today = LocalDate.of(2026, 12, 17)

    @Test
    fun firstSyncLoads120Days() {
        assertEquals(today.minusDays(120), WatchSyncPolicy.oldest(0L, today))
    }

    @Test
    fun repeatSyncUsesOverlapWindow() {
        val lastSync = today.minusDays(5).atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(today.minusDays(8), WatchSyncPolicy.oldest(lastSync, today))
    }

    @Test
    fun oldSyncNeverGoesBeyond120Days() {
        val lastSync = today.minusDays(200).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(today.minusDays(120), WatchSyncPolicy.oldest(lastSync, today))
    }

    @Test
    fun futureClockSkewIsCappedAtToday() {
        val lastSync = today.plusDays(30).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(today.minusDays(3), WatchSyncPolicy.oldest(lastSync, today))
    }
}
