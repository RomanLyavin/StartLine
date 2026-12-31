package com.startline.app

import android.app.Application
import android.content.Intent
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
import com.startline.app.data.Fmt
import com.startline.app.data.IntervalsClient
import com.startline.app.data.MissedAction
import com.startline.app.data.MissedReason
import com.startline.app.data.Profile
import com.startline.app.data.Race
import com.startline.app.data.Repository
import com.startline.app.data.Sport
import com.startline.app.data.SupabaseAuth
import com.startline.app.data.User
import com.startline.app.data.WatchConnection
import com.startline.app.data.WatchProvider
import com.startline.app.data.WellnessDay
import com.startline.app.data.Workout
import com.startline.app.data.WorkoutOutcome
import com.startline.app.domain.AthleteModel
import com.startline.app.domain.AthleteModelBuilder
import com.startline.app.domain.FatigueEngine
import com.startline.app.domain.FatigueState
import com.startline.app.domain.IntervalSessions
import com.startline.app.domain.PeriodizationScheme
import com.startline.app.domain.TaperEngine
import com.startline.app.domain.ThresholdEstimate
import com.startline.app.domain.WorkoutDetails
import com.startline.app.domain.TaperPlan
import com.startline.app.sync.SyncWorker
import com.startline.app.update.ApkVerifier
import com.startline.app.update.GitHubUpdate
import com.startline.app.update.UpdateState
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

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
    /** Решения по пропущенным тренировкам: причина + перенос/игнорирование (ключ — id тренировки). */
    var workoutOutcomes by mutableStateOf<Map<Long, WorkoutOutcome>>(emptyMap())
        private set
    var fatigue by mutableStateOf(FatigueState())
        private set
    var model by mutableStateOf(AthleteModel())
        private set
    /** Текущие пороги бега по гонкам и пороговым интервалам (с основанием и датой). */
    var thresholdEstimate by mutableStateOf(ThresholdEstimate())
        private set
    var analysis by mutableStateOf<Pair<Long, String>?>(null)
        private set
    var lastSyncAt by mutableLongStateOf(0L)
        private set
    var athleteName by mutableStateOf("")
        private set
    /** Пояснение к текущему плану: адаптация по факту выполнения тренировок. */
    var planNote by mutableStateOf("")
        private set

    /** Текущая схема периодизации из профиля (для календаря и расписания). */
    val planScheme: PeriodizationScheme
        get() = PeriodizationScheme.fromKey(profile?.periodization)

    var onboarded by mutableStateOf(true)
        private set
    var authLoading by mutableStateOf(false)
        private set
    var authError by mutableStateOf<String?>(null)
        private set
    var authInfo by mutableStateOf<String?>(null)
        private set
    /** Почта, ожидающая подтверждения после регистрации (Supabase Auth). */
    var pendingEmail by mutableStateOf("")
        private set
    /** Запрошен сброс пароля (deep-link recovery или ожидание нового пароля). */
    var passwordResetRequested by mutableStateOf(false)
        private set
    /** Ссылка на сброс пароля отправлена. */
    var passwordResetSent by mutableStateOf(false)
        private set
    /** Идёт ли работа с Supabase Auth (иначе — локальный fallback без конфигурации). */
    val supabaseEnabled: Boolean get() = SupabaseAuth.isConfigured
    var loading by mutableStateOf(false)
        private set
    var syncing by mutableStateOf(false)
        private set
    /** Идёт загрузка произвольного периода из intervals.icu. */
    var periodSyncing by mutableStateOf(false)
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
    /** Выбранный месяц и день календаря: сохраняются при переходе в тренировку и возврате назад. */
    var calendarMonth by mutableStateOf(YearMonth.now())
    var calendarSelected by mutableStateOf(LocalDate.now())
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
        // не должен ждать диск и криптографию до первого кадра (включая currentUser).
        if (SupabaseAuth.isConfigured) observeSupabaseSession()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                pendingEmail = runCatching { repo.pendingEmail() }.getOrDefault("")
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
                // Снимаем экран загрузки именно с главного потока: запись из фонового потока
                // до первого кадра может не вызвать рекомпозицию, и приложение останется на спиннере
                // (воспроизводилось при холодном старте без сохранённой сессии).
                withContext(Dispatchers.Main.immediate) {
                    loading = false
                    booting = false
                }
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

    // ---------- аккаунт (Supabase Auth) ----------

    private var handledSessionUserId: String? = null
    private var lastHandledAuthIntent: String? = null

    private fun isDuplicateSignup(user: UserInfo): Boolean {
        val created = user.createdAt?.epochSeconds?.let { it * 1000L } ?: return false
        return created < System.currentTimeMillis() - 6 * 60 * 60 * 1000L ||
            (user.identities.isNullOrEmpty() && !SupabaseAuth.isSignedIn())
    }

    /** Связывает аккаунт Supabase с локальными данными по email и входит в профиль. */
    private fun adoptSupabaseUser(email: String, remoteId: String) {
        try {
            val u = repo.linkSupabaseUser(email, remoteId)
            handledSessionUserId = remoteId
            pendingEmail = ""
            passwordResetRequested = false
            passwordResetSent = false
            user = u
            loadAllInternal(u)
        } catch (e: Exception) {
            repo.logError("auth-link", e.message ?: "link error")
            authError = e.message ?: "Не удалось войти"
        }
    }

    fun login(email: String, password: String) {
        if (authLoading) return
        authError = null
        authInfo = null
        if (email.isBlank() || password.isBlank()) {
            authError = "Заполните email и пароль"
            return
        }
        val normalized = email.trim().lowercase()
        if (!SupabaseAuth.isConfigured) {
            // Локальный fallback: Supabase-конфигурация не задана в сборке.
            authLoading = true
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val u = repo.loginLocal(normalized, password)
                    handledSessionUserId = null
                    user = u
                    loadAllInternal(u)
                } catch (e: Exception) {
                    authError = e.message ?: "Не удалось войти"
                } finally {
                    authLoading = false
                }
            }
            return
        }
        authLoading = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                try {
                    SupabaseAuth.signIn(normalized, password)
                } catch (e: Exception) {
                    val raw = e.message.orEmpty().lowercase()
                    if (raw.contains("invalid login credentials")) {
                        // Аккаунт мог быть создан в старой версии приложения с локальным паролем:
                        // проверяем локальный хеш и создаём аккаунт Supabase с тем же email/паролем.
                        val legacyOk = runCatching { repo.verifyLocalPassword(normalized, password) }.getOrDefault(false)
                        if (legacyOk) {
                            val created = runCatching { SupabaseAuth.signUp(normalized, password) }.getOrNull()
                            if (created != null && isDuplicateSignup(created)) {
                                authError = "Аккаунт с этой почтой уже есть в Supabase, но пароль не подошёл. Восстановите пароль."
                                return@launch
                            }
                            val supa = SupabaseAuth.currentUser()
                            if (SupabaseAuth.isSignedIn() && supa != null) {
                                adoptSupabaseUser(normalized, supa.id)
                                return@launch
                            }
                            if (created != null) {
                                pendingEmail = normalized
                                repo.setPendingEmail(normalized)
                                authInfo = "Данные локального аккаунта сохранены. Чтобы войти, подтвердите почту: откройте письмо на этом телефоне и нажмите ссылку."
                                return@launch
                            }
                        }
                    }
                    throw e
                }
                val supa = SupabaseAuth.currentUser()
                if (supa != null) {
                    adoptSupabaseUser(normalized, supa.id)
                } else {
                    authError = "Не удалось войти: Supabase не вернул пользователя"
                }
            } catch (e: Exception) {
                val raw = e.message.orEmpty().lowercase()
                if (raw.contains("email not confirmed")) {
                    pendingEmail = normalized
                    repo.setPendingEmail(normalized)
                    authInfo = "Почта ещё не подтверждена. Откройте ссылку из письма на этом телефоне или запросите письмо повторно."
                } else {
                    authError = SupabaseAuth.authMessage(e)
                }
            } finally {
                authLoading = false
            }
        }
    }

    fun register(email: String, password: String) {
        if (authLoading) return
        authError = null
        authInfo = null
        val normalized = try {
            repo.normalizeEmailOrThrow(email)
        } catch (e: Exception) {
            authError = e.message
            return
        }
        try {
            repo.validatePassword(password, normalized)
        } catch (e: Exception) {
            authError = e.message
            return
        }
        if (!SupabaseAuth.isConfigured) {
            authLoading = true
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val u = repo.registerLocal(normalized, password)
                    handledSessionUserId = null
                    user = u
                    loadAllInternal(u)
                } catch (e: Exception) {
                    authError = e.message ?: "Не удалось зарегистрироваться"
                } finally {
                    authLoading = false
                }
            }
            return
        }
        // Новая регистрация другого адреса сбрасывает пометку «запрошен сброс пароля»,
        // иначе ссылка подтверждения была бы принята за recovery-ссылку.
        if (repo.pendingRecoveryEmail()?.let { it != normalized } == true) repo.clearPendingRecovery()
        authLoading = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val created = SupabaseAuth.signUp(normalized, password)
                if (created != null && isDuplicateSignup(created)) {
                    authError = "Аккаунт с такой почтой уже есть — войдите или восстановите пароль"
                    return@launch
                }
                val supa = SupabaseAuth.currentUser()
                if (SupabaseAuth.isSignedIn() && supa != null) {
                    // Подтверждение почты отключено в проекте Supabase — входим сразу.
                    adoptSupabaseUser(normalized, supa.id)
                    message = "Аккаунт создан"
                } else {
                    pendingEmail = normalized
                    repo.setPendingEmail(normalized)
                    message = "Письмо для подтверждения отправлено на $normalized"
                }
            } catch (e: Exception) {
                authError = SupabaseAuth.authMessage(e)
            } finally {
                authLoading = false
            }
        }
    }

    /** Повторная отправка письма подтверждения регистрации. */
    fun resendConfirmation() {
        if (authLoading) return
        val email = pendingEmail.ifBlank { repo.pendingEmail() }
        if (email.isBlank()) {
            authError = "Не найден email для подтверждения"
            return
        }
        if (!SupabaseAuth.isConfigured) {
            authError = "Подтверждение через почту доступно только с подключённым Supabase"
            return
        }
        authLoading = true
        authError = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                SupabaseAuth.resendConfirmation(email)
                authInfo = "Письмо подтверждения отправлено повторно на $email"
                message = authInfo
            } catch (e: Exception) {
                authError = SupabaseAuth.authMessage(e)
            } finally {
                authLoading = false
            }
        }
    }

    /** Необязательный путь: если в письме есть 6-значный код (не только ссылка). */
    fun verifyEmailCode(code: String) {
        if (authLoading) return
        val email = pendingEmail.ifBlank { repo.pendingEmail() }
        val normalizedCode = code.trim()
        if (email.isBlank()) {
            authError = "Не найден email для подтверждения"
            return
        }
        if (normalizedCode.length != 6 || normalizedCode.any { !it.isDigit() }) {
            authError = "Введите шестизначный код из письма"
            return
        }
        if (!SupabaseAuth.isConfigured) {
            authError = "Подтверждение через почту доступно только с подключённым Supabase"
            return
        }
        authLoading = true
        authError = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                SupabaseAuth.verifyEmailCode(OtpType.Email.EMAIL, email, normalizedCode)
                val supa = SupabaseAuth.currentUser()
                if (supa != null) {
                    adoptSupabaseUser(email, supa.id)
                } else {
                    pendingEmail = ""
                    repo.setPendingEmail(null)
                    authInfo = "Код принят. Теперь войдите с паролем."
                }
            } catch (e: Exception) {
                authError = SupabaseAuth.authMessage(e)
            } finally {
                authLoading = false
            }
        }
    }

    fun cancelVerification() {
        pendingEmail = ""
        repo.setPendingEmail(null)
        authError = null
        authInfo = null
    }

    fun requestPasswordReset(email: String) {
        if (authLoading) return
        val normalized = try {
            repo.normalizeEmailOrThrow(email)
        } catch (e: Exception) {
            authError = e.message
            return
        }
        authError = null
        passwordResetSent = false
        if (!SupabaseAuth.isConfigured) {
            authError = "Восстановление пароля доступно только с подключённым Supabase"
            return
        }
        authLoading = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                SupabaseAuth.requestPasswordReset(normalized)
                // Помечаем запрос: когда придёт deep-link с code, поймём, что это сброс пароля.
                repo.markPasswordRecovery(normalized)
                passwordResetSent = true
                authInfo = "Ссылка для сброса пароля отправлена на $normalized. Откройте письмо на этом телефоне и нажмите ссылку."
            } catch (e: Exception) {
                authError = SupabaseAuth.authMessage(e)
            } finally {
                authLoading = false
            }
        }
    }

    /** Deep-link из письма Supabase: code (PKCE) или token_hash; сброс пароля / подтверждение почты. */
    fun handleAuthIntent(intent: Intent) {
        val raw = intent.dataString ?: return
        if (raw == lastHandledAuthIntent) return
        lastHandledAuthIntent = raw
        authError = null
        val typeParam = SupabaseAuth.paramValue(raw, "type").orEmpty().lowercase()
        val hasCodeLike = !SupabaseAuth.paramValue(raw, "code").isNullOrBlank() ||
            !SupabaseAuth.paramValue(raw, "token_hash").isNullOrBlank() ||
            !SupabaseAuth.paramValue(raw, "access_token").isNullOrBlank()
        val isRecovery = SupabaseAuth.isRecoveryRedirect(raw) || SupabaseAuth.recoveryRedirectPending ||
            (hasCodeLike && repo.pendingRecoveryEmail() != null && typeParam != "signup" && typeParam != "email")
        if (isRecovery) {
            passwordResetRequested = true
            passwordResetSent = false
            handledSessionUserId = null
        }
        val redirectError = SupabaseAuth.redirectError(raw)
        if (redirectError != null) {
            authError = "Ссылка недействительна: $redirectError"
            return
        }
        SupabaseAuth.handleDeeplinks(intent)
        val tokenHash = SupabaseAuth.paramValue(raw, "token_hash")
        if (SupabaseAuth.isConfigured && !tokenHash.isNullOrBlank()) {
            val type = when {
                isRecovery -> OtpType.Email.RECOVERY
                SupabaseAuth.isEmailChangeRedirect(raw) -> OtpType.Email.EMAIL_CHANGE
                else -> OtpType.Email.SIGNUP
            }
            authLoading = true
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    SupabaseAuth.verifyEmailOtp(type, tokenHash)
                } catch (e: Exception) {
                    authError = SupabaseAuth.authMessage(e)
                } finally {
                    authLoading = false
                }
            }
        }
    }

    /** Сессия Supabase Auth: adopts пользователя после входа/подтверждения почты, кроме сценария сброса пароля. */
    private fun observeSupabaseSession() {
        val client = SupabaseAuth.clientOrNull ?: return
        viewModelScope.launch(Dispatchers.IO) {
            client.auth.sessionStatus.collect { status ->
                if (status !is SessionStatus.Authenticated) return@collect
                val supa = status.session.user ?: return@collect
                val email = supa.email.orEmpty()
                if (email.isBlank()) return@collect
                if (passwordResetRequested || SupabaseAuth.recoveryRedirectPending) {
                    handledSessionUserId = supa.id
                    return@collect
                }
                val current = user
                if (current != null && current.email.equals(email, ignoreCase = true)) {
                    handledSessionUserId = supa.id
                    return@collect
                }
                if (handledSessionUserId == supa.id && current != null) return@collect
                adoptSupabaseUser(email, supa.id)
            }
        }
    }

    fun updatePassword(password: String, confirm: String) {
        if (authLoading) return
        authError = null
        if (password != confirm) {
            authError = "Пароли не совпадают"
            return
        }
        try {
            repo.validatePassword(password, SupabaseAuth.currentUser()?.email.orEmpty())
        } catch (e: Exception) {
            authError = e.message
            return
        }
        if (!SupabaseAuth.isConfigured || !SupabaseAuth.isSignedIn()) {
            authError = "Сессия сброса пароля не активна. Запросите ссылку ещё раз и откройте её на этом телефоне."
            return
        }
        authLoading = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                SupabaseAuth.updatePassword(password)
                SupabaseAuth.clearRecoveryFlag()
                repo.clearPendingRecovery()
                passwordResetRequested = false
                val supa = SupabaseAuth.currentUser()
                val email = supa?.email.orEmpty()
                if (supa != null && email.isNotBlank()) {
                    adoptSupabaseUser(email, supa.id)
                    message = "Пароль обновлён, выполнен вход"
                } else {
                    passwordResetSent = false
                    authInfo = "Пароль обновлён. Войдите с новым паролем."
                }
            } catch (e: Exception) {
                authError = SupabaseAuth.authMessage(e)
            } finally {
                authLoading = false
            }
        }
    }

    /** Отмена сценария сброса пароля: закрываем recovery-сессию и возвращаемся ко входу. */
    fun cancelPasswordReset() {
        passwordResetRequested = false
        passwordResetSent = false
        authError = null
        authInfo = null
        SupabaseAuth.clearRecoveryFlag()
        repo.clearPendingRecovery()
        if (user == null) {
            viewModelScope.launch(Dispatchers.IO) { runCatching { SupabaseAuth.signOut() } }
        }
    }

    fun logout() {
        aiClient?.cancel()
        aiClient = null
        SyncWorker.cancel(getApplication())
        viewModelScope.launch(Dispatchers.IO) { runCatching { SupabaseAuth.signOut() } }
        repo.logout()
        repo.clearPendingRecovery()
        repo.setPendingEmail(null)
        handledSessionUserId = null
        passwordResetRequested = false
        passwordResetSent = false
        pendingEmail = ""
        SupabaseAuth.clearRecoveryFlag()
        user = null
        profile = null
        activities = emptyList()
        activitiesById = emptyMap()
        wellness = emptyList()
        races = emptyList()
        workouts = emptyList()
        workoutOutcomes = emptyMap()
        fatigue = FatigueState()
        model = AthleteModel()
        thresholdEstimate = ThresholdEstimate()
        analysis = null
        planNote = ""
        onboardingReset()
    }

    private fun onboardingReset() {
        onboarded = true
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
                // После успешной синхронизации пересобираем план: учитываем факт выполнения
                // (адаптация), сохраняя расписание, схему периодизации и якорь разгрузок.
                repo.generatePlan(u.id)
                loadAllInternal(u)
                message = "Профиль сохранён. Загружено ${result.activityCount} тренировок, план обновлён"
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
        if (syncing || periodSyncing) return
        val p = profile
        if (p == null || p.intervalsKey.isBlank()) {
            message = "Сначала укажите API-ключ intervals.icu в профиле"
            return
        }
        syncing = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = repo.sync(u.id)
                repo.generatePlan(u.id)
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

    /**
     * Загружает произвольный период (активности + wellness) из intervals.icu,
     * пересчитывает форму (CTL/ATL/TSB), пороги и пересобирает план.
     */
    fun syncPeriod(from: LocalDate, to: LocalDate) {
        val u = user ?: return
        if (syncing || periodSyncing) return
        if (from.isAfter(to)) {
            message = "Начало периода позже окончания"
            return
        }
        val p = profile
        if (p == null || p.intervalsKey.isBlank()) {
            message = "Сначала укажите API-ключ intervals.icu в профиле"
            return
        }
        periodSyncing = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = repo.syncPeriod(u.id, from, to)
                repo.generatePlan(u.id)
                loadAllInternal(u)
                val form = repo.fatigue(u.id)
                message = "Загружено ${Fmt.dateShort(from)}–${Fmt.dateShort(to)}: ${result.activityCount} тренировок, " +
                    "${result.wellnessCount} дней wellness. Форма пересчитана: CTL ${Fmt.one(form.ctl)}, TSB ${Fmt.signed(form.tsb)}"
            } catch (e: Exception) {
                repo.logError("sync-period", e.message ?: "period sync error")
                message = e.message ?: "Ошибка загрузки периода"
            } finally {
                periodSyncing = false
            }
        }
    }

    /** Применяет рассчитанные по тренировкам пороги к профилю и пересобирает план. */
    fun applyThresholdEstimate() {
        val u = user ?: return
        val p = profile ?: return
        val e = thresholdEstimate
        if (!e.hasData) {
            message = "Недостаточно данных для расчёта порогов"
            return
        }
        // Бег и велосипед применяются раздельно: отсутствие данных по одному спорту
        // не затирает его текущие пороги и не блокирует обновление второго.
        val updated = p.copy(
            thresholdPaceSec = e.paceSec ?: p.thresholdPaceSec,
            lthrRun = e.lthrRun ?: p.lthrRun,
            ftpWatts = e.ftpWatts ?: p.ftpWatts,
            lthrBike = e.lthrBike ?: p.lthrBike,
        )
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.saveProfile(updated)
                repo.generatePlan(u.id)
                loadAllInternal(u)
                val parts = ArrayList<String>()
                if (e.paceSec != null || e.lthrRun != null) {
                    parts.add(
                        "бег — темп ${updated.thresholdPaceSec?.let { Fmt.paceShort(it) } ?: "—"}, " +
                            "пульс ${updated.lthrRun ?: "—"}"
                    )
                }
                if (e.ftpWatts != null || e.lthrBike != null) {
                    parts.add(
                        "вело — FTP ${updated.ftpWatts?.let { "$it Вт" } ?: "—"}, " +
                            "пульс ${updated.lthrBike ?: "—"}"
                    )
                }
                message = "Пороги применены: ${parts.joinToString("; ")}; план пересобран"
            } catch (err: Exception) {
                message = err.message ?: "Не удалось применить пороги"
            }
        }
    }

    fun maybeAutoSync() {
        if (autoSyncAttempted) return
        autoSyncAttempted = true
        val u = user ?: return
        val p = profile ?: return
        if (p.intervalsKey.isBlank()) return
        if (repo.resyncAfterV10Needed()) {
            resyncAfterUpgrade(u)
            return
        }
        if (System.currentTimeMillis() - repo.lastSyncAt() > 6 * 3600_000L) {
            syncNow()
        }
    }

    /**
     * После обновления схемы v10 один раз перечитываем год активностей из intervals.icu,
     * чтобы гонки/тренажёры определялись по полям race/sub_type/trainer, а не по старым эвристикам.
     */
    private fun resyncAfterUpgrade(u: User) {
        if (syncing || periodSyncing) return
        syncing = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val to = LocalDate.now()
                repo.syncPeriod(u.id, to.minusDays(365), to)
                repo.generatePlan(u.id)
                loadAllInternal(u)
                repo.clearResyncAfterV10()
                message = "Данные обновлены: синхронизирован год, пороги и план пересчитаны"
            } catch (e: Exception) {
                repo.logError("sync-upgrade", e.message ?: "upgrade sync error")
                message = "Не удалось обновить данные: ${e.message ?: "ошибка синхронизации"}"
            } finally {
                syncing = false
            }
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

    /** Включает/отключает тейпер для конкретного старта; план и экран «Тейпер» пересчитываются. */
    fun setRaceTaperDisabled(id: Long, disabled: Boolean) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.setRaceTaperDisabled(u.id, id, disabled)
                repo.generatePlan(u.id)
                loadAllInternal(u)
                message = if (disabled) {
                    "Тейпер для старта отключён: подводка не строится"
                } else {
                    "Тейпер для старта включён"
                }
            } catch (e: Exception) {
                message = e.message ?: "Не удалось изменить настройку тейпера"
            }
        }
    }

    /** Сохраняет настраиваемые проценты объёма ступеней тейпера (4 значения: подводка 1–3 и стартовая неделя). */
    fun saveTaperPcts(pcts: List<Int>) {
        val u = user ?: return
        val p = profile ?: return
        val normalized = com.startline.app.data.parseTaperPcts(pcts.joinToString(","))
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.saveProfile(p.copy(taperPcts = com.startline.app.data.formatTaperPcts(normalized)))
                loadAllInternal(u)
                message = "Проценты тейпера сохранены: ${normalized.joinToString(", ")}%"
            } catch (e: Exception) {
                message = e.message ?: "Не удалось сохранить проценты тейпера"
            }
        }
    }

    /** Локальное удаление загруженной тренировки (скрывается и не возвращается синхронизацией). */
    fun deleteActivity(activityId: String) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.deleteActivity(u.id, activityId)
                closeActivity()
                loadAllInternal(u)
                message = "Тренировка удалена в приложении (в intervals.icu не изменена)"
            } catch (e: Exception) {
                message = e.message ?: "Не удалось удалить тренировку"
            }
        }
    }

    /** Ручной RPE тренировки (1–10, null — вернуть значение из intervals.icu). */
    fun setManualRpe(activityId: String, rpe: Int?) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val warning = repo.setManualRpe(u.id, activityId, rpe)
                loadAllInternal(u)
                message = warning ?: if (rpe != null) "RPE $rpe сохранён" else "RPE сброшен к значению intervals.icu"
            } catch (e: Exception) {
                message = e.message ?: "Не удалось сохранить RPE"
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

    /** Пропуск тренировки: причина + перенос на другой день или игнорирование. */
    fun resolveMissedWorkout(
        workoutId: Long,
        reason: MissedReason,
        action: MissedAction,
        movedTo: LocalDate? = null,
    ) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.resolveMissedWorkout(u.id, workoutId, reason, action, movedTo)
                loadAllInternal(u)
                message = when (action) {
                    MissedAction.RESCHEDULED ->
                        "Тренировка перенесена на ${movedTo?.let { Fmt.dateFull(it) } ?: "другой день"}"
                    MissedAction.IGNORED ->
                        "Пропуск отмечен: ${reason.label.lowercase()} — план пересобран без снижения за пропуск"
                }
            } catch (e: Exception) {
                message = e.message ?: "Не удалось сохранить причину пропуска"
            }
        }
    }

    /** Отменяет решение по пропущенной тренировке (и удаляет созданную переносом копию). */
    fun clearWorkoutOutcome(workoutId: Long) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.clearWorkoutOutcome(u.id, workoutId)
                loadAllInternal(u)
                message = "Отметка о пропуске снята, план пересобран"
            } catch (e: Exception) {
                message = e.message ?: "Не удалось снять отметку"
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
                loadAllInternal(u)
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

    /**
     * Галочка «Учитывать в расчётах»: при включении сразу загружает отрезки активности
     * из intervals.icu и сохраняет глубокий разбор (ровный бег / явные интервалы).
     */
    fun setIncludeInCalc(activityId: String, include: Boolean) {
        val u = user ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repo.setIncludeInCalc(u.id, activityId, include)
                if (!include) {
                    loadAllInternal(u)
                    message = "Тренировка исключена из расчёта порогов"
                    return@launch
                }
                var analysisError: String? = null
                val summary = try {
                    repo.refreshActivityAnalysis(u.id, activityId)
                } catch (e: Exception) {
                    analysisError = e.message
                    repo.logError("intervals-analysis", e.message ?: "analysis error")
                    null
                }
                loadAllInternal(u)
                val activity = repo.activity(u.id, activityId)
                val looksIntervals = activity?.let { IntervalSessions.looksLikeIntervals(it) } == true
                message = when {
                    summary?.structured == true -> {
                        val rest = if (summary.restCount > 0) {
                            ", отдых ${summary.restCount}×${WorkoutDetails.durationLabel(summary.restSec)}"
                        } else {
                            ""
                        }
                        "Включено в расчёты: интервалы ${summary.reps}×${WorkoutDetails.durationLabel(summary.repSec)}$rest — по рабочим отрезкам и RPE"
                    }
                    looksIntervals ->
                        "Тренировка включена, но intervals.icu не вернул рабочие отрезки" +
                            (analysisError?.let { " ($it)" } ?: "") +
                            " — в расчёте порогов не участвует"
                    analysisError != null && summary == null ->
                        "Тренировка включена в расчёты, но разбор не загрузился ($analysisError) — пока как ровная (гонка)"
                    else -> "Тренировка включена в расчёты как ровная (как гонка)"
                }
            } catch (e: Exception) {
                message = e.message ?: "Не удалось изменить участие в расчётах"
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
            val thresholds = repo.thresholdEstimate(u.id, today)
            val wks = repo.workouts(u.id)
            val outcomes = repo.workoutOutcomes(u.id).associateBy { it.workoutId }
            val a = repo.analysis(u.id)
            val connections = repo.watchConnections()
            val currentUser = repo.currentUser() ?: u

            user = currentUser
            planNote = repo.planNote(u.id)
            profile = p
            activities = acts
            activitiesById = acts.associateBy { it.id }
            wellness = w
            races = r
            workouts = wks
            workoutOutcomes = outcomes
            fatigue = fat
            model = mod
            thresholdEstimate = thresholds
            analysis = a
            lastSyncAt = repo.lastSyncAt()
            athleteName = repo.athleteName()
            taperPlan = TaperEngine.plan(r, today, p.taperPercentages())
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
