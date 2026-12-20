package com.startline.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.startline.app.AppViewModel
import com.startline.app.ai.AiCatalog
import com.startline.app.ai.AiModelPreset
import com.startline.app.ai.AiProvider
import com.startline.app.ai.AiTier
import com.startline.app.data.Profile
import com.startline.app.ui.AppLinks
import com.startline.app.ui.Border
import com.startline.app.ui.CardBox
import com.startline.app.ui.Cyan
import com.startline.app.ui.Field
import com.startline.app.ui.GhostButton
import com.startline.app.ui.IconAction
import com.startline.app.ui.Lime
import com.startline.app.ui.LoadingBlock
import com.startline.app.ui.Orange
import com.startline.app.ui.Pill
import com.startline.app.ui.PrimaryButton
import com.startline.app.ui.ScreenHeader
import com.startline.app.ui.SectionLabel
import com.startline.app.ui.SelectChip
import com.startline.app.ui.Surface2
import com.startline.app.ui.TextPrimary
import com.startline.app.ui.TextSecondary

private const val MAX_VISIBLE_MODELS = 40

/**
 * Настройки ИИ-тренера: выбор провайдера (бесплатные и платные модели),
 * ввод API-ключа (хранится зашифрованным через Android Keystore),
 * загрузка актуального списка моделей и проверка подключения.
 */
