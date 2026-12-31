package com.startline.app.data

import android.app.KeyguardManager
import android.content.Context
import android.net.Uri
import com.startline.app.ai.AiCatalog
import com.startline.app.ai.AiClient
import com.startline.app.ai.AiModelPreset
import com.startline.app.ai.AiPrompt
import com.startline.app.ai.AiResult
import com.startline.app.ai.LocalCoach
import com.startline.app.domain.AthleteModelBuilder
import com.startline.app.domain.ExecutionAnalyzer
import com.startline.app.domain.ExecutionFeedback
import com.startline.app.domain.FatigueEngine
import com.startline.app.domain.IntervalSessions
import com.startline.app.domain.PlanEngine
import com.startline.app.domain.ThresholdEstimate
import com.startline.app.domain.ThresholdEstimator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class SyncResult(
    val activityCount: Int,
    val wellnessCount: Int,
    val athleteName: String,
    val watchCount: Int = 0,
)

class Repository(context: Context) {
    private val appContext = context.applicationContext
    private val db = Db(appContext)
    private val secrets = SecretStore()
    private val prefs = appContext.getSharedPreferences("startline", Context.MODE_PRIVATE)
    private val watchOAuth = WatchOAuthManager(appContext)
    private val watchSync = WatchSync(watchOAuth)
    private val syncMutex = Mutex()

    /** Расшифрованный профиль в памяти: не дёргаем Android Keystore при каждой перезагрузке экранов. */
    private val profileCache = HashMap<Long, Profile>()

    fun logError(source: String, message: String) = DiagnosticsLog.record(prefs, source, message)
    fun diagnostics(): List<String> = DiagnosticsLog.read(prefs)
    fun clearDiagnostics() = DiagnosticsLog.clear(prefs)

    // ---------- session / аккаунт ----------

    fun currentUser(): User? {
        val id = prefs.getLong("session_user_id", 0L)
        if (id <= 0L) return null
        return db.userById(id)
    }

    /** Минимальная длина пароля и простейшие запреты; проверяется до запроса в Supabase и для локального fallback. */
    fun validatePassword(password: String, email: String = "") {
        require(password.length >= MIN_PASSWORD_LENGTH) {
            "Пароль должен быть не короче $MIN_PASSWORD_LENGTH символов"
        }
        val lower = password.lowercase()
        require(lower !in COMMON_PASSWORDS) { "Слишком простой пароль — придумайте другой" }
        require(password.toSet().size > 2) { "Слишком простой пароль — придумайте другой" }
        val localPart = email.substringBefore('@').lowercase()
        require(localPart.isBlank() || (localPart.length >= 4 && !lower.contains(localPart))) {
            "Пароль не должен содержать часть email"
        }
    }

    /** Нормализованный email (нижний регистр, без пробелов); бросает исключение, если формат неверный. */
    fun normalizeEmailOrThrow(email: String): String {
        val normalized = email.trim().lowercase()
        require(normalized.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) { "Введите корректный email" }
        return normalized
    }

    private fun setSession(userId: Long) {
        prefs.edit().putLong("session_user_id", userId).apply()
    }

    /**
     * Связывает данные с пользователем Supabase Auth по нормализованному email:
     * находит локального пользователя (в т. ч. созданного до 1.0.7) или создаёт нового
     * с пустым локальным хешем и сохраняет remote_id (UUID Supabase).
     */
    @Synchronized
    fun linkSupabaseUser(email: String, remoteId: String): User {
        val normalized = normalizeEmailOrThrow(email)
        val existing = db.findUser(normalized)
        val user = if (existing != null) {
            db.setRemoteId(existing.user.id, remoteId)
            existing.user
        } else {
            db.createUser(normalized, "", "", remoteId)
                ?: throw IllegalStateException("Не удалось создать локальный профиль")
        }
        if (db.profile(user.id) == null) db.saveProfile(Profile(userId = user.id))
        setSession(user.id)
        setPendingEmail(null)
        clearPendingRecovery()
        // После входа через Supabase старый локальный пароль (если был) больше не нужен.
        runCatching { db.updateUserPassword(user.id, "", "") }
        return user
    }

