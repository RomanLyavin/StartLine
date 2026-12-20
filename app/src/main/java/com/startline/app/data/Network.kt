package com.startline.app.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Единый сетевой слой приложения: один OkHttpClient на всё приложение
 * (пул соединений переиспользуется, HTTP/2 и gzip — прозрачно, таймауты заданы один раз).
 */
object Network {
    val mediaJson = "application/json; charset=utf-8".toMediaType()

    /** Базовый клиент для REST API (intervals.icu, GitHub, сервисы часов). */
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** Клиент для ИИ: модель может отвечать долго, но не дольше 120 с на запрос. */
    val aiClient: OkHttpClient = client.newBuilder()
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build()

    /** Скачивание APK: редиректы обрабатываются вручную с проверкой HTTPS на каждом шаге. */
    val downloadClient: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * Выполняет запрос с повтором при 429/5xx (уважает Retry-After, экспоненциальный backoff).
     * Возвращает последний ответ — закрывать его обязан вызывающий код.
     */
    fun executeWithRetry(
        client: OkHttpClient,
        requestFactory: () -> Request,
        isCancelled: () -> Boolean = { false },
    ): Response {
        var attempt = 0
        while (true) {
            val call = client.newCall(requestFactory())
            val response = call.execute()
            val delay = RetryPolicy.delayMs(attempt, response.code, response.header("Retry-After"))
            if (delay == null || isCancelled()) return response
            response.close()
            if (delay > 0L) {
                try {
                    Thread.sleep(delay)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Запрос отменён", e)
                }
            }
            if (isCancelled()) throw IOException("Запрос отменён")
            attempt++
        }
    }
}

/** Чистая политика повторов: тестируется без сети. */
object RetryPolicy {
    const val MAX_ATTEMPTS = 3
    const val MAX_DELAY_MS = 8_000L

    fun isRetryable(code: Int): Boolean = code == 429 || code in 500..599

    /**
     * @param attempt номер уже выполненной попытки (0 — первая)
     * @return задержка в мс или null, если повторять не нужно
     */
    fun delayMs(
        attempt: Int,
        code: Int,
        retryAfterHeader: String?,
        baseDelayMs: Long = 500L,
    ): Long? {
        if (attempt >= MAX_ATTEMPTS - 1 || !isRetryable(code)) return null
        val retryAfterMs = retryAfterHeader?.trim()?.toLongOrNull()?.let { it * 1000L }
        val exponential = baseDelayMs shl attempt
        return (retryAfterMs ?: exponential).coerceIn(0L, MAX_DELAY_MS)
    }
}