@Composable
fun AiSettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val profile = vm.profile
    if (profile == null) {
        LoadingBlock()
        return
    }
    val context = LocalContext.current
    val initialProvider = remember(profile) { AiCatalog.providerFor(profile.aiBaseUrl, profile.aiModel) }
    var providerId by remember(profile) { mutableStateOf(initialProvider.id) }
    var baseUrl by remember(profile) {
        mutableStateOf(profile.aiBaseUrl.ifBlank { initialProvider.baseUrl })
    }
    var model by remember(profile) { mutableStateOf(profile.aiModel) }
    var apiKey by remember(profile) { mutableStateOf(profile.aiKey) }
    var anonymize by remember(profile) { mutableStateOf(profile.aiAnonymize) }
    var loadedModels by remember(profile) { mutableStateOf<List<AiModelPreset>>(emptyList()) }

    LaunchedEffect(vm.aiModels) {
        if (vm.aiModels.isNotEmpty()) loadedModels = vm.aiModels
    }

    val provider = AiCatalog.byId(providerId) ?: initialProvider
    val preset = AiCatalog.presetFor(provider, model)
    val shownModels = (if (loadedModels.isNotEmpty()) loadedModels else provider.models)
        .take(MAX_VISIBLE_MODELS)
    val currentTier = preset?.tier ?: tierOfId(model)

    fun candidate(): Profile = profile.copy(
        aiBaseUrl = baseUrl.trim(),
        aiModel = model.trim(),
        aiKey = apiKey.trim(),
        aiAnonymize = anonymize,
    )

    fun selectProvider(p: AiProvider) {
        providerId = p.id
        baseUrl = p.baseUrl
        loadedModels = emptyList()
        model = p.models.firstOrNull()?.id.orEmpty()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        ScreenHeader(
            title = "ИИ-тренер",
            subtitle = "Провайдер, модель и API-ключ",
            actions = { IconAction(Icons.AutoMirrored.Filled.ArrowBack, "Назад", onBack) },
        )

        CardBox {
            SectionLabel("Провайдер")
            Spacer(Modifier.height(8.dp))
            Text(
                "Выберите сервис и модель. Без ключа приложение использует встроенного тренера " +
                    "(правила по нагрузке, усталости и календарю стартов).",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AiCatalog.providers.forEach { p ->
                    ProviderRow(
                        provider = p,
                        selected = p.id == providerId,
                        onClick = { selectProvider(p) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                provider.description,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                provider.freeNote,
                style = MaterialTheme.typography.labelSmall,
                color = Orange,
            )
            if (provider.keyUrl.isNotBlank()) {
                GhostButton(
                    "Получить API-ключ",
                    onClick = { AppLinks.openUrl(context, provider.keyUrl) },
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        CardBox {
            SectionLabel("Подключение")
            Spacer(Modifier.height(8.dp))
            Field(
                label = "Базовый URL (HTTPS)",
                value = baseUrl,
                onValueChange = { baseUrl = it },
                placeholder = "https://…/v1",
                supporting = "Разрешены только HTTPS-адреса",
            )
            Spacer(Modifier.height(10.dp))
            Field(
                label = provider.keyLabel,
                value = apiKey,
                onValueChange = { apiKey = it },
                password = true,
                placeholder = provider.keyHint,
                supporting = if (provider.keyRequired) {
                    "Ключ хранится зашифрованным (Android Keystore) и отправляется только на указанный HTTPS-адрес"
                } else {
                    "Можно оставить пустым, если ваш сервер не требует ключ"
                },
            )
            Spacer(Modifier.height(10.dp))
            Field(
                label = "Модель",
                value = model,
                onValueChange = { model = it },
                placeholder = if (provider.models.isEmpty()) "нажмите «Загрузить модели» или введите ID" else provider.models.first().id,
                supporting = if (preset != null) preset.note.ifBlank { preset.tier.label } else currentTier.label,
            )
            Spacer(Modifier.height(12.dp))
            SelectChip(
                text = "Не отправлять названия стартов",
                selected = anonymize,
                onClick = { anonymize = !anonymize },
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (anonymize) {
                    "В запрос к ИИ уходят только тип, даты и цифры: имена и названия стартов скрываются."
                } else {
                    "Названия стартов отправляются в ИИ как есть — включайте, только если это допустимо для выбранного сервиса."
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GhostButton(
                    if (vm.aiModelsLoading) "Загрузка…" else "Загрузить модели",
                    onClick = { vm.loadAiModels(candidate()) },
                    enabled = provider.supportsModelList && !vm.aiModelsLoading,
                )
                Pill(currentTier.label, tierColor(currentTier))
            }
            Spacer(Modifier.height(12.dp))
            val configError = AiCatalog.validateConfig(baseUrl, model, apiKey)
            if (configError != null) {
                Text(
                    configError,
                    style = MaterialTheme.typography.labelSmall,
                    color = Orange,
                )
                Spacer(Modifier.height(8.dp))
            }
            PrimaryButton(
                "Сохранить настройки ИИ",
                onClick = { vm.saveAiSettings(baseUrl, model, apiKey, anonymize) },
                enabled = configError == null,
            )
            Spacer(Modifier.height(6.dp))
            GhostButton(
                "Проверить подключение",
                onClick = { vm.testAi(candidate()) },
                enabled = configError == null,
            )
        }

        Spacer(Modifier.height(12.dp))

        CardBox {
            SectionLabel("Модели: бесплатные и платные")
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    loadedModels.isNotEmpty() -> "Загружено с сервера провайдера: ${vm.aiModels.size}. Бесплатные — сверху."
                    provider.models.isNotEmpty() -> "Встроенные подсказки на декабрь 2026. Актуальный список — кнопкой «Загрузить модели»."
                    else -> "Введите ID модели вручную или загрузите список с сервера."
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
            if (shownModels.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    shownModels.forEach { item ->
                        ModelRow(
                            item = item,
                            selected = item.id == model.trim(),
                            onClick = { model = item.id },
                        )
                    }
                }
                if ((if (loadedModels.isNotEmpty()) loadedModels.size else provider.models.size) > MAX_VISIBLE_MODELS) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Показаны первые $MAX_VISIBLE_MODELS — нужный ID можно ввести в поле «Модель» вручную.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        CardBox {
            SectionLabel("Как используется ИИ")
            Spacer(Modifier.height(6.dp))
            Text(
                "Кнопка «Сгенерировать анализ» отправляет выбранной модели цифры: профиль (пол, возраст, рост, вес, " +
                    "пульсовые пороги), CTL/ATL/TSB, последние тренировки, календарь стартов и текущий план. " +
                    "Пароль, ключ intervals.icu и API-ключ ИИ не отправляются. При включённом обезличивании " +
                    "названия стартов скрываются. Если модель недоступна или ключ не задан, показывается встроенный " +
                    "анализ — он работает офлайн.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Ответы ИИ могут содержать ошибки и не заменяют врача. При боли, аритмии или сильной усталости " +
                    "снижайте нагрузку и обращайтесь к специалисту.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}

private fun tierOfId(id: String): AiTier = when {
    id == "openrouter/free" || id.endsWith(":free", ignoreCase = true) -> AiTier.FREE
    id.isBlank() -> AiTier.UNKNOWN
    else -> AiTier.UNKNOWN
}

private fun tierColor(tier: AiTier) = when (tier) {
    AiTier.FREE -> Lime
    AiTier.TRIAL -> Cyan
    AiTier.PAID -> Orange
    AiTier.UNKNOWN -> TextSecondary
}

@Composable
private fun ProviderRow(provider: AiProvider, selected: Boolean, onClick: () -> Unit) {
    val hasFree = provider.models.any { it.tier == AiTier.FREE }
    val hasPaid = provider.models.any { it.tier == AiTier.PAID || it.tier == AiTier.TRIAL }
    val badge = when {
        provider.customBaseUrl -> "Свой"
        hasFree && hasPaid -> "Есть бесплатные"
        hasFree -> "Бесплатно"
        hasPaid -> "Платно"
        else -> "Платно"
    }
    val badgeColor = when {
        hasFree -> Lime
        hasPaid -> Orange
        else -> TextSecondary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Surface2 else androidx.compose.ui.graphics.Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) Lime else Border,
                shape = RoundedCornerShape(14.dp),
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            provider.label,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Pill(badge, if (selected) Lime else badgeColor)
    }
}

@Composable
private fun ModelRow(item: AiModelPreset, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Surface2 else Border.copy(alpha = 0.25f))
            .border(
                width = 1.dp,
                color = if (selected) Lime else androidx.compose.ui.graphics.Color.Transparent,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.label,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Pill(item.tier.label, tierColor(item.tier))
        }
        if (item.label != item.id) {
            Text(
                item.id,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (item.note.isNotBlank()) {
            Text(
                item.note,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
    }
}
