package com.startline.app.data

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * PKCE (RFC 7636) для OAuth 2.0 Authorization Code flow.
 * Даже если стороннее приложение перехватит code из custom-scheme redirect,
 * без code_verifier обменять его на токены не получится.
 * java.util.Base64 доступен с Android 8.0 (minSdk 26), поэтому код тестируется на JVM.
 */
object Pkce {
    private val encoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()

    fun newVerifier(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return encoder.encodeToString(bytes)
    }

    /** S256: BASE64URL(SHA256(ASCII(code_verifier))). */
    fun challengeS256(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return encoder.encodeToString(digest)
    }
}
