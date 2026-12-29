package com.startline.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
