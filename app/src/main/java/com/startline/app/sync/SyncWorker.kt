package com.startline.app.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.startline.app.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Фоновая синхронизация раз в 12 часов через WorkManager:
 * выполняется только при наличии сети, с экспоненциальным backoff при ошибках
 * (и с повторами, пока попыток < 3). Требует сохранённой сессии и ключа intervals.icu.
 */
class SyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val prefs = applicationContext.getSharedPreferences("startline", Context.MODE_PRIVATE)
        val userId = prefs.getLong("session_user_id", 0L)
        if (userId <= 0L) return@withContext Result.success()
        val repo = Repository(applicationContext)
        val profile = repo.profile(userId)
        if (profile.intervalsKey.isBlank()) return@withContext Result.success()
        try {
            repo.sync(userId)
            // Синхронизация могла принести новые активности — пересобираем план с адаптацией по факту.
            runCatching { repo.generatePlan(userId) }
                .onFailure { repo.logError("worker-plan", it.message ?: "plan") }
            Result.success()
        } catch (e: IllegalStateException) {
            // Нет ключа/неверная конфигурация — повторять бессмысленно.
            repo.logError("worker", e.message ?: "config")
            Result.success()
        } catch (e: Exception) {
            repo.logError("worker", e.message ?: "sync")
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val WORK_NAME = "startline_periodic_sync"
        private const val INTERVAL_HOURS = 12L
        private const val MAX_RETRY_ATTEMPTS = 3

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<SyncWorker>(INTERVAL_HOURS, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .addTag("sync")
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
