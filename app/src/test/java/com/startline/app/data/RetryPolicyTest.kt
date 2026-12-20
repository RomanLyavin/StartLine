package com.startline.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPolicyTest {

    @Test
    fun retriesOnlyRateLimitAndServerErrors() {
        assertTrue(RetryPolicy.isRetryable(429))
        assertTrue(RetryPolicy.isRetryable(500))
        assertTrue(RetryPolicy.isRetryable(502))
        assertTrue(RetryPolicy.isRetryable(503))
        assertTrue(RetryPolicy.isRetryable(504))
        assertFalse(RetryPolicy.isRetryable(400))
        assertFalse(RetryPolicy.isRetryable(401))
        assertFalse(RetryPolicy.isRetryable(404))
    }

    @Test
    fun delayUsesExponentialBackoffAndRetryAfter() {
        assertEquals(500L, RetryPolicy.delayMs(0, 503, null))
        assertEquals(1_000L, RetryPolicy.delayMs(1, 503, null))
        assertEquals(2_000L, RetryPolicy.delayMs(0, 429, "2"))
        assertEquals(8_000L, RetryPolicy.delayMs(0, 429, "600"))
        assertEquals(0L, RetryPolicy.delayMs(0, 429, "0"))
    }

    @Test
    fun noRetryAfterLastAttemptOrForNonRetryableCode() {
        assertNull(RetryPolicy.delayMs(RetryPolicy.MAX_ATTEMPTS - 1, 503, "1"))
        assertNull(RetryPolicy.delayMs(0, 404, "1"))
        assertNull(RetryPolicy.delayMs(0, 401, null))
    }
}
