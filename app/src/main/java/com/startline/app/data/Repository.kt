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
import com.startline.app.domain.FatigueEngine
import com.startline.app.domain.PlanEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

/** Результат регистрации: аккаунт создан, почта подтверждается отдельным кодом. */
data class RegistrationResult(val user: User)

enum class EmailCodePurpose(val key: String, val label: String) {
    VERIFY("verify", "подтверждения почты"),
    RESET("reset", "восстановления пароля"),
}

class Repository(context: Context) {
    private val appContext = context.applicationContext
    private val db = Db(appContext)
    private val secrets = SecretStore()
    private val prefs = appContext.getSharedPreferences("startline", Context.MODE_PRIVATE)
    private val watchOAuth = WatchOAuthManager(appContext)
    private val watchSync = WatchSync(watchOAuth)
    private val mailStore = MailSettingsStore(appContext)
    private val syncMutex = Mutex()

    /** Расшифрованный профиль в памяти: не дёргаем Android Keystore при каждой перезагрузке экранов. */
    private val profileCache = HashMap<Long, Profile>()

    fun mailConfig(): MailConfig = mailStore.load()

    fun logError(source: String, message: String) = DiagnosticsLog.record(prefs, source, message)
    fun diagnostics(): List<String> = DiagnosticsLog.read(prefs)
    fun clearDiagnostics() = DiagnosticsLog.clear(prefs)

    // ---------- session ----------

    fun currentUser(): User? {
        val id = prefs.getLong("session_user_id", 0L)
        if (id <= 0L) return null
        return db.userById(id)
    }

    /** Минимальная длина пароля и простейшие запреты; проверяется при регистрации и смене пароля. */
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

    fun register(email: String, password: String): RegistrationResult {
        val normalized = normalizeEmail(email)
        validatePassword(password, normalized)
        if (db.findUser(normalized) != null) throw IllegalArgumentException("Аккаунт с таким email уже существует")
        val hash = PasswordHasher.encode(password)
        val user = db.createUser(normalized, hash, "") ?: throw IllegalStateException("Не удалось создать аккаунт")
        db.saveProfile(Profile(userId = user.id))
        prefs.edit().putLong("session_user_id", user.id).apply()
        return RegistrationResult(user)
    }

    fun login(email: String, password: String): User {
        val normalized = normalizeEmail(email)
        val record = db.findUser(normalized) ?: throw IllegalArgumentException("Аккаунт не найден")
        val stored = record.passwordHash
        val ok = when {
            stored.startsWith(PasswordHasher.CURRENT_ALGORITHM + "$") -> PasswordHasher.verify(password, stored)
            else -> PasswordHasher.verifyLegacy(password, record.salt, stored)
        }
        if (!ok) throw IllegalArgumentException("Неверный пароль")
        // Миграция старого формата/меньшего числа итераций на актуальный хеш.
        val isLegacy = !stored.startsWith(PasswordHasher.CURRENT_ALGORITHM + "$")
        if (isLegacy || PasswordHasher.needsRehash(stored)) {
            db.updateUserPassword(record.user.id, PasswordHasher.encode(password))
        }
        prefs.edit().putLong("session_user_id", record.user.id).apply()
        return record.user
    }

