package com.startline.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceTest {

    @Test
    fun rfc7636TestVectorMatches() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.challengeS256("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test
    fun verifierIsUrlSafeAndRandom() {
        val first = Pkce.newVerifier()
        val second = Pkce.newVerifier()
        assertNotEquals(first, second)
        assertTrue(first.length in 43..128)
        assertTrue(first.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertEquals(43, Pkce.challengeS256(first).length)
    }
}
