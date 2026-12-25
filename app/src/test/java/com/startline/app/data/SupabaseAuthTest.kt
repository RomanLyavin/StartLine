package com.startline.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Чистые хелперы Supabase Auth: разбор deep-link параметров и тексты ошибок. */
class SupabaseAuthTest {

    @Test
    fun redirectUsesStartLineSchemeAndAuthHost() {
        assertEquals("com.startline.app", SupabaseAuth.SCHEME)
        assertEquals("auth", SupabaseAuth.HOST)
        assertEquals("com.startline.app://auth", SupabaseAuth.REDIRECT_URL)
    }

    @Test
    fun paramValueReadsQueryAndFragment() {
        assertEquals("abc123", SupabaseAuth.paramValue("com.startline.app://auth?code=abc123", "code"))
        assertEquals(
            "recovery",
            SupabaseAuth.paramValue("com.startline.app://auth?code=abc123&type=recovery", "type"),
        )
        assertEquals(
            "tok",
            SupabaseAuth.paramValue("com.startline.app://auth#access_token=tok&type=recovery", "access_token"),
        )
        assertEquals(
            "Email+link+is+invalid",
            SupabaseAuth.paramValue("com.startline.app://auth?error_description=Email%2Blink%2Bis%2Binvalid", "error_description"),
        )
        assertNull(SupabaseAuth.paramValue("com.startline.app://auth?code=abc", "type"))
        assertNull(SupabaseAuth.paramValue(null, "code"))
        assertNull(SupabaseAuth.paramValue("", "code"))
        // Префикс ключа не должен ложно совпадать (code_verifier ≠ code).
        assertNull(SupabaseAuth.paramValue("com.startline.app://auth?code_verifier=v", "code"))
    }

    @Test
    fun recoveryAndEmailChangeFlags() {
        assertTrue(SupabaseAuth.isRecoveryRedirect("com.startline.app://auth?type=recovery&token_hash=abc"))
        assertTrue(SupabaseAuth.isRecoveryRedirect("com.startline.app://auth#access_token=tok&type=recovery"))
        assertTrue(SupabaseAuth.isRecoveryRedirect("com.startline.app://auth?type=Recovery"))
        // Обычное подтверждение регистрации / вход по PKCE — не recovery.
        assertFalse(SupabaseAuth.isRecoveryRedirect("com.startline.app://auth?code=abc123"))
        assertFalse(SupabaseAuth.isRecoveryRedirect("com.startline.app://auth?type=signup&token_hash=abc"))
        assertFalse(SupabaseAuth.isRecoveryRedirect(null))
        assertTrue(SupabaseAuth.isEmailChangeRedirect("com.startline.app://auth?type=email_change"))
        assertFalse(SupabaseAuth.isEmailChangeRedirect("com.startline.app://auth?type=recovery"))
    }

    @Test
    fun redirectErrorExtractsDescriptionOrCode() {
        assertEquals(
            "Email link is invalid or has expired",
            SupabaseAuth.redirectError("com.startline.app://auth?error=access_denied&error_description=Email%20link%20is%20invalid%20or%20has%20expired"),
        )
        assertEquals("access_denied", SupabaseAuth.redirectError("com.startline.app://auth?error=access_denied"))
        assertNull(SupabaseAuth.redirectError("com.startline.app://auth?code=ok"))
        assertNull(SupabaseAuth.redirectError(null))
    }

    @Test
    fun authMessagesAreUserFriendlyAndCoverCommonErrors() {
        assertTrue(SupabaseAuth.authMessage(Throwable("Invalid login credentials")).contains("Неверный email или пароль"))
        assertTrue(SupabaseAuth.authMessage(Throwable("Email not confirmed")).contains("не подтверждена"))
        assertTrue(SupabaseAuth.authMessage(Throwable("User already registered")).contains("уже есть"))
        assertTrue(SupabaseAuth.authMessage(Throwable("Request rate limit reached")).contains("Слишком часто"))
        assertTrue(SupabaseAuth.authMessage(Throwable("Unable to resolve host api.supabase.co")).contains("Нет связи"))
        assertTrue(SupabaseAuth.authMessage(Throwable("Password should be at least 6 characters")).contains("минимум 8 символов"))
        assertTrue(SupabaseAuth.authMessage(Throwable("Email address \"x@example.com\" is invalid")).contains("не принимает такой адрес почты"))
        assertTrue(SupabaseAuth.authMessage(Throwable("Email link is invalid or has expired")).contains("Ссылка недействительна или истекла"))
        assertTrue(SupabaseAuth.authMessage(Throwable("{\"code\":403,\"error_code\":\"otp_expired\",\"msg\":\"Email link is invalid or has expired\"}")).contains("Ссылка недействительна или истекла"))
        assertTrue(SupabaseAuth.authMessage(Throwable("Email not confirmed")).contains("откройте ссылку из письма"))
        assertEquals("Не удалось выполнить запрос. Попробуйте ещё раз", SupabaseAuth.authMessage(Throwable("")))
        // Переводы строк из ответа сервера не попадают в UI как есть.
        val multi = SupabaseAuth.authMessage(Throwable("Something\nweird\r\nhappened"))
        assertFalse(multi.contains("\n"))
        assertTrue(multi.contains("Something weird happened"))
    }
}
