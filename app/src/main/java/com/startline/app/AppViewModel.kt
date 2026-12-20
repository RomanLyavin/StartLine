package com.startline.app

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.startline.app.ai.AiCatalog
import com.startline.app.ai.AiClient
import com.startline.app.ai.AiModelPreset
import com.startline.app.data.Activity
import com.startline.app.data.ActivityStreams
import com.startline.app.data.EmailCodePurpose
import com.startline.app.data.IntervalsClient
import com.startline.app.data.MailConfig
import com.startline.app.data.Profile
import com.startline.app.data.Race
import com.startline.app.data.Repository
import com.startline.app.data.Sport
import com.startline.app.data.User
import com.startline.app.data.WatchConnection
import com.startline.app.data.WatchProvider
import com.startline.app.data.WellnessDay
import com.startline.app.data.Workout
import com.startline.app.domain.AthleteModel
import com.startline.app.domain.AthleteModelBuilder
import com.startline.app.domain.FatigueEngine
import com.startline.app.domain.FatigueState
import com.startline.app.domain.TaperEngine
import com.startline.app.domain.TaperPlan
import com.startline.app.sync.SyncWorker
import com.startline.app.update.ApkVerifier
import com.startline.app.update.GitHubUpdate
import com.startline.app.update.UpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = Repository(application)

    var user by mutableStateOf<User?>(null)
        private set
    var profile by mutableStateOf<Profile?>(null)
        private set
    var activities by mutableStateOf<List<Activity>>(emptyList())
        private set
    var activitiesById by mutableStateOf<Map<String, Activity>>(emptyMap())
        private set
    var wellness by mutableStateOf<List<WellnessDay>>(emptyList())
        private set
    var races by mutableStateOf<List<Race>>(emptyList())
        private set
    var workouts by mutableStateOf<List<Workout>>(emptyList())
        private set
    var fatigue by mutableStateOf(FatigueState())
        private set
    var model by mutableStateOf(AthleteModel())
        private set
    var analysis by mutableStateOf<Pair<Long, String>?>(null)
        private set
    var lastSyncAt by mutableLongStateOf(0L)
        private set
    var athleteName by mutableStateOf("")
        private set

    var onboarded by mutableStateOf(true)
        private set
    var authLoading by mutableStateOf(false)
        private set
    var authError by mutableStateOf<String?>(null)
        private set
    var authInfo by mutableStateOf<String?>(null)
        private set
    var emailVerified by mutableStateOf(true)
        private set
    var emailBusy by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var syncing by mutableStateOf(false)
        private set
    var generating by mutableStateOf(false)
        private set
    var aiLoading by mutableStateOf(false)
        private set
    var aiUsedModel by mutableStateOf(false)
        private set
    var streamsLoading by mutableStateOf(false)
        private set
    var streams by mutableStateOf<ActivityStreams?>(null)
        private set
    var streamsError by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var updateState by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set
    var taperPlan by mutableStateOf<TaperPlan>(TaperEngine.plan(emptyList()))
        private set
    var watchConnections by mutableStateOf<List<WatchConnection>>(emptyList())
        private set
    var watchErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var watchSyncBusy by mutableStateOf(false)
        private set
    var mailSettings by mutableStateOf(MailConfig("", 587, "", "", ""))
        private set
    var booting by mutableStateOf(true)
        private set
    var aiModels by mutableStateOf<List<AiModelPreset>>(emptyList())
        private set
    var aiModelsLoading by mutableStateOf(false)
        private set
    var diagnostics by mutableStateOf<List<String>>(emptyList())
        private set
    var appLockEnabled by mutableStateOf(false)
        private set
    var unlocked by mutableStateOf(true)
        private set

    private var updateBusy = false
    private var aiClient: AiClient? = null
    private val appVersion: String by lazy {
        try {
            val app = getApplication<Application>()
            app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "0"
        } catch (e: Exception) {
            "0"
        }
    }

    private var autoSyncAttempted = false

    init {
        // SQLite, SharedPreferences и Android Keystore — только в фоне: главный поток
        // не должен ждать диск и криптографию до первого кадра (включая mailSettings и currentUser).
        viewModelScope.launch(Dispatchers.IO) {
            try {
                mailSettings = runCatching { repo.mailConfig() }
                    .getOrElse { MailConfig("", 587, "", "", "") }
                val lock = runCatching { repo.isAppLockEnabled() }.getOrDefault(false)
                appLockEnabled = lock
                unlocked = !lock
                val u = runCatching { repo.currentUser() }.getOrNull()
                if (u != null) {
                    loading = true
                    loadAllInternal(u)
                }
            } catch (e: Exception) {
                message = e.message ?: "Ошибка запуска"
            } finally {
                loading = false
                booting = false
            }
        }
    }

    fun consumeMessage() {
        message = null
    }

    fun clearAuthError() {
        authError = null
    }

    fun clearAuthInfo() {
        authInfo = null
    }

    // ---------- блокировка приложения ----------

    fun needsUnlock(): Boolean = appLockEnabled && !unlocked

    fun unlockApp() {
        unlocked = true
    }

    /** Включает/выключает запрос блокировки устройства при холодном старте приложения. */
    fun setAppLock(enabled: Boolean) {
        if (enabled && !repo.canUseAppLock()) {
            message = "Сначала задайте PIN, графический ключ или биометрию на устройстве"
            return
        }
        repo.setAppLockEnabled(enabled)
        appLockEnabled = enabled
        if (!enabled) unlocked = true
        message = if (enabled) "Блокировка приложения включена" else "Блокировка приложения выключена"
    }

    // ---------- почта (SMTP) ----------

    fun saveMailSettings(config: MailConfig) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.saveMailSettings(config)
                mailSettings = config
                message = "Настройки почты сохранены"
            } catch (e: Exception) {
                repo.logError("mail-settings", e.message ?: "save error")
                message = e.message ?: "Не удалось сохранить настройки почты"
            }
        }
    }

    fun sendTestMail(config: MailConfig) {
        if (!config.isConfigured) {
            message = "Заполните настройки почты"
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val result = repo.sendTestMail(config)
            message = if (result.isSuccess) {
                "Тестовое письмо отправлено на ${config.from}"
            } else {
                result.exceptionOrNull()?.message?.let { repo.logError("mail-test", it) }
                "Письмо не отправлено: ${result.exceptionOrNull()?.message}"
            }
        }
    }

    // ---------- аккаунт ----------

    fun login(email: String, password: String) {
        authLoading = true
        authError = null
        authInfo = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val u = repo.login(email, password)
                user = u
                loadAllInternal(u)
            } catch (e: Exception) {
                authError = e.message ?: "Не удалось войти"
            } finally {
                authLoading = false
            }
        }
    }

    fun register(email: String, password: String) {
        authLoading = true
        authError = null
        authInfo = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = repo.register(email, password)
                loadAllInternal(result.user)
                // Письмо с одноразовым кодом уходит в фоне и не задерживает регистрацию.
                viewModelScope.launch(Dispatchers.IO) {
                    repo.issueEmailCode(result.user.email, EmailCodePurpose.VERIFY)
                        .onSuccess {
                            message = "Аккаунт создан. Код подтверждения отправлен на ${result.user.email}"
                        }
                        .onFailure { e ->
                            repo.logError("mail-verify", e.message ?: "send error")
                            message = "Аккаунт создан. Код подтверждения не отправлен: ${e.message}"
                        }
                }
            } catch (e: Exception) {
                authError = e.message ?: "Не удалось зарегистрироваться"
            } finally {
                authLoading = false
            }
        }
    }

    fun requestPasswordReset(email: String) {
        authLoading = true
        authError = null
        authInfo = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.issueEmailCode(email, EmailCodePurpose.RESET).getOrThrow()
                authInfo = "Код отправлен на ${email.trim().lowercase()}. Проверьте почту и папку «Спам»."
            } catch (e: Exception) {
                authError = e.message ?: "Не удалось отправить код"
            } finally {
                authLoading = false
            }
        }
    }

    fun resetPassword(email: String, code: String, newPassword: String) {
        authLoading = true
        authError = null
        authInfo = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.resetPassword(email, code, newPassword)
                authInfo = "Пароль изменён. Войдите с новым паролем."
            } catch (e: Exception) {
                authError = e.message ?: "Не удалось сменить пароль"
            } finally {
                authLoading = false
            }
        }
    }

    fun resendVerification() {
        val u = user ?: return
        if (emailVerified || emailBusy) return
        emailBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.issueEmailCode(u.email, EmailCodePurpose.VERIFY).getOrThrow()
                message = "Код подтверждения отправлен на ${u.email}"
            } catch (e: Exception) {
                repo.logError("mail-verify", e.message ?: "send error")
                message = e.message ?: "Не удалось отправить код"
            } finally {
                emailBusy = false
            }
        }
    }

    fun verifyEmail(code: String) {
        val u = user ?: return
        if (emailBusy) return
        if (code.isBlank()) {
            message = "Введите код из письма"
            return
        }
        emailBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val updated = repo.verifyEmail(u.email, code)
                user = updated
                emailVerified = true
                message = "Почта подтверждена"
            } catch (e: Exception) {
                message = e.message ?: "Не удалось подтвердить почту"
            } finally {
                emailBusy = false
            }
        }
    }

    fun logout() {
        aiClient?.cancel()
        aiClient = null
        SyncWorker.cancel(getApplication())
        repo.logout()
        user = null
        profile = null
        activities = emptyList()
        activitiesById = emptyMap()
        wellness = emptyList()
        races = emptyList()
        workouts = emptyList()
        fatigue = FatigueState()
        model = AthleteModel()
        analysis = null
        onboardingReset()
    }

    private fun onboardingReset() {
        onboarded = true
        emailVerified = true
        watchConnections = emptyList()
        watchErrors = emptyMap()
        taperPlan = TaperEngine.plan(emptyList())
        aiModels = emptyList()
    }

    // ---------- профиль и расписание ----------

    fun saveProfile(newProfile: Profile, markOnboarded: Boolean = false) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.saveProfile(newProfile.copy(userId = u.id))
                if (markOnboarded) repo.setOnboarded(true)
                loadAllInternal(u)
                if (markOnboarded) onboarded = true
                message = "Профиль сохранён"
            } catch (e: Exception) {
                repo.logError("profile", e.message ?: "save error")
                message = e.message ?: "Не удалось сохранить профиль"
            }
        }
    }

    fun saveProfileAndSync(newProfile: Profile) {
        val u = user ?: return
        if (syncing) return
        syncing = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.saveProfile(newProfile.copy(userId = u.id))
                loadAllInternal(u)
                val result = repo.sync(u.id)
                if (repo.workouts(u.id).isEmpty()) repo.generatePlan(u.id)
                loadAllInternal(u)
                message = "Профиль сохранён. Загружено ${result.activityCount} тренировок"
            } catch (e: Exception) {
                repo.logError("sync", e.message ?: "sync error")
                message = e.message ?: "Ошибка синхронизации"
            } finally {
                syncing = false
            }
        }
    }

    fun skipOnboarding() {
        repo.setOnboarded(true)
        onboarded = true
    }

    /** Сохраняет дни тренировок и сразу пересобирает план под новое расписание. */
    fun saveSchedule(newProfile: Profile) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.saveProfile(newProfile.copy(userId = u.id))
                repo.generatePlan(u.id)
                loadAllInternal(u)
                message = "Расписание сохранено, план пересобран"
            } catch (e: Exception) {
                message = e.message ?: "Не удалось сохранить расписание"
            }
        }
    }

    // ---------- обновления ----------

    fun checkUpdates() {
        if (updateBusy) return
        updateBusy = true
        updateState = UpdateState.Checking
        val current = appVersion
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val release = GitHubUpdate.fetchLatest(current)
                updateState = when {
                    !GitHubUpdate.isNewer(release.version, current) -> UpdateState.Latest(current)
                    release.apkUrl.isNullOrBlank() -> UpdateState.Error("В релизе ${release.version} нет APK")
                    else -> UpdateState.Available(release.version, release.apkUrl, release.apkSize)
                }
            } catch (e: Exception) {
                repo.logError("update-check", e.message ?: "error")
                updateState = UpdateState.Error(e.message ?: "Не удалось проверить обновления")
            } finally {
                updateBusy = false
            }
        }
    }

    fun downloadUpdate() {
        val available = updateState as? UpdateState.Available ?: return
        if (updateBusy) return
        updateBusy = true
        updateState = UpdateState.Downloading(0)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val app = getApplication<Application>()
                val dir = File(app.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val target = File(dir, "StartLine-${available.version}.apk")
                GitHubUpdate.downloadApk(
                    url = available.apkUrl,
                    target = target,
                    expectedSize = available.size,
                    currentVersion = appVersion,
                    onProgress = { percent -> updateState = UpdateState.Downloading(percent) },
                )
                val downloadedVersion = ApkVerifier.versionName(app, target)
                val newerCode = ApkVerifier.versionCode(app, target) > ApkVerifier.installedVersionCode(app)
                if (!ApkVerifier.isSameApp(app, target) || downloadedVersion != available.version || !newerCode) {
                    target.delete()
                    updateState = UpdateState.Error("Скачанный файл не подходит для обновления")
                } else {
                    updateState = UpdateState.Ready(available.version, target)
                }
            } catch (e: Exception) {
                repo.logError("update-download", e.message ?: "error")
                updateState = UpdateState.Error(e.message ?: "Не удалось скачать обновление")
            } finally {
                updateBusy = false
            }
        }
    }

    fun resetUpdateState() {
        if (!updateBusy) updateState = UpdateState.Idle
    }

    fun currentVersionName(): String = appVersion

    // ---------- синхронизация ----------

    fun syncNow() {
        val u = user ?: return
        if (syncing) return
        val p = profile
        if (p == null || p.intervalsKey.isBlank()) {
            message = "Сначала укажите API-ключ intervals.icu в профиле"
            return
        }
        syncing = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = repo.sync(u.id)
                if (repo.workouts(u.id).isEmpty()) repo.generatePlan(u.id)
                loadAllInternal(u)
                message = "Синхронизировано: ${result.activityCount} тренировок, ${result.wellnessCount} дней wellness" +
                    if (result.watchCount > 0) ", из часов: ${result.watchCount}" else ""
            } catch (e: Exception) {
                repo.logError("sync", e.message ?: "sync error")
                message = e.message ?: "Ошибка синхронизации"
            } finally {
                syncing = false
            }
        }
    }

    fun maybeAutoSync() {
        if (autoSyncAttempted) return
        autoSyncAttempted = true
        val p = profile ?: return
        if (p.intervalsKey.isNotBlank() && System.currentTimeMillis() - repo.lastSyncAt() > 6 * 3600_000L) {
            syncNow()
        }
    }

    // ---------- старты и план ----------

    fun addRace(race: Race) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.addRace(race.copy(userId = u.id))
                repo.generatePlan(u.id)
                loadAllInternal(u)
                message = "Старт добавлен, план пересобран"
            } catch (e: Exception) {
                message = e.message ?: "Не удалось добавить старт"
            }
        }
    }

    fun deleteRace(id: Long) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.deleteRace(u.id, id)
                repo.generatePlan(u.id)
                loadAllInternal(u)
                message = "Старт удалён"
            } catch (e: Exception) {
                message = e.message ?: "Не удалось удалить старт"
            }
        }
    }

    fun generatePlan() {
        val u = user ?: return
        if (generating) return
        generating = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.generatePlan(u.id)
                loadAllInternal(u)
                message = "План на 4 недели готов"
            } catch (e: Exception) {
                message = e.message ?: "Не удалось собрать план"
            } finally {
                generating = false
            }
        }
    }

    // ---------- ИИ ----------

    fun analyze() {
        val u = user ?: return
        if (aiLoading) return
        aiLoading = true
        val client = AiClient()
        aiClient = client
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = repo.analyze(u.id, client)
                analysis = System.currentTimeMillis() to result.text
                aiUsedModel = result.usedAi
                if (!result.usedAi && result.text.startsWith("Не удалось")) {
                    message = "ИИ недоступен, показан встроенный анализ"
                }
            } catch (e: Exception) {
                repo.logError("ai", e.message ?: "analyze error")
                message = e.message ?: "Ошибка анализа"
            } finally {
                if (aiClient === client) aiClient = null
                aiLoading = false
            }
        }
    }

    /** Прерывает текущий запрос к ИИ (OkHttp Call.cancel). */
    fun cancelAi() {
        val client = aiClient
        if (client != null) {
            client.cancel()
            message = "Генерация ответа ИИ отменена"
        }
    }

    fun testAi(candidate: Profile) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val answer = repo.pingAi(candidate)
                message = "ИИ ответил: ${answer.take(80)}"
            } catch (e: Exception) {
                repo.logError("ai-test", e.message ?: "ping error")
                message = "Проверка ИИ: ${e.message}"
            }
        }
    }

    /** Загружает актуальный список моделей выбранного провайдера (GET {baseUrl}/models). */
    fun loadAiModels(candidate: Profile) {
        if (aiModelsLoading) return
        aiModelsLoading = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val models = repo.listAiModels(candidate.aiBaseUrl, candidate.aiKey)
                aiModels = models
                message = if (models.isEmpty()) {
                    "Сервис не вернул ни одной чат-модели"
                } else {
                    "Загружено моделей: ${models.size}"
                }
            } catch (e: Exception) {
                repo.logError("ai-models", e.message ?: "list error")
                message = "Не удалось загрузить модели: ${e.message}"
            } finally {
                aiModelsLoading = false
            }
        }
    }

    /** Сохраняет только настройки ИИ-тренера, не затрагивая остальные поля профиля. */
    fun saveAiSettings(baseUrl: String, model: String, apiKey: String, anonymize: Boolean = true) {
        val u = user ?: return
        val current = profile ?: return
        val error = AiCatalog.validateConfig(baseUrl, model, apiKey)
        if (error != null) {
            message = error
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.saveProfile(
                    current.copy(
                        aiBaseUrl = baseUrl.trim(),
                        aiModel = model.trim(),
                        aiKey = apiKey.trim(),
                        aiAnonymize = anonymize,
                    )
                )
                // Остальные данные не менялись — достаточно обновить профиль.
                profile = repo.profile(u.id)
                message = "Настройки ИИ сохранены"
            } catch (e: Exception) {
                repo.logError("ai-settings", e.message ?: "save error")
                message = e.message ?: "Не удалось сохранить настройки ИИ"
            }
        }
    }

    // ---------- активности ----------

    fun openActivity(activityId: String) {
        streams = null
        streamsError = null
        streamsLoading = true
        viewModelScope.launch(Dispatchers.IO) {
            val p = profile
            if (p == null || p.intervalsKey.isBlank()) {
                streamsError = "Нет API-ключа intervals.icu"
                streamsLoading = false
                return@launch
            }
            try {
                streams = IntervalsClient(p.intervalsKey, p.intervalsId.ifBlank { "0" })
                    .fetchStreams(activityId)
            } catch (e: Exception) {
                streamsError = e.message ?: "Не удалось загрузить пульсовой ряд"
            } finally {
                streamsLoading = false
            }
        }
    }

    fun closeActivity() {
        streams = null
        streamsError = null
        streamsLoading = false
    }

    fun activityById(id: String): Activity? = activitiesById[id]

    fun activitiesFor(sport: Sport?): List<Activity> =
        if (sport == null) activities else activities.filter { it.sport == sport }

    /** Ручная отметка «гонка» (переопределяет автоопределение по типу/названию). */
    fun setRaceOverride(activityId: String, isRace: Boolean?) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.setRaceOverride(u.id, activityId, isRace)
                val acts = repo.activities(u.id, null, 400)
                activities = acts
                activitiesById = acts.associateBy { it.id }
                message = when (isRace) {
                    true -> "Активность отмечена как гонка"
                    false -> "Отметка «гонка» снята"
                    null -> "Восстановлено автоопределение гонки"
                }
            } catch (e: Exception) {
                message = e.message ?: "Не удалось изменить отметку гонки"
            }
        }
    }

    // ---------- часы ----------

    fun watchConfigured(provider: WatchProvider): Boolean = repo.watchConfigured(provider)

    fun watchAuthUrl(provider: WatchProvider): String? = repo.startWatchAuth(provider)

    fun disconnectWatch(provider: WatchProvider) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.disconnectWatch(provider)
            watchConnections = repo.watchConnections()
            refreshWatchErrors()
        }
    }

    /**
     * Deep-link startline://oauth/watch?code=… — обмен кода на токен.
     * Сетевой запрос выполняется в IO-корутине: раньше он шёл в главном потоке
     * из MainActivity.onCreate/onNewIntent.
     */
    fun handleWatchCallback(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val provider = repo.handleWatchCallback(uri)
                if (provider != null) {
                    watchConnections = repo.watchConnections()
                    refreshWatchErrors()
                    message = "«${provider.label}» подключено"
                } else {
                    message = "Не удалось подключить часы: ссылка устарела, state не совпал или OAuth не настроен"
                }
            } catch (e: Exception) {
                repo.logError("watch-oauth", e.message ?: "callback error")
                message = e.message ?: "Не удалось подключить часы"
            }
        }
    }

    /** Загружает тренировки одного подключённого сервиса (дельт-окно от прошлой синхронизации). */
    fun syncWatch(provider: WatchProvider) {
        val u = user ?: return
        if (watchSyncBusy) return
        watchSyncBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = repo.syncWatch(u.id, provider)
                watchConnections = repo.watchConnections()
                refreshWatchErrors()
                loadAllInternal(u)
                message = "${provider.label}: загружено ${result.activityCount} тренировок"
            } catch (e: Exception) {
                refreshWatchErrors()
                message = e.message ?: "Не удалось загрузить тренировки"
            } finally {
                watchSyncBusy = false
            }
        }
    }

    private fun refreshWatchErrors() {
        val map = HashMap<String, String>()
        for (connection in watchConnections) {
            repo.watchError(connection.provider)?.takeIf { it.isNotBlank() }?.let { map[connection.provider.key] = it }
        }
        watchErrors = map
    }

    // ---------- резервная копия настроек ----------

    fun backupFiles(): List<File> = repo.backups()

    fun exportBackup(includeKeys: Boolean = false) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val file = repo.exportBackup(u.id, includeKeys)
                message = "Резервная копия сохранена: ${file.name}"
            } catch (e: Exception) {
                message = e.message ?: "Не удалось сохранить резервную копию"
            }
        }
    }

    fun importBackup(file: File) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.importBackup(u.id, file)
                loadAllInternal(u)
                message = "Настройки восстановлены из ${file.name}"
            } catch (e: Exception) {
                message = e.message ?: "Не удалось восстановить настройки"
            }
        }
    }

    // ---------- диагностика ----------

    fun refreshDiagnostics() {
        diagnostics = repo.diagnostics()
    }

    fun clearDiagnostics() {
        repo.clearDiagnostics()
        diagnostics = emptyList()
        message = "Журнал ошибок очищен"
    }

    // ---------- загрузка состояния ----------

    private fun loadAllInternal(u: User) {
        try {
            val p = repo.profile(u.id)
            val acts = repo.activities(u.id, null, 400)
            val w = repo.wellness(u.id, 120)
            val r = repo.races(u.id)
            val today = LocalDate.now()
            val fat = FatigueEngine.compute(acts, w, today)
            val mod = AthleteModelBuilder.build(p, acts, fat, today)
            val wks = repo.workouts(u.id)
            val a = repo.analysis(u.id)
            val connections = repo.watchConnections()
            val currentUser = repo.currentUser() ?: u

            user = currentUser
            emailVerified = currentUser.emailVerified
            profile = p
            activities = acts
            activitiesById = acts.associateBy { it.id }
            wellness = w
            races = r
            workouts = wks
            fatigue = fat
            model = mod
            analysis = a
            lastSyncAt = repo.lastSyncAt()
            athleteName = repo.athleteName()
            taperPlan = TaperEngine.plan(r)
            watchConnections = connections
            refreshWatchErrors()
            diagnostics = repo.diagnostics()
            appLockEnabled = repo.isAppLockEnabled()
            onboarded = repo.isOnboarded() || p.isFilled

            // Фоновая периодическая синхронизация: включаем, только когда есть ключ intervals.icu.
            val app = getApplication<Application>()
            if (p.intervalsKey.isNotBlank()) SyncWorker.schedule(app) else SyncWorker.cancel(app)
        } catch (e: Exception) {
            repo.logError("load", e.message ?: "load error")
            message = e.message ?: "Ошибка загрузки данных"
        } finally {
            loading = false
        }
    }

    fun refresh() {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) { loadAllInternal(u) }
    }
}
