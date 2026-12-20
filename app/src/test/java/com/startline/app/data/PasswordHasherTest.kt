package com.startline.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordHasherTest {

    @Test
    fun defaultHashUses600kIterationsAndVerifies() {
        assertEquals(600_000, PasswordHasher.CURRENT_ITERATIONS)
        val encoded = PasswordHasher.encode("strong-passphrase-42")
        assertTrue(encoded.startsWith("pbkdf2-sha256\$600000\$"))
        assertEquals(4, encoded.split('$').size)
        assertTrue(PasswordHasher.verify("strong-passphrase-42", encoded))
        assertFalse(PasswordHasher.verify("wrong-passphrase", encoded))
        assertFalse(PasswordHasher.needsRehash(encoded))
    }

    @Test
    fun hashWithFewerIterationsVerifiesButNeedsRehash() {
        val encoded = PasswordHasher.encode("another-pass-42", iterations = 10_000)
        assertTrue(PasswordHasher.verify("another-pass-42", encoded))
        assertTrue(PasswordHasher.needsRehash(encoded))
        assertFalse(PasswordHasher.verify("another-pass-43", encoded))
    }

    @Test
    fun legacy120kHashStillVerifies() {
        val salt = PasswordHasher.newSalt()
        val legacy = PasswordHasher.derive("old-password", salt, PasswordHasher.LEGACY_ITERATIONS)
        assertTrue(PasswordHasher.verifyLegacy("old-password", salt, legacy))
        assertFalse(PasswordHasher.verifyLegacy("new-password", salt, legacy))
        assertFalse(PasswordHasher.verifyLegacy("old-password", "", legacy))
    }

    @Test
    fun malformedEncodedStringsAreRejected() {
        assertFalse(PasswordHasher.verify("x", "not-a-hash"))
        assertFalse(PasswordHasher.verify("x", "pbkdf2-sha256\$abc\$salt\$hash"))
        assertFalse(PasswordHasher.verify("x", "pbkdf2-sha256\$10\$salt\$hash"))
        assertTrue(PasswordHasher.needsRehash("plain-legacy"))
    }

    @Test
    fun sameSaltProducesSameDerivedKey() {
        val salt = PasswordHasher.newSalt()
        val a = PasswordHasher.derive("p@ssword", salt, 1_000)
        val b = PasswordHasher.derive("p@ssword", salt, 1_000)
        val c = PasswordHasher.derive("p@ssword", PasswordHasher.newSalt(), 1_000)
        assertEquals(a, b)
        assertTrue(a != c)
    }
}