    /** Локальная регистрация — только если Supabase Auth не настроен (fallback). */
    fun registerLocal(email: String, password: String): User {
        val normalized = normalizeEmailOrThrow(email)
        validatePassword(password, normalized)
        if (db.findUser(normalized) != null) throw IllegalArgumentException("Аккаунт с таким email уже существует")
        val user = db.createUser(normalized, PasswordHasher.encode(password), "")
            ?: throw IllegalStateException("Не удалось создать аккаунт")
        db.saveProfile(Profile(userId = user.id))
        setSession(user.id)
        return user
    }

    /** Локальный вход — fallback без Supabase и для старых локальных аккаунтов. */
    fun loginLocal(email: String, password: String): User {
        val normalized = normalizeEmailOrThrow(email)
        val record = db.findUser(normalized) ?: throw IllegalArgumentException("Аккаунт не найден")
        val stored = record.passwordHash
        if (stored.isBlank()) throw IllegalArgumentException("Для этого аккаунта вход только через Supabase")
        val ok = when {
            stored.startsWith(PasswordHasher.CURRENT_ALGORITHM + "$") -> PasswordHasher.verify(password, stored)
            else -> PasswordHasher.verifyLegacy(password, record.salt, stored)
        }
        if (!ok) throw IllegalArgumentException("Неверный пароль")
        val isLegacy = !stored.startsWith(PasswordHasher.CURRENT_ALGORITHM + "$")
        if (isLegacy || PasswordHasher.needsRehash(stored)) {
            db.updateUserPassword(record.user.id, PasswordHasher.encode(password))
        }
        setSession(record.user.id)
        setPendingEmail(null)
        return record.user
    }

    /** Проверка пароля старого локального аккаунта без входа (для привязки к Supabase). */
    fun verifyLocalPassword(email: String, password: String): Boolean {
        val normalized = email.trim().lowercase()
        val record = db.findUser(normalized) ?: return false
        val stored = record.passwordHash
        if (stored.isBlank()) return false
        return if (stored.startsWith(PasswordHasher.CURRENT_ALGORITHM + "$")) {
            PasswordHasher.verify(password, stored)
        } else {
            PasswordHasher.verifyLegacy(password, record.salt, stored)
        }
    }

    fun logout() {
        prefs.edit().remove("session_user_id").apply()
    }

    // ---------- подтверждение почты и сброс пароля (Supabase Auth) ----------

    fun pendingEmail(): String = prefs.getString("pending_email", "").orEmpty()
    fun setPendingEmail(email: String?) {
        val editor = prefs.edit()
        if (email.isNullOrBlank()) editor.remove("pending_email") else editor.putString("pending_email", email)
        editor.apply()
    }

    /** Запоминает, что пользователь запросил сброс пароля: по deep-link с code понимаем, что это recovery. */
    fun markPasswordRecovery(email: String) {
        prefs.edit()
            .putString("recovery_email", email)
            .putLong("recovery_requested_at", System.currentTimeMillis())
            .apply()
    }

    fun pendingRecoveryEmail(maxAgeMs: Long = RECOVERY_REQUEST_TTL_MS): String? {
        val at = prefs.getLong("recovery_requested_at", 0L)
        if (at <= 0L || System.currentTimeMillis() - at > maxAgeMs || System.currentTimeMillis() < at - 60_000L) return null
        val email = prefs.getString("recovery_email", "").orEmpty()
        return email.ifBlank { null }
    }

    fun clearPendingRecovery() {
        prefs.edit().remove("recovery_email").remove("recovery_requested_at").apply()
    }

    /** Пояснение к текущему плану (адаптация по факту выполнения) для показа в календаре. */
    fun planNote(userId: Long): String = prefs.getString("plan_note_$userId", "").orEmpty()
    fun setPlanNote(userId: Long, note: String?) {
        val editor = prefs.edit()
        if (note.isNullOrBlank()) editor.remove("plan_note_$userId") else editor.putString("plan_note_$userId", note)
        editor.apply()
    }

    fun isOnboarded(): Boolean = prefs.getBoolean("onboarded", false)
    fun setOnboarded(value: Boolean) {
        prefs.edit().putBoolean("onboarded", value).apply()
    }

