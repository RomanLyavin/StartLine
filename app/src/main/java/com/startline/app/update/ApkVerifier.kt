package com.startline.app.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Проверяет, что скачанный APK относится к StartLine, подписан тем же
 * набором сертификатов, что и установленное приложение, и нашим закреплённым
 * сертификатом. Системный установщик всё равно выполнит свою проверку —
 * здесь нужны понятный текст ошибки и защита от подмены до запуска установщика.
 */
object ApkVerifier {

    /** SHA-256 сертификата подписи релизных сборок StartLine (1.0.0–1.0.6). */
    const val PINNED_SIGNER_SHA256 = "dc511246a66e424fd47ae2a0e3a723a32f1bd3a7c5cf8eacd86bb1aff953960e"

    fun isSameApp(context: Context, file: File): Boolean {
        val packageManager = context.packageManager
        val archive = packageInfo(packageManager, file) ?: return false
        if (archive.packageName != context.packageName) return false
        val archiveSigners = signers(archive) ?: return false
        val archiveBytes = archiveSigners.map { it.toByteArray() }
        // Закреплённый сертификат: обновление принимается только от нашего ключа подписи.
        if (archiveBytes.none { sha256Hex(it) == PINNED_SIGNER_SHA256 }) return false
        val current = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES,
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES,
                )
            }
        } catch (e: Exception) {
            return false
        }
        val currentSigners = signers(current) ?: return false
        // Сравниваем полные наборы подписантов, а не «есть хотя бы одно совпадение».
        return sameSignerSets(archiveBytes, currentSigners.map { it.toByteArray() })
    }

    fun versionName(context: Context, file: File): String? =
        packageInfo(context.packageManager, file)?.versionName

    fun versionCode(context: Context, file: File): Long =
        packageInfo(context.packageManager, file)?.longVersionCodeCompat() ?: -1L

    fun installedVersionCode(context: Context): Long =
        try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCodeCompat()
        } catch (e: Exception) {
            -1L
        }

    /** Полное совпадение множеств подписантов (без учёта порядка). */
    fun sameSignerSets(first: List<ByteArray>, second: List<ByteArray>): Boolean {
        if (first.isEmpty() || second.isEmpty()) return false
        val a = first.map { sha256Hex(it) }.sorted()
        val b = second.map { sha256Hex(it) }.sorted()
        return a == b
    }

    fun sha256Hex(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    private fun PackageInfo.longVersionCodeCompat(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            longVersionCode
        } else {
            @Suppress("DEPRECATION")
            versionCode.toLong()
        }

    private fun packageInfo(packageManager: PackageManager, file: File): PackageInfo? =
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageManager.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.GET_SIGNING_CERTIFICATES,
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.GET_SIGNATURES,
                )
            }
        } catch (e: Exception) {
            null
        }

    private fun signers(info: PackageInfo): Array<Signature>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
}
