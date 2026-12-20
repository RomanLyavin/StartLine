package com.startline.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Ошибка шифрования/расшифровки секрета. */
class SecretStoreException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Шифрует API-ключи и пароли через Android Keystore (AES-256/GCM).
 *
 * Раньше при недоступности Keystore секрет записывался в SharedPreferences/БД
 * как обычный Base64 с префиксом "plain:" — это фактически открытый текст.
 * Теперь запись без шифрования запрещена: encrypt() бросает SecretStoreException,
 * а чтение старого формата "plain:" сохранено только для миграции существующих данных
 * (при следующем сохранении профиля/настроек значение перешифровывается).
 */
class SecretStore {
    private val alias = "startline_secret_v1"

    @Volatile
    private var cachedKey: SecretKey? = null

    fun encrypt(plain: String): String {
        if (plain.isBlank()) return ""
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
        } catch (e: Exception) {
            throw SecretStoreException("Не удалось зашифровать секрет через Android Keystore", e)
        }
    }

    fun decrypt(stored: String): String {
        if (stored.isBlank()) return ""
        if (stored.startsWith("plain:")) {
            // Устаревший незашифрованный формат: только чтение, для совместимости.
            return try {
                String(Base64.decode(stored.removePrefix("plain:"), Base64.NO_WRAP), Charsets.UTF_8)
            } catch (_: Exception) {
                ""
            }
        }
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            if (bytes.size < 13) return ""
            val iv = bytes.copyOfRange(0, 12)
            val body = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    @Synchronized
    private fun key(): SecretKey {
        cachedKey?.let { return it }
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) {
            cachedKey = existing
            return existing
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey().also { cachedKey = it }
    }
}