    fun logout() {
        prefs.edit().remove("session_user_id").apply()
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

    // ---------- email verification / password reset ----------

    /**
     * Генерирует одноразовый 6-значный код, сохраняет только его хеш (TTL 10 минут)
     * и отправляет письмо. Пароль аккаунта в письмо не попадает.
     */
    fun issueEmailCode(email: String, purpose: EmailCodePurpose): Result<Unit> = runCatching {
        val normalized = normalizeEmail(email)
        val user = db.findUser(normalized) ?: throw IllegalArgumentException("Аккаунт не найден")
        if (purpose == EmailCodePurpose.VERIFY && user.user.emailVerified) {
            throw IllegalStateException("Почта уже подтверждена")
        }
        val now = System.currentTimeMillis()
        val existing = db.emailCode(normalized)
        if (existing != null && existing.purpose == purpose.key) {
            val elapsed = now - existing.sentAt
            if (elapsed in 0 until RESEND_COOLDOWN_MS) {
                val waitSec = ((RESEND_COOLDOWN_MS - elapsed) / 1000L).coerceAtLeast(1L)
                throw IllegalStateException("Код уже отправлен. Повторить можно через $waitSec с")
            }
        }
        val config = mailConfig()
        if (!config.isConfigured) {
            throw IllegalStateException("Почта не настроена: укажите SMTP в Профиле → «Почта (SMTP)»")
        }
        val code = String.format(java.util.Locale.US, "%06d", SecureRandom().nextInt(1_000_000))
        val codeHash = PasswordHasher.encode(code, OTP_ITERATIONS)
        val ttlMs = WelcomeMail.CODE_TTL_MINUTES * 60_000L
        db.saveEmailCode(normalized, purpose.key, codeHash, now + ttlMs, now)
        val subject = if (purpose == EmailCodePurpose.RESET) WelcomeMail.RESET_SUBJECT else WelcomeMail.SUBJECT
        try {
            MailSender(config).send(normalized, subject, WelcomeMail.body(normalized, code, purpose = purpose.label))
        } catch (e: Exception) {
            db.deleteEmailCode(normalized)
            throw e
        }
    }

    /**
     * Проверяет одноразовый код: срок действия, не более 5 попыток, одноразовость.
     * @return нормализованный email владельца кода
     */
    fun consumeEmailCode(email: String, purpose: EmailCodePurpose, code: String): String {
        val normalized = normalizeEmail(email)
        val record = db.emailCode(normalized) ?: throw IllegalArgumentException("Код не найден или уже использован")
        if (record.purpose != purpose.key) throw IllegalArgumentException("Неверный тип кода")
        val now = System.currentTimeMillis()
        if (record.expiresAt < now) {
            db.deleteEmailCode(normalized)
            throw IllegalArgumentException("Срок действия кода истёк — запросите новый")
        }
        if (record.attempts >= MAX_OTP_ATTEMPTS) {
            db.deleteEmailCode(normalized)
            throw IllegalArgumentException("Слишком много попыток — запросите новый код")
        }
        val candidate = code.trim()
        if (candidate.length != 6 || !candidate.all { it.isDigit() } || !PasswordHasher.verify(candidate, record.codeHash)) {
            db.incrementEmailCodeAttempts(normalized)
            throw IllegalArgumentException("Неверный код")
        }
        db.deleteEmailCode(normalized)
        return normalized
    }

    fun verifyEmail(email: String, code: String): User {
        val normalized = consumeEmailCode(email, EmailCodePurpose.VERIFY, code)
        val record = db.findUser(normalized) ?: throw IllegalArgumentException("Аккаунт не найден")
        db.setEmailVerified(record.user.id, true)
        return record.user.copy(emailVerified = true)
    }

    fun resetPassword(email: String, code: String, newPassword: String) {
        val normalized = normalizeEmail(email)
        validatePassword(newPassword, normalized)
        consumeEmailCode(normalized, EmailCodePurpose.RESET, code)
        val record = db.findUser(normalized) ?: throw IllegalArgumentException("Аккаунт не найден")
        db.updateUserPassword(record.user.id, PasswordHasher.encode(newPassword))
        db.setEmailVerified(record.user.id, true)
    }

    // ---------- mail settings ----------

    fun saveMailSettings(config: MailConfig) {
        mailStore.save(config)
    }

    /** Проверка настроек: письмо уходит на адрес отправителя. */
    fun sendTestMail(config: MailConfig = mailConfig()): Result<Unit> = runCatching {
        MailSender(config).send(
            config.from,
            "StartLine: проверка почты",
            "Проверка настроек SMTP. Если вы видите это письмо, сервер работает.",
        )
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

    // ---------- data reads ----------

    fun activities(userId: Long, sport: Sport? = null, limit: Int = 400): List<Activity> =
        db.activities(userId, sport, limit)

    fun activity(userId: Long, id: String): Activity? = db.activity(userId, id)

    fun wellness(userId: Long, limit: Int = 120): List<WellnessDay> = db.wellness(userId, limit)

    fun races(userId: Long): List<Race> = db.races(userId)

    fun addRace(race: Race): Long = db.addRace(race)

    fun deleteRace(userId: Long, raceId: Long) = db.deleteRace(userId, raceId)

    fun workouts(userId: Long): List<Workout> = db.workouts(userId)

    fun analysis(userId: Long): Pair<Long, String>? = db.analysis(userId)

    /** Ручная отметка «гонка» для активности (переопределяет автоопределение). */
    fun setRaceOverride(userId: Long, activityId: String, isRace: Boolean?) {
        db.setRaceOverride(userId, activityId, isRace)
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
            db.upsertWellness(wellness, userId)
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

    @Synchronized
    fun generatePlan(userId: Long): List<Workout> {
        val profile = profile(userId)
        val today = LocalDate.now()
        val activities = activities(userId, null, 400)
        val fatigue = FatigueEngine.compute(activities, wellness(userId, 120), today)
        val races = races(userId)
        val plan = PlanEngine.generate(profile, fatigue, races, today, strengthAnchorDay = today)
        db.replaceWorkouts(userId, plan)
        return db.workouts(userId)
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

    private fun normalizeEmail(email: String): String {
        val normalized = email.trim().lowercase()
        require(normalized.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) { "Введите корректный email" }
        return normalized
    }

    companion object {
        const val MIN_PASSWORD_LENGTH = 10
        const val RESEND_COOLDOWN_MS = 60_000L
        const val MAX_OTP_ATTEMPTS = 5
        const val OTP_ITERATIONS = 120_000
        private val COMMON_PASSWORDS = setOf(
            "1234567890", "0123456789", "password12", "password123", "qwerty12345",
            "qwertyuiop", "1111111111", "startline1", "startline12", "password1!",
        )
    }
}
