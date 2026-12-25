package com.startline.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.startline.app.AppViewModel
import com.startline.app.data.Repository

/**
 * Вход и регистрация через Supabase Auth (как в online-challenges):
 *  - вход по email/паролю, регистрация с подтверждением почты по ссылке из письма;
 *  - «Забыли пароль?» — ссылка для сброса, открывается на том же телефоне;
 *  - deep-link com.startline.app://auth?code=… (PKCE) или token_hash обрабатывает MainActivity/VM.
 * Если Supabase не настроен в сборке — локальный вход без почты (fallback).
 */
@Composable
fun AuthScreen(vm: AppViewModel) {
    val inReset = vm.passwordResetRequested
    val verifyEmail = vm.pendingEmail

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF131C24), Bg, Bg)
                )
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(48.dp))
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Lime),
                contentAlignment = Alignment.Center,
            ) {
                Text("SL", style = MaterialTheme.typography.titleLarge, color = Bg, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "STARTLINE",
                style = MaterialTheme.typography.displaySmall,
                color = TextPrimary,
                letterSpacing = 2.sp,
            )
            Text(
                "План тренировок для бега и велосипеда",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(30.dp))

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = SurfaceDark,
                border = androidx.compose.foundation.BorderStroke(1.dp, Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    when {
                        inReset -> ResetPasswordCard(vm)
                        verifyEmail.isNotBlank() -> VerifyEmailCard(vm, verifyEmail)
                        else -> SignInCard(vm)
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            Text(
                if (vm.supabaseEnabled) {
                    "Аккаунт и подтверждение почты — через Supabase Auth. Профиль, планы и ключи " +
                        "хранятся локально на устройстве; API-ключи шифруются через Android Keystore."
                } else {
                    "Локальный режим: Supabase не настроен в сборке, поэтому вход и регистрация " +
                        "работают без почты. Пароль хранится только в виде хеша."
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "intervals.icu подключается в профиле: нужен только API-ключ.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun SignInCard(vm: AppViewModel) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var forgotMode by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    val loading = vm.authLoading
    val error = localError ?: vm.authError

    fun resetMessages() {
        localError = null
        vm.clearAuthError()
        vm.clearAuthInfo()
    }

    if (forgotMode) {
        Text(
            "Восстановление пароля",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Укажите email аккаунта — придёт ссылка для установки нового пароля. " +
                "Открывайте письмо на этом же телефоне: с компьютера ссылка не откроет приложение. " +
                "Если браузер покажет пустую страницу или «See Other» — нажмите ссылку на ней.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        Field(
            label = "Email",
            value = email,
            onValueChange = { email = it; resetMessages() },
            keyboardType = KeyboardType.Email,
            placeholder = "you@example.com",
        )
        if (vm.passwordResetSent) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Письмо отправлено. Откройте ссылку из него на этом телефоне — откроется экран нового пароля. " +
                    "Письмо с другого устройства не откроет приложение.",
                style = MaterialTheme.typography.bodySmall,
                color = Lime,
            )
        }
        if (error != null) {
            Spacer(Modifier.height(10.dp))
            Text(error, color = Red, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(14.dp))
        PrimaryButton(
            text = if (loading) "Отправка…" else "Отправить ссылку для сброса",
            onClick = {
                localError = null
                if (email.isBlank()) localError = "Укажите email" else vm.requestPasswordReset(email)
            },
            loading = loading,
        )
        Spacer(Modifier.height(6.dp))
        GhostButton(
            "Назад ко входу",
            onClick = {
                forgotMode = false
                password = ""
                resetMessages()
            },
            enabled = !loading,
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface2)
            .padding(4.dp),
    ) {
        ModeTab("Вход", mode == 0, Modifier.weight(1f)) {
            mode = 0
            resetMessages()
        }
        ModeTab("Регистрация", mode == 1, Modifier.weight(1f)) {
            mode = 1
            resetMessages()
        }
    }
    Spacer(Modifier.height(16.dp))
    Field(
        label = "Email",
        value = email,
        onValueChange = { email = it; resetMessages() },
        keyboardType = KeyboardType.Email,
        placeholder = "you@example.com",
    )
    Spacer(Modifier.height(10.dp))
    Field(
        label = "Пароль",
        value = password,
        onValueChange = { password = it; resetMessages() },
        keyboardType = KeyboardType.Password,
        password = true,
        placeholder = "не короче ${Repository.MIN_PASSWORD_LENGTH} символов",
    )
    if (mode == 1) {
        Spacer(Modifier.height(10.dp))
        Field(
            label = "Повторите пароль",
            value = confirm,
            onValueChange = { confirm = it; resetMessages() },
            keyboardType = KeyboardType.Password,
            password = true,
        )
    }
    if (error != null) {
        Spacer(Modifier.height(12.dp))
        Text(error, color = Red, style = MaterialTheme.typography.bodySmall)
    }
    if (vm.authInfo != null) {
        Spacer(Modifier.height(12.dp))
        Text(vm.authInfo!!, color = Lime, style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(16.dp))
    PrimaryButton(
        text = if (mode == 0) "Войти" else "Создать аккаунт",
        onClick = {
            localError = null
            if (email.isBlank() || password.isBlank()) {
                localError = "Заполните email и пароль"
                return@PrimaryButton
            }
            if (mode == 1) {
                if (password != confirm) {
                    localError = "Пароли не совпадают"
                    return@PrimaryButton
                }
                if (password.length < Repository.MIN_PASSWORD_LENGTH) {
                    localError = "Пароль должен быть не короче ${Repository.MIN_PASSWORD_LENGTH} символов"
                    return@PrimaryButton
                }
                vm.register(email, password)
            } else {
                vm.login(email, password)
            }
        },
        loading = loading,
    )
    if (mode == 0) {
        Spacer(Modifier.height(4.dp))
        GhostButton(
            "Забыли пароль?",
            onClick = {
                forgotMode = true
                password = ""
                resetMessages()
            },
            enabled = !loading,
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        Spacer(Modifier.height(10.dp))
        Text(
            if (vm.supabaseEnabled) {
                "После регистрации на email придёт письмо со ссылкой подтверждения. Откройте его " +
                    "на этом телефоне. Требования к паролю: минимум ${Repository.MIN_PASSWORD_LENGTH} символов."
            } else {
                "Локальная регистрация без подтверждения почты."
            },
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )
    }
}

@Composable
private fun VerifyEmailCard(vm: AppViewModel, email: String) {
    var code by rememberSaveable { mutableStateOf("") }
    val loading = vm.authLoading
    val error = vm.authError

    Text(
        "Подтвердите email",
        style = MaterialTheme.typography.titleMedium,
        color = TextPrimary,
    )
    Spacer(Modifier.height(6.dp))
    Text(
        "Мы отправили письмо на $email.",
        style = MaterialTheme.typography.bodyMedium,
        color = TextPrimary,
    )
    Spacer(Modifier.height(6.dp))
    Text(
        if (vm.supabaseEnabled) {
            "Откройте письмо на этом же телефоне и нажмите ссылку подтверждения — приложение откроется " +
                "автоматически. С компьютера ссылка не откроет приложение. Если браузер покажет пустую " +
                "страницу или «See Other» — нажмите ссылку на ней. Если в письме есть 6-значный код, " +
                "введите его ниже."
        } else {
            "Подтверждение почты доступно только с подключённым Supabase."
        },
        style = MaterialTheme.typography.bodySmall,
        color = TextSecondary,
    )
    Spacer(Modifier.height(12.dp))
    Field(
        label = "Код из письма (если есть)",
        value = code,
        onValueChange = { code = it.filter { c -> c.isDigit() }.take(6) },
        keyboardType = KeyboardType.Number,
        placeholder = "6 цифр",
        enabled = !loading && vm.supabaseEnabled,
    )
    if (error != null) {
        Spacer(Modifier.height(10.dp))
        Text(error, color = Red, style = MaterialTheme.typography.bodySmall)
    }
    if (vm.authInfo != null) {
        Spacer(Modifier.height(10.dp))
        Text(vm.authInfo!!, color = Lime, style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(14.dp))
    PrimaryButton(
        text = if (loading) "Подождите…" else "Подтвердить код",
        onClick = { vm.verifyEmailCode(code) },
        enabled = code.length == 6 && vm.supabaseEnabled,
        loading = loading,
    )
    Spacer(Modifier.height(4.dp))
    GhostButton(
        "Отправить письмо повторно",
        onClick = { vm.resendConfirmation() },
        enabled = !loading,
        modifier = Modifier.fillMaxWidth(),
    )
    GhostButton(
        "Я подтвердил(а) почту — ко входу",
        onClick = {
            vm.clearAuthError()
            vm.clearAuthInfo()
            vm.cancelVerification()
        },
        enabled = !loading,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ResetPasswordCard(vm: AppViewModel) {
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    val loading = vm.authLoading
    val error = localError ?: vm.authError

    Text(
        "Новый пароль",
        style = MaterialTheme.typography.titleMedium,
        color = TextPrimary,
    )
    Spacer(Modifier.height(4.dp))
    Text(
        "Ссылка из письма подтверждена. Придумайте новый пароль (не короче " +
            "${Repository.MIN_PASSWORD_LENGTH} символов) — после сохранения вы войдёте в аккаунт.",
        style = MaterialTheme.typography.bodySmall,
        color = TextSecondary,
    )
    Spacer(Modifier.height(12.dp))
    Field(
        label = "Новый пароль",
        value = password,
        onValueChange = { password = it; localError = null; vm.clearAuthError() },
        keyboardType = KeyboardType.Password,
        password = true,
        placeholder = "не короче ${Repository.MIN_PASSWORD_LENGTH} символов",
    )
    Spacer(Modifier.height(10.dp))
    Field(
        label = "Повторите пароль",
        value = confirm,
        onValueChange = { confirm = it; localError = null; vm.clearAuthError() },
        keyboardType = KeyboardType.Password,
        password = true,
    )
    if (vm.authInfo != null) {
        Spacer(Modifier.height(10.dp))
        Text(vm.authInfo!!, color = Lime, style = MaterialTheme.typography.bodySmall)
    }
    if (error != null) {
        Spacer(Modifier.height(10.dp))
        Text(error, color = Red, style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(14.dp))
    PrimaryButton(
        text = if (loading) "Сохранение…" else "Сохранить пароль",
        onClick = {
            localError = null
            if (password.isBlank()) {
                localError = "Введите новый пароль"
                return@PrimaryButton
            }
            if (password != confirm) {
                localError = "Пароли не совпадают"
                return@PrimaryButton
            }
            if (password.length < Repository.MIN_PASSWORD_LENGTH) {
                localError = "Пароль должен быть не короче ${Repository.MIN_PASSWORD_LENGTH} символов"
                return@PrimaryButton
            }
            vm.updatePassword(password, confirm)
        },
        loading = loading,
    )
    Spacer(Modifier.height(6.dp))
    GhostButton(
        "Отмена — ко входу",
        onClick = {
            password = ""
            confirm = ""
            localError = null
            vm.cancelPasswordReset()
        },
        enabled = !loading,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ModeTab(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) Lime else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) Bg else TextSecondary,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