    /** Есть ли на устройстве PIN/графический ключ/биометрия для экрана блокировки. */
    fun canUseAppLock(): Boolean {
        val manager = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
        return manager.isDeviceSecure
    }

    fun isAppLockEnabled(): Boolean = prefs.getBoolean("app_lock", false)
    fun setAppLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("app_lock", enabled).apply()
    }

    // ---------- profile ----------

    @Synchronized
    fun profile(userId: Long): Profile {
        profileCache[userId]?.let { return it }
        val stored = db.profile(userId) ?: Profile(userId = userId)
        val decrypted = stored.copy(
            intervalsKey = secrets.decrypt(stored.intervalsKey),
            aiKey = secrets.decrypt(stored.aiKey),
        )
        profileCache[userId] = decrypted
        return decrypted
    }

    @Synchronized
    fun saveProfile(profile: Profile) {
        val plain = profile.copy(
            intervalsKey = profile.intervalsKey.trim(),
            aiKey = profile.aiKey.trim(),
            aiBaseUrl = profile.aiBaseUrl.trim(),
            aiModel = profile.aiModel.trim(),
            intervalsId = profile.intervalsId.trim().ifBlank { "0" },
        )
        val stored = plain.copy(
            intervalsKey = secrets.encrypt(plain.intervalsKey),
            aiKey = secrets.encrypt(plain.aiKey),
        )
        db.saveProfile(stored)
        profileCache[profile.userId] = plain
    }

    fun lastSyncAt(): Long = prefs.getLong("last_sync", 0L)
    fun athleteName(): String = prefs.getString("athlete_name", "").orEmpty()

    /** Одноразовая полная синхронизация после обновления схемы v10 (исправление старых отметок «гонка»). */
    fun resyncAfterV10Needed(): Boolean = db.resyncAfterV10Needed()
    fun clearResyncAfterV10() = db.clearResyncAfterV10()

    // ---------- data reads ----------

    fun activities(userId: Long, sport: Sport? = null, limit: Int = 400): List<Activity> =
        db.activities(userId, sport, limit)

    fun activity(userId: Long, id: String): Activity? = db.activity(userId, id)

    fun wellness(userId: Long, limit: Int = 120): List<WellnessDay> = db.wellness(userId, limit)

    fun races(userId: Long): List<Race> = db.races(userId)

    fun addRace(race: Race): Long = db.addRace(race)

    fun deleteRace(userId: Long, raceId: Long) = db.deleteRace(userId, raceId)

    fun workouts(userId: Long): List<Workout> = db.workouts(userId)

    fun workoutOutcomes(userId: Long): List<WorkoutOutcome> = db.workoutOutcomes(userId)

    /**
     * Фиксирует решение по пропущенной тренировке (причина + перенос/игнорирование)
     * и пересобирает план: игнорируемые и перенесённые пропуски не снижают нагрузку,
     * а перенесённая тренировка появляется на выбранной дате.
     */
    @Synchronized
    fun resolveMissedWorkout(
        userId: Long,
        workoutId: Long,
        reason: MissedReason,
        action: MissedAction,
        movedTo: LocalDate? = null,
    ): List<Workout> {
        if (action == MissedAction.RESCHEDULED && movedTo == null) {
            throw IllegalArgumentException("Не выбрана дата переноса")
        }
        db.deleteRescheduledCopies(userId, workoutId)
        db.saveWorkoutOutcome(
            userId,
            WorkoutOutcome(
                workoutId = workoutId,
                reason = reason,
                action = action,
                movedTo = movedTo.takeIf { action == MissedAction.RESCHEDULED },
            ),
        )
        return generatePlan(userId)
    }

    /** Отменяет решение по пропущенной тренировке и удаляет созданную переносом копию. */
    @Synchronized
    fun clearWorkoutOutcome(userId: Long, workoutId: Long): List<Workout> {
        db.deleteWorkoutOutcome(userId, workoutId)
        db.deleteRescheduledCopies(userId, workoutId)
        return generatePlan(userId)
    }

    fun analysis(userId: Long): Pair<Long, String>? = db.analysis(userId)

    /** Ручная отметка «гонка» для активности (переопределяет автоопределение). */
    fun setRaceOverride(userId: Long, activityId: String, isRace: Boolean?) {
        db.setRaceOverride(userId, activityId, isRace)
    }

    /** Ручная галочка «Учитывать в расчётах» (глубокий разбор тренировки для порогов). */
    fun setIncludeInCalc(userId: Long, activityId: String, include: Boolean) {
        db.setCalcOverride(userId, activityId, include)
    }

    /**
     * Удаляет загруженную тренировку локально: она скрывается и больше не возвращается
     * синхронизацией (id запоминается). Сама активность в intervals.icu не меняется.
     */
    fun deleteActivity(userId: Long, activityId: String) = db.hideActivity(userId, activityId)

    /**
     * Ручной RPE (1–10): сохраняется локально с приоритетом над значением из intervals.icu
     * и отправляется туда (PUT /api/v1/activity/{id}, icu_rpe). [rpe] = null — вернуть значение
     * из intervals.icu. Возвращает текст предупреждения, если отправить не удалось (локально
     * значение всё равно сохранено), или null при успехе.
     */
    suspend fun setManualRpe(userId: Long, activityId: String, rpe: Int?): String? {
        db.setRpeOverride(userId, activityId, rpe)
        if (rpe == null) return null
        val activity = db.activity(userId, activityId)
        if (activity != null && activity.source != "intervals") {
            return "RPE сохранён локально (тренировка не из intervals.icu)"
        }
        val profile = profile(userId)
        if (profile.intervalsKey.isBlank()) {
            return "RPE сохранён локально. Укажите API-ключ intervals.icu, чтобы передать его туда"
        }
        return try {
            val client = IntervalsClient(profile.intervalsKey, profile.intervalsId.ifBlank { "0" })
            withContext(Dispatchers.IO) { client.updateActivityRpe(activityId, rpe) }
            null
        } catch (e: Exception) {
            logError("rpe", e.message ?: "rpe update error")
            "RPE сохранён локально, но не отправлен в intervals.icu: ${e.message ?: "ошибка связи"}"
        }
    }

    /** Включает/отключает тейпер для старта (влияет на экран «Тейпер» и план). */
    fun setRaceTaperDisabled(userId: Long, raceId: Long, disabled: Boolean) {
        db.setRaceTaperDisabled(userId, raceId, disabled)
    }

    /**
     * Принудительно загружает отрезки активности из intervals.icu и сохраняет разбор
     * (нужно при установке галочки «Учитывать в расчётах», даже если сводка уже была).
     */
    suspend fun refreshActivityAnalysis(userId: Long, activityId: String): ActivityIntervals {
        val profile = profile(userId)
        if (profile.intervalsKey.isBlank()) {
            throw IllegalStateException("Укажите API-ключ intervals.icu в профиле")
        }
        val client = IntervalsClient(profile.intervalsKey, profile.intervalsId.ifBlank { "0" })
        val summary = withContext(Dispatchers.IO) { client.fetchActivityIntervals(activityId) }
        db.saveActivityIntervals(userId, mapOf(activityId to summary))
        return summary
    }

    // ---------- sync ----------

    suspend fun sync(userId: Long): SyncResult = syncMutex.withLock {
        val profile = profile(userId)
        if (profile.intervalsKey.isBlank()) {
            throw IllegalStateException("Укажите API-ключ intervals.icu в профиле")
        }
        val client = IntervalsClient(profile.intervalsKey, profile.intervalsId.ifBlank { "0" })
        val today = LocalDate.now()
        val (activityOldest, wellnessOldest) = syncRanges(lastSyncAt(), today)

        // Три независимых запроса идут параллельно, а не последовательно.
        coroutineScope {
            val athleteTask = async(Dispatchers.IO) { client.fetchAthlete() }
            val activitiesTask = async(Dispatchers.IO) {
                client.fetchActivities(userId, activityOldest, today, profile)
            }
            val wellnessTask = async(Dispatchers.IO) {
                client.fetchWellness(userId, wellnessOldest, today)
            }
            val athlete = athleteTask.await()
            val activities = activitiesTask.await()
            val wellness = wellnessTask.await()

            db.upsertActivities(activities)
            db.deleteDuplicateIntervalsActivities(userId, activities)
            // Тренировки, удалённые в intervals.icu, убираем и локально (в пределах загруженного окна).
            db.pruneIntervalsActivities(userId, activityOldest, today, activities.map { it.id }.toSet())
            db.upsertWellness(wellness, userId)
            fetchAndStoreIntervals(client, userId, today)
            val watchCount = syncWatchActivities(userId, profile, today)

            val updated = profile.copy(
                name = profile.name.ifBlank { athlete.name },
                weightKg = profile.weightKg ?: athlete.weightKg,
                hrRest = profile.hrRest ?: athlete.restingHr,
            )
            if (updated != profile) saveProfile(updated)

            prefs.edit()
                .putLong("last_sync", System.currentTimeMillis())
                .putString("athlete_name", athlete.name)
                .apply()

            SyncResult(activities.size, wellness.size, athlete.name, watchCount)
        }
    }

    /**
     * Загрузка произвольного периода из intervals.icu: активности и wellness за from..to,
     * затем пересчёт формы (CTL/ATL/TSB) и порогов выполняется на стороне ViewModel по обновлённой БД.
     */
    suspend fun syncPeriod(userId: Long, from: LocalDate, to: LocalDate): SyncResult = syncMutex.withLock {
        require(!from.isAfter(to)) { "Начало периода позже окончания" }
        val profile = profile(userId)
        if (profile.intervalsKey.isBlank()) {
            throw IllegalStateException("Укажите API-ключ intervals.icu в профиле")
        }
        val client = IntervalsClient(profile.intervalsKey, profile.intervalsId.ifBlank { "0" })
        coroutineScope {
            val athleteTask = async(Dispatchers.IO) { client.fetchAthlete() }
            val activitiesTask = async(Dispatchers.IO) { client.fetchActivities(userId, from, to, profile) }
            val wellnessTask = async(Dispatchers.IO) { client.fetchWellness(userId, from, to) }
            val athlete = athleteTask.await()
            val activities = activitiesTask.await()
            val wellness = wellnessTask.await()

            db.upsertActivities(activities)
            db.deleteDuplicateIntervalsActivities(userId, activities)
            // Загружен период — локальные активности intervals.icu за него, отсутствующие в ответе,
            // считаем удалёнными в intervals.icu и убираем (ручные/часовые активности не трогаем).
            db.pruneIntervalsActivities(userId, from, to, activities.map { it.id }.toSet())
            db.upsertWellness(wellness, userId)
            fetchAndStoreIntervals(client, userId, LocalDate.now())

            val updated = profile.copy(
                name = profile.name.ifBlank { athlete.name },
                weightKg = profile.weightKg ?: athlete.weightKg,
                hrRest = profile.hrRest ?: athlete.restingHr,
            )
            if (updated != profile) saveProfile(updated)

            prefs.edit()
                .putLong("last_sync", System.currentTimeMillis())
                .putString("athlete_name", athlete.name)
                .apply()
            SyncResult(activities.size, wellness.size, athlete.name)
        }
    }

    /**
     * Догружает отрезки для недавних качественных беговых тренировок, у которых сводки ещё нет.
     * Не больше 12 активностей за синхронизацию, с ограничением параллельности запросов.
     */
    private suspend fun fetchAndStoreIntervals(client: IntervalsClient, userId: Long, today: LocalDate) =
        withContext(Dispatchers.IO) {
            val existing = db.activityIntervals(userId)
            val candidates = db.activities(userId, Sport.RUN, 400)
                .asSequence()
                .filter { a ->
                    val stored = existing[a.id]
                    val needsAnalysis = stored == null || stored.analysisVersion < 2
                    needsAnalysis && (
                        a.includeInCalc ||
                            (IntervalSessions.shouldFetchIntervals(a) &&
                                !a.date.isBefore(today.minusDays(180)))
                        )
                }
                .sortedWith(
                    compareByDescending<Activity> { it.includeInCalc }
                        .thenByDescending { IntervalSessions.hasSessionMarker(it) }
                        .thenByDescending { it.date }
                )
                .take(12)
                .toList()
            if (candidates.isEmpty()) return@withContext
            val results = coroutineScope {
                val gate = Semaphore(3)
                candidates.map { activity ->
                    async(Dispatchers.IO) {
                        gate.withPermit {
                            runCatching { activity.id to client.fetchActivityIntervals(activity.id) }.getOrNull()
                        }
                    }
                }.awaitAll()
            }
            val ready = HashMap<String, ActivityIntervals>()
            for (item in results) if (item != null) ready[item.first] = item.second
            db.saveActivityIntervals(userId, ready)
        }

    /** При повторной синхронизации грузим только перекрывающееся окно, а не весь год заново. */
    internal fun syncRanges(lastSyncAt: Long, today: LocalDate): Pair<LocalDate, LocalDate> {
        val yearAgo = today.minusDays(365)
        val halfYear = today.minusDays(120)
        if (lastSyncAt <= 0L) return yearAgo to halfYear
        val lastDate = Instant.ofEpochMilli(lastSyncAt).atZone(ZoneId.systemDefault()).toLocalDate()
        return maxOf(yearAgo, lastDate.minusDays(7)) to maxOf(halfYear, lastDate.minusDays(14))
    }

    // ---------- сервисы часов ----------

    /**
     * Все подключённые сервисы часов синхронизируются параллельно (async + IO),
     * каждый — с дельта-окном от своей последней синхронизации.
     */
    private suspend fun syncWatchActivities(userId: Long, profile: Profile, today: LocalDate): Int =
        coroutineScope {
            val connected = watchOAuth.connections().filter { it.connected }
            if (connected.isEmpty()) return@coroutineScope 0
            val tasks = connected.map { connection ->
                val provider = connection.provider
                val oldest = WatchSyncPolicy.oldest(prefs.getLong(watchSyncKey(provider), 0L), today)
                async(Dispatchers.IO) {
                    provider to runCatching {
                        watchSync.fetchActivities(userId, provider, profile, oldest, today)
                    }
                }
            }
            val results = tasks.awaitAll()
            var total = 0
            for ((provider, result) in results) {
                result.onSuccess { list ->
                    db.upsertActivities(list)
                    total += list.size
                    prefs.edit()
                        .putLong(watchSyncKey(provider), System.currentTimeMillis())
                        .remove(watchErrorKey(provider))
                        .apply()
                }.onFailure { e ->
                    recordWatchError(provider, e.message ?: "Ошибка")
                }
            }
            total
        }

    fun syncWatch(userId: Long, provider: WatchProvider): WatchSyncResult {
        val profile = profile(userId)
        val today = LocalDate.now()
        val oldest = WatchSyncPolicy.oldest(prefs.getLong(watchSyncKey(provider), 0L), today)
        return try {
            val activities = watchSync.fetchActivities(userId, provider, profile, oldest, today)
            db.upsertActivities(activities)
            prefs.edit()
                .putLong(watchSyncKey(provider), System.currentTimeMillis())
                .remove(watchErrorKey(provider))
                .apply()
            WatchSyncResult(provider, activities.size)
        } catch (e: Exception) {
            recordWatchError(provider, e.message ?: "Ошибка")
            throw e
        }
    }

    private fun recordWatchError(provider: WatchProvider, message: String) {
        val safe = DiagnosticsLog.sanitize(message)
        prefs.edit().putString(watchErrorKey(provider), safe).apply()
        DiagnosticsLog.record(prefs, "watch:${provider.key}", safe)
    }

    private fun watchSyncKey(provider: WatchProvider) = "watch_sync_${provider.key}"
    private fun watchErrorKey(provider: WatchProvider) = "watch_error_${provider.key}"

    fun watchConnections(): List<WatchConnection> = watchOAuth.connections()

    fun watchConfigured(provider: WatchProvider): Boolean = provider.isConfigured

    /** URL авторизации со случайным state и PKCE или null, если OAuth-приложение не настроено. */
    fun startWatchAuth(provider: WatchProvider): String? = watchOAuth.startAuthorization(provider)

    fun disconnectWatch(provider: WatchProvider) {
        watchOAuth.disconnect(provider)
        prefs.edit()
            .remove(watchSyncKey(provider))
            .remove(watchErrorKey(provider))
            .apply()
    }

    fun handleWatchCallback(uri: Uri): WatchProvider? = watchOAuth.handleCallback(uri)

    fun watchError(provider: WatchProvider): String? = prefs.getString(watchErrorKey(provider), null)

    // ---------- резервная копия настроек ----------

    private val backupDir = File(appContext.filesDir, "backups").apply { mkdirs() }

    /** Сохраняет настройки в JSON-файл во внутренней памяти приложения. Ключи — только по явному выбору. */
    fun exportBackup(userId: Long, includeKeys: Boolean = false): File {
        val json = SettingsBackup.exportJson(profile(userId), includeKeys)
        val file = File(backupDir, "startline-settings-${LocalDate.now()}.json")
        file.writeText(json, Charsets.UTF_8)
        return file
    }

    /** Восстанавливает настройки из файла резервной копии. */
    fun importBackup(userId: Long, file: File): Profile {
        val restored = SettingsBackup.importJson(file.readText(Charsets.UTF_8))
        saveProfile(restored.copy(userId = userId))
        return profile(userId)
    }

    fun backups(): List<File> = backupDir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()

    // ---------- model / plan ----------

    fun fatigue(userId: Long, today: LocalDate = LocalDate.now()) =
        FatigueEngine.compute(activities(userId, null, 400), wellness(userId, 120), today)

    fun model(userId: Long, today: LocalDate = LocalDate.now()) =
        AthleteModelBuilder.build(
            profile(userId),
            activities(userId, null, 400),
            fatigue(userId, today),
            today,
        )

    /** Текущие пороги бега по гонкам и пороговым интервалам (с основанием и датой). */
    fun thresholdEstimate(userId: Long, today: LocalDate = LocalDate.now()): ThresholdEstimate =
        ThresholdEstimator.estimate(activities(userId, null, 400), today)

    @Synchronized
    fun generatePlan(userId: Long): List<Workout> {
        var profile = profile(userId)
        val today = LocalDate.now()
        val activities = activities(userId, null, 400)
        val fatigue = FatigueEngine.compute(activities, wellness(userId, 120), today)
        val races = races(userId)
        val oldWorkouts = db.workouts(userId)
        val outcomes = db.workoutOutcomes(userId).associateBy { it.workoutId }

        // Первая генерация: фиксируем понедельник текущей недели как якорь блоков и волн разгрузок.
        if (profile.waveAnchorEpochDay <= 0L) {
            profile = profile.copy(waveAnchorEpochDay = today.with(java.time.DayOfWeek.MONDAY).toEpochDay())
            saveProfile(profile)
        }

        // Адаптация по факту: недовыполненная/пропущенная качественная тренировка снижает
        // интенсивность следующей; повторная пересборка плана не накапливает снижение.
        // Пропуски, по которым пользователь указал причину и выбрал перенос/игнорирование,
        // не считаются пропущенными для корректировки.
        val feedback = executionFeedback(userId, oldWorkouts, activities, today, outcomes.keys)

        val plan = PlanEngine.generate(
            profile = profile,
            fatigue = fatigue,
            races = races,
            today = today,
            strengthAnchorDay = today,
            feedback = feedback,
        )
        val withReschedules = applyReschedules(plan, oldWorkouts, outcomes, today)
        db.replaceWorkouts(userId, withReschedules, today)
        setPlanNote(userId, feedback.note.takeIf { feedback.needsAdjustment })
        return db.workouts(userId)
    }

    /** Добавляет в свежий план тренировки, перенесённые пользователем на сегодня/будущее. */
    private fun applyReschedules(
        plan: List<Workout>,
        oldWorkouts: List<Workout>,
        outcomes: Map<Long, WorkoutOutcome>,
        today: LocalDate,
    ): List<Workout> {
        if (outcomes.isEmpty()) return plan
        val byId = oldWorkouts.associateBy { it.id }
        val result = ArrayList<Workout>(plan)
        for (outcome in outcomes.values) {
            if (outcome.action != MissedAction.RESCHEDULED) continue
            val target = outcome.movedTo ?: continue
            if (target.isBefore(today)) continue
            val original = byId[outcome.workoutId] ?: continue
            if (original.rescheduledFromId != 0L) continue
            result.add(
                original.copy(
                    id = 0,
                    date = target,
                    rescheduledFromId = original.id,
                )
            )
        }
        return result.sortedWith(compareBy({ it.date }, { it.sport.ordinal }))
    }

    private fun executionFeedback(
        userId: Long,
        workouts: List<Workout>,
        activities: List<Activity>,
        today: LocalDate,
        handledMissedIds: Set<Long> = emptySet(),
    ): ExecutionFeedback {
        val match = ExecutionAnalyzer.latestQualityMatch(workouts, activities, today)
        val missed = ExecutionAnalyzer.latestMissed(workouts, activities, today, handledMissedIds)
        if (match == null) {
            return missed?.let { ExecutionAnalyzer.evaluateMissed(it) } ?: ExecutionFeedback()
        }
        if (missed != null && missed.date.isAfter(match.workout.date)) {
            return ExecutionAnalyzer.evaluateMissed(missed)
        }
        val evalKey = "exec_eval_$userId"
        if (prefs.getString(evalKey, "") == match.activity.id) {
            return ExecutionFeedback.fromJson(prefs.getString("exec_feedback_$userId", null)) ?: ExecutionFeedback()
        }
        val fb = ExecutionAnalyzer.evaluateDone(match.workout, match.activity)
        prefs.edit()
            .putString(evalKey, match.activity.id)
            .putString("exec_feedback_$userId", fb.toJson())
            .apply()
        return fb
    }

    // ---------- AI ----------

    fun analyze(userId: Long, aiClient: AiClient = AiClient()): AiResult {
        val profile = profile(userId)
        val today = LocalDate.now()
        val allActivities = activities(userId, null, 400)
        val activities = allActivities.take(60)
        val fatigue = FatigueEngine.compute(allActivities, wellness(userId, 120), today)
        val model = AthleteModelBuilder.build(profile, allActivities, fatigue, today)
        val races = races(userId)
        val workouts = workouts(userId)

        val local = LocalCoach.analyze(profile, fatigue, model, activities, races, workouts, today)
        val result = if (profile.aiKey.isBlank() || profile.aiModel.isBlank()) {
            AiResult(local, usedAi = false)
        } else {
            try {
                val text = aiClient.chat(
                    baseUrl = profile.aiBaseUrl,
                    model = profile.aiModel,
                    apiKey = profile.aiKey,
                    system = AiPrompt.system(),
                    user = AiPrompt.user(
                        profile, fatigue, model, activities, races, workouts, today,
                        anonymize = profile.aiAnonymize,
                    ),
                )
                AiResult(text, usedAi = true, model = profile.aiModel)
            } catch (e: Exception) {
                logError("ai", e.message ?: "Ошибка ИИ")
                AiResult(
                    "Не удалось получить ответ ИИ: ${e.message}\n\n" + local,
                    usedAi = false,
                )
            }
        }
        db.saveAnalysis(userId, result.text)
        return result
    }

    fun pingAi(profile: Profile): String {
        AiCatalog.validateBaseUrl(profile.aiBaseUrl)?.let { throw IllegalStateException(it) }
        AiCatalog.validateConfig(profile.aiBaseUrl, profile.aiModel, profile.aiKey)?.let {
            throw IllegalStateException(it)
        }
        return AiClient().ping(profile.aiBaseUrl, profile.aiModel, profile.aiKey)
    }

    /** Загружает список моделей выбранного провайдера (для OpenRouter работает и без ключа). */
    fun listAiModels(baseUrl: String, apiKey: String): List<AiModelPreset> {
        AiCatalog.validateBaseUrl(baseUrl)?.let { throw IllegalStateException(it) }
        val provider = AiCatalog.providerFor(baseUrl)
        return AiClient().listModels(baseUrl, apiKey, provider.id)
    }

    companion object {
        /** Минимальная длина пароля (Supabase Auth + локальный fallback). */
        const val MIN_PASSWORD_LENGTH = 8
        /** Сколько действует пометка «запрошен сброс пароля» для распознавания recovery deep-link. */
        const val RECOVERY_REQUEST_TTL_MS = 60 * 60 * 1000L
        private val COMMON_PASSWORDS = setOf(
            "12345678", "123456789", "1234567890", "0123456789", "password", "password1", "password12",
            "password123", "qwerty123", "qwerty12345", "qwertyuiop", "11111111", "1111111111",
            "startline1", "startline12", "password1!",
        )
    }
}
