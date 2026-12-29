package com.startline.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntervalSummarizerTest {

    private fun work(sec: Int, speed: Double, hr: Int? = 165, label: String = "") =
        IntervalSummarizer.RawInterval("WORK", sec, speed, hr, label)

    @Test
    fun ignoresWarmupAndCooldownWhenRepeatsAreShorter() {
        val raw = listOf(
            work(600, 2.7, 140, "warmup"),
            work(240, 4.0, 165, "1"),
            IntervalSummarizer.RawInterval("RECOVERY", 90, 2.0, 135),
            work(240, 4.0, 167, "2"),
            work(240, 4.0, 169, "3"),
            work(600, 2.7, 141, "cooldown"),
        )
        val result = IntervalSummarizer.summarize(raw)
        assertEquals(3, result.reps)
        assertEquals(240, result.repSec)
        assertEquals(250.0, result.paceSec!!, 0.01)
        assertEquals(167, result.avgHr)
        assertEquals("1", result.label)
        assertTrue(result.structured)
        assertEquals(600, result.warmupSec)
        assertEquals(600, result.cooldownSec)
        assertEquals(1, result.restCount)
        assertEquals(90, result.restSec)
    }

    @Test
    fun singleWorkSegmentIsSteadyNotStructured() {
        val raw = listOf(
            IntervalSummarizer.RawInterval("WORK", 1933, 2.74, 140, "1"),
            IntervalSummarizer.RawInterval("RECOVERY", 0, null, null),
        )
        val result = IntervalSummarizer.summarize(raw)
        assertEquals(0, result.reps)
        assertEquals(0, result.repSec)
        assertNull(result.paceSec)
        assertNull(result.avgHr)
        assertFalse(result.structured)
    }

    @Test
    fun edgeRecoverySegmentsBecomeWarmupAndCooldownNotRest() {
        val raw = listOf(
            IntervalSummarizer.RawInterval("RECOVERY", 300, 2.7, 135), // разминка
            work(120, 4.4, 164, "2'"),
            IntervalSummarizer.RawInterval("RECOVERY", 120, 2.6, 141),
            work(120, 4.4, 165, "2'"),
            IntervalSummarizer.RawInterval("RECOVERY", 120, 2.6, 142),
            work(120, 4.4, 166, "2'"),
            IntervalSummarizer.RawInterval("RECOVERY", 240, 2.4, 130), // заминка
        )
        val result = IntervalSummarizer.summarize(raw)
        assertEquals(3, result.reps)
        assertEquals(120, result.repSec)
        assertTrue(result.structured)
        assertEquals(300, result.warmupSec)
        assertEquals(240, result.cooldownSec)
        assertEquals(2, result.restCount)
        assertEquals(240, result.restSec)
    }

    @Test
    fun workWithoutRestOrEdgesIsNotStructured() {
        val raw = listOf(
            work(300, 3.8, 160, "1"),
            work(300, 3.8, 162, "2"),
        )
        val result = IntervalSummarizer.summarize(raw)
        assertEquals(2, result.reps)
        assertFalse(result.structured)
    }

    @Test
    fun keepsTwoLongRepeats() {
        val raw = listOf(
            work(600, 3.9, 168, "1"),
            IntervalSummarizer.RawInterval("RECOVERY", 120, 2.0, 140),
            work(600, 3.9, 170, "2"),
        )
        val result = IntervalSummarizer.summarize(raw)
        assertEquals(2, result.reps)
        assertEquals(600, result.repSec)
        assertEquals(169, result.avgHr)
        assertTrue(result.structured)
        assertEquals(1, result.restCount)
        assertEquals(120, result.restSec)
    }

    @Test
    fun noWorkIntervalsGivesEmptySummary() {
        val raw = listOf(
            IntervalSummarizer.RawInterval("RECOVERY", 120, 2.5, 130),
            IntervalSummarizer.RawInterval("WORK", 30, 4.0, 160),
            IntervalSummarizer.RawInterval("WORK", 300, 0.0, 120),
        )
        val result = IntervalSummarizer.summarize(raw)
        assertEquals(0, result.reps)
        assertEquals(0, result.repSec)
        assertNull(result.paceSec)
        assertNull(result.avgHr)
    }
}
