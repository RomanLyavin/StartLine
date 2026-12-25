package com.startline.app.data

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PBKDF2-хеширование паролей локальных аккаунтов (fallback, если Supabase Auth
 * не настроен, и старые локальные аккаунты до привязки по email).
 *
 * Основной вход/регистрация идут через Supabase Auth; для пользователей Supabase
 * локальный хеш не используется. Формат: `pbkdf2-sha256$<итерации>$<сольBase64>$<хешBase64>`.
 * Старый формат 1.0.5 (отдельная соль + Base64-хеш на 120 000 итераций) читается для миграции.
 */
object PasswordHasher {
    const val CURRENT_ITERATIONS = 600_000
    const val LEGACY_ITERATIONS = 120_000
    const val CURRENT_ALGORITHM = "pbkdf2-sha256"
    private const val KEY_LENGTH = 256
    private const val SALT_BYTES = 16

    fun newSalt(): String {
        val bytes = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(bytes)
        return Base64.getEncoder().encodeToString(bytes)
    }

    fun encode(password: String, iterations: Int = CURRENT_ITERATIONS, saltBase64: String = newSalt()): String {
        val hash = derive(password, saltBase64, iterations)
        return "$CURRENT_ALGORITHM\$$iterations\$$saltBase64\$$hash"
    }

    fun verify(password: String, encoded: String): Boolean {
        val parts = encoded.split('$')
        if (parts.size != 4 || parts[0] != CURRENT_ALGORITHM) return false
        val iterations = parts[1].toIntOrNull() ?: return false
        if (iterations < 1_000) return false
        val actual = derive(password, parts[2], iterations)
        return constantTimeEquals(actual.toByteArray(Charsets.UTF_8), parts[3].toByteArray(Charsets.UTF_8))
    }

    fun verifyLegacy(password: String, saltBase64: String, expectedHashBase64: String): Boolean {
        if (saltBase64.isBlank() || expectedHashBase64.isBlank()) return false
        return try {
            val actual = derive(password, saltBase64, LEGACY_ITERATIONS)
            constantTimeEquals(actual.toByteArray(Charsets.UTF_8), expectedHashBase64.toByteArray(Charsets.UTF_8))
        } catch (_: Exception) {
            false
        }
    }

    fun needsRehash(encoded: String): Boolean {
        val parts = encoded.split('$')
        if (parts.size != 4 || parts[0] != CURRENT_ALGORITHM) return true
        val iterations = parts[1].toIntOrNull() ?: return true
        return iterations < CURRENT_ITERATIONS
    }

    fun derive(password: String, saltBase64: String, iterations: Int): String {
        val salt = Base64.getDecoder().decode(saltBase64)
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_LENGTH)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return Base64.getEncoder().encodeToString(factory.generateSecret(spec).encoded)
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}
