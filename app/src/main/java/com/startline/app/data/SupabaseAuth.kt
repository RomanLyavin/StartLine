package com.startline.app.data

import android.content.Intent
import com.startline.app.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.handleDeeplinks
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.createSupabaseClient
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLDecoder
import java.util.Locale

/**
 * Supabase Auth поверх Publishable/anon key (та же схема, что в online-challenges и puls-cen).
 * Письма (подтверждение почты, сброс пароля) отправляет Supabase — SMTP в приложении не настраивается.
 * Секретные ключи (service_role) в приложение не попадают.
 */
object SupabaseAuth {
    const val SCHEME = "com.startline.app"
    const val HOST = "auth"
    const val REDIRECT_URL = "$SCHEME://$HOST"

    val isConfigured: Boolean
        get() = BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()

    val client: SupabaseClient by lazy {
        createSupabaseClient(
            supabaseUrl = BuildConfig.SUPABASE_URL,
            supabaseKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY,
        ) {
            install(Auth) {
                scheme = SCHEME
                host = HOST
                flowType = FlowType.PKCE
                alwaysAutoRefresh = true
                autoLoadFromStorage = true
                autoSaveToStorage = true
            }
        }
    }

    val clientOrNull: SupabaseClient?
        get() = if (isConfigured) runCatching { client }.getOrNull() else null

    /** Флаг «ссылка сброса пароля»: выставляется до создания ViewModel, чтобы сессия не перезаписала его. */
    @Volatile
    var recoveryRedirectPending: Boolean = false
        private set

    fun prepare(intent: Intent) {
        if (isRecoveryRedirect(intent.dataString)) recoveryRedirectPending = true
    }

    fun clearRecoveryFlag() {
        recoveryRedirectPending = false
    }

    fun currentUser(): UserInfo? = clientOrNull?.auth?.currentUserOrNull()

    fun currentUserId(): String? = currentUser()?.id

    fun isSignedIn(): Boolean = clientOrNull?.auth?.currentSessionOrNull() != null

    suspend fun signUp(email: String, password: String): UserInfo? =
        client.auth.signUpWith(Email, redirectUrl = REDIRECT_URL) {
            this.email = email
            this.password = password
        }

    suspend fun signIn(email: String, password: String) {
        client.auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
    }

    suspend fun resendConfirmation(email: String) {
        client.auth.resendEmail(OtpType.Email.SIGNUP, email)
    }

    suspend fun requestPasswordReset(email: String) {
        client.auth.resetPasswordForEmail(email, redirectUrl = REDIRECT_URL)
    }

    suspend fun updatePassword(password: String) {
        client.auth.updateUser { this.password = password }
    }

    suspend fun verifyEmailCode(type: OtpType.Email, email: String, code: String) {
        client.auth.verifyEmailOtp(type = type, email = email, token = code.trim())
    }

    /** Поддержка писем с token_hash, когда ссылка ведёт сразу в приложение. */
    suspend fun verifyEmailOtp(type: OtpType.Email, tokenHash: String) {
        client.auth.verifyEmailOtp(type, tokenHash)
    }

    suspend fun signOut() {
        clientOrNull?.auth?.signOut()
    }

    fun handleDeeplinks(intent: Intent) {
        prepare(intent)
        clientOrNull?.handleDeeplinks(intent)
    }

    /** Ждёт появления авторизованной сессии после обработки deep-link (PKCE-обмен идёт в SDK). */
    suspend fun awaitAuthenticatedUser(timeoutMs: Long = 7000L): UserInfo? {
        currentUser()?.let { return it }
        val c = clientOrNull ?: return null
        return withTimeoutOrNull(timeoutMs) {
            c.auth.sessionStatus.filterIsInstance<SessionStatus.Authenticated>().first().session.user
        }
    }

    /** Ссылка смены email (на будущее — в StartLine смена email пока не вынесена в UI). */
    fun isEmailChangeRedirect(raw: String?): Boolean = isType(raw, "email_change")

    /** Ссылка сброса пароля приходит с type=recovery в query или фрагменте. */
    fun isRecoveryRedirect(raw: String?): Boolean = isType(raw, "recovery")

    private fun isType(raw: String?, type: String): Boolean =
        paramValue(raw, "type").equals(type, ignoreCase = true)

    /** Читает параметр из query или фрагмента — Supabase использует оба варианта. */
    fun paramValue(raw: String?, key: String): String? {
        if (raw.isNullOrBlank()) return null
        val regex = Regex("(?:[?&#]|^)" + Regex.escape(key) + "=([^&#]+)")
        val value = regex.find(raw)?.groupValues?.getOrNull(1) ?: return null
        return runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
    }

    fun redirectError(raw: String?): String? =
        paramValue(raw, "error_description") ?: paramValue(raw, "error")

    fun authMessage(error: Throwable): String {
        val msg = error.message.orEmpty()
        val lower = msg.lowercase(Locale.ROOT)
        return when {
            lower.contains("invalid login credentials") -> "Неверный email или пароль"
            lower.contains("email not confirmed") ->
                "Почта ещё не подтверждена — откройте ссылку из письма на этом телефоне или запросите письмо повторно"
            lower.contains("user already registered") || lower.contains("already been registered") ->
                "Аккаунт с такой почтой уже есть — войдите или восстановите пароль"
            lower.contains("email link is invalid") || lower.contains("invalid or has expired") ||
                lower.contains("otp_expired") ->
                "Ссылка недействительна или истекла — запросите письмо ещё раз"
            lower.contains("over_email_send_rate_limit") || lower.contains("for security purposes") ||
                lower.contains("rate limit") ->
                "Слишком часто. Подождите немного и попробуйте снова"
            lower.contains("email address") && lower.contains("is invalid") ->
                "Supabase не принимает такой адрес почты — укажите действующий email"
            lower.contains("unable to resolve host") || lower.contains("failed to connect") ||
                lower.contains("timeout") || lower.contains("network") ->
                "Нет связи с сервером авторизации. Проверьте интернет и повторите"
            lower.contains("password should be") ->
                "Пароль слишком короткий — минимум 8 символов"
            msg.isBlank() -> "Не удалось выполнить запрос. Попробуйте ещё раз"
            else -> msg.replace(Regex("[\\r\\n]+"), " ").take(200)
        }
    }
}
