package com.startline.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkVerifierTest {

    @Test
    fun sameSignerSetsComparisonIsStrictAndOrderIndependent() {
        val a = byteArrayOf(1, 2, 3)
        val b = byteArrayOf(4, 5, 6)
        assertTrue(ApkVerifier.sameSignerSets(listOf(a, b), listOf(b, a)))
        assertTrue(ApkVerifier.sameSignerSets(listOf(a), listOf(byteArrayOf(1, 2, 3))))
        assertFalse(ApkVerifier.sameSignerSets(listOf(a), listOf(b)))
        assertFalse(ApkVerifier.sameSignerSets(listOf(a, b), listOf(a)))
        assertFalse(ApkVerifier.sameSignerSets(emptyList(), listOf(a)))
        assertFalse(ApkVerifier.sameSignerSets(listOf(a), emptyList()))
    }

    @Test
    fun pinnedSignerFingerprintIsWellFormed() {
        assertEquals(64, ApkVerifier.PINNED_SIGNER_SHA256.length)
        assertTrue(ApkVerifier.PINNED_SIGNER_SHA256.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun sha256HexMatchesKnownVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ApkVerifier.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
    }
}
