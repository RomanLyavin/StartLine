package com.startline.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.startline.app.AppViewModel
import com.startline.app.data.DEFAULT_TAPER_PCTS
import com.startline.app.data.WatchConnection

/** Экран подводки к соревнованию (тейпера). */
@Composable
fun TaperScreen(vm: AppViewModel, onBack: (() -> Unit)? = null, onOpenCalendar: () -> Unit = {}) {
    val plan = vm.taperPlan
    val profile = vm.profile
    val customPcts = profile?.taperPercentages() ?: DEFAULT_TAPER_PCTS
    // Поля процентов сбрасываются к сохранённым значениям после сохранения/восстановления настроек.
    var pct1 by remember(profile?.taperPcts) { mutableStateOf(customPcts.getOrElse(0) { 80 }.toString()) }
    var pct2 by remember(profile?.taperPcts) { mutableStateOf(customPcts.getOrElse(1) { 60 }.toString()) }
    var pct3 by remember(profile?.taperPcts) { mutableStateOf(customPcts.getOrElse(2) { 40 }.toString()) }
    var pct4 by remember(profile?.taperPcts) { mutableStateOf(customPcts.getOrElse(3) { 30 }.toString()) }
    val pctInputs = listOf(pct1, pct2, pct3, pct4).map { it.toIntOrNull() }
    val pctValid = pctInputs.all { it != null && it in 5..100 }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        ScreenHeader(
            title = "Тейпер",
            subtitle = "Подводка к соревнованию",
            actions = {
                if (onBack != null) IconAction(Icons.AutoMirrored.Filled.ArrowBack, "Назад", onBack)
            },
        )
        CardBox {
            Text(
                if (plan.hasRace) "Ближайший старт" else "Нет запланированных стартов",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                plan.recommendation,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            if (plan.daysLeft != null) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("${plan.daysLeft} дн. до старта", Lime, solid = true)
                    plan.current?.let { Pill(it.phase, Cyan) }
                }
            }
            if (!plan.hasRace) {
                Spacer(Modifier.height(8.dp))
                GhostButton("Открыть календарь стартов", onClick = onOpenCalendar)
            }
        }
        Spacer(Modifier.height(12.dp))
        CardBox {
            SectionLabel("Настройка тейпера")
            Spacer(Modifier.height(4.dp))
            Text(
                "Проценты объёма ступеней подводки (от 5 до 100% обычного объёма). День старта всегда без " +
                    "тренировочной нагрузки. Отключить тейпер для отдельного старта можно в календаре — " +
                    "кнопкой с таймером в карточке старта.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(
                    "Подводка 1, %", pct1,
                    { pct1 = it.filter { c -> c.isDigit() }.take(3) },
                    Modifier.weight(1f), keyboardType = KeyboardType.Number,
                )
                Field(
                    "Подводка 2, %", pct2,
                    { pct2 = it.filter { c -> c.isDigit() }.take(3) },
                    Modifier.weight(1f), keyboardType = KeyboardType.Number,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(
                    "Подводка 3, %", pct3,
                    { pct3 = it.filter { c -> c.isDigit() }.take(3) },
                    Modifier.weight(1f), keyboardType = KeyboardType.Number,
                )
                Field(
                    "Стартовая неделя, %", pct4,
                    { pct4 = it.filter { c -> c.isDigit() }.take(3) },
                    Modifier.weight(1f), keyboardType = KeyboardType.Number,
                )
            }
            Spacer(Modifier.height(8.dp))
            if (!pctValid) {
                Text(
                    "Введите целые числа от 5 до 100 во все поля.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Orange,
                )
                Spacer(Modifier.height(6.dp))
            }
            PrimaryButton(
                "Сохранить проценты",
                onClick = { if (pctValid) vm.saveTaperPcts(pctInputs.map { it!! }) },
                enabled = pctValid,
            )
        }
        Spacer(Modifier.height(20.dp))
        SectionLabel("Ступени подводки")
        Spacer(Modifier.height(8.dp))
        plan.steps.forEach { step ->
            CardBox(modifier = Modifier.padding(bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        step.phase,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (plan.current?.phase == step.phase) Lime else TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Pill("${step.volumePct}% объёма", if (step.volumePct <= 40) Orange else Lime)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Дни ${step.fromDay}–${if (step.toDay == Long.MAX_VALUE) "∞" else step.toDay.toString()} · ${step.intensity}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Cyan,
                )
                Spacer(Modifier.height(6.dp))
                Text(step.note, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Экран OAuth-подключения часов. */
@Composable
fun WatchConnectionsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        ScreenHeader(
            title = "Часы",
            subtitle = "OAuth-подключение производителей",
            actions = { IconAction(Icons.AutoMirrored.Filled.ArrowBack, "Назад", onBack) },
        )
        Text(
            "Подключите часы, чтобы синхронизировать тренировки. Авторизация открывается в браузере; " +
                "токены хранятся в зашифрованном виде на устройстве.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )
        Spacer(Modifier.height(16.dp))
        vm.watchConnections.forEach { connection ->
            WatchConnectionCard(
                connection = connection,
                configured = vm.watchConfigured(connection.provider),
                error = vm.watchErrors[connection.provider.key],
                onConnect = {
                    val url = vm.watchAuthUrl(connection.provider)
                    if (url != null) {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        runCatching { context.startActivity(intent) }
                    }
                },
                onDisconnect = { vm.disconnectWatch(connection.provider) },
                onSync = { vm.syncWatch(connection.provider) },
            )
            Spacer(Modifier.height(10.dp))
        }
        Text(
            "Провайдеры подключаются через OAuth 2.0. Пока для производителя не зарегистрировано OAuth-приложение " +
                "(файл watch.properties), кнопка подключения недоступна. Данные из часов также можно получать " +
                "через intervals.icu — он уже поддерживается.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun WatchConnectionCard(
    connection: WatchConnection,
    configured: Boolean,
    error: String?,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSync: () -> Unit,
) {
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                connection.provider.label,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Pill(
                if (connection.connected) "Подключены" else "Не подключены",
                if (connection.connected) Lime else TextSecondary,
                solid = connection.connected,
            )
        }
        if (connection.connected) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Дата подключения: ${connection.connectedDate}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Последняя ошибка: $error",
                style = MaterialTheme.typography.labelSmall,
                color = Orange,
            )
        }
        Spacer(Modifier.height(8.dp))
        if (connection.connected) {
            GhostButton("Загрузить тренировки", onClick = onSync)
            Spacer(Modifier.height(8.dp))
            GhostButton("Отключить", onClick = onDisconnect)
        } else if (configured) {
            androidx.compose.material3.Button(
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = Surface3,
                    contentColor = TextPrimary,
                ),
            ) {
                Text("Подключить", style = MaterialTheme.typography.labelLarge)
            }
        } else {
            Text(
                "OAuth-приложение производителя не настроено — подключение недоступно.",
                style = MaterialTheme.typography.labelSmall,
                color = Orange,
            )
        }
    }
}
