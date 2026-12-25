package com.startline.app.ui.settings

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.startline.app.AppViewModel
import com.startline.app.data.Fmt
import com.startline.app.domain.PeriodizationScheme
import com.startline.app.ui.CardBox
import com.startline.app.ui.GhostButton
import com.startline.app.ui.Lime
import com.startline.app.ui.LoadingBlock
import com.startline.app.ui.Orange
import com.startline.app.ui.PrimaryButton
import com.startline.app.ui.ScreenHeader
import com.startline.app.ui.SectionLabel
import com.startline.app.ui.SelectChip
import com.startline.app.ui.TextSecondary

/**
 * Настройки тренировочного графика:
 *  - схема периодизации (блоки и их порядок видны в календаре);
 *  - частота разгрузочных недель (N нагрузочных + 1 разгрузочная);
 *  - дни велотренировок и распределение бега/силовой по остальным дням;
 *  - сколько дней в неделю и ключевые дни (длительная, интервалы, силовая).
 */
@Composable
fun TrainingScheduleScreen(vm: AppViewModel, onBack: () -> Unit) {
    val profile = vm.profile
    if (profile == null) {
        LoadingBlock()
        return
    }

    var trainingDays by remember(profile) { mutableIntStateOf(profile.trainingDays.coerceIn(1, 7)) }
    var longRunDay by remember(profile) { mutableIntStateOf(profile.longRunDay.coerceIn(1, 7)) }
    var highIntensityDay by remember(profile) { mutableIntStateOf(profile.highIntensityDay.coerceIn(1, 7)) }
    var strengthDay by remember(profile) { mutableIntStateOf(profile.strengthDay.coerceIn(1, 7)) }
    var strengthEveryWeeks by remember(profile) { mutableIntStateOf(profile.strengthEveryWeeks.coerceIn(1, 4)) }
    var periodization by remember(profile) { mutableStateOf(profile.periodization) }
    var loadWeeks by remember(profile) { mutableIntStateOf(profile.loadWeeksBeforeUnload.coerceIn(1, 4)) }
    var bikeMask by remember(profile) { mutableIntStateOf(profile.bikeDaysMask and 0x7F) }

    val scheme = PeriodizationScheme.fromKey(periodization)
    val keyDays = listOf(longRunDay, highIntensityDay, strengthDay)
    val hasConflict = keyDays.distinct().size != keyDays.size
    val bikeDays = (0..6).filter { (bikeMask shr it) and 1 == 1 }
    val maxBike = if (trainingDays == 1) 1 else trainingDays - 1

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        ScreenHeader(
            title = "Расписание",
            subtitle = "Периодизация, дни и количество тренировок",
            actions = {
                GhostButton("Назад", onClick = onBack)
            },
        )

        CardBox {
            SectionLabel("Схема периодизации")
            Spacer(Modifier.height(4.dp))
            Text(
                "Схема задаёт порядок тренировочных блоков плана. Название блока и пометка «разгрузка» " +
                    "видны в календаре по неделям.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PeriodizationScheme.entries.forEach { s ->
                    SelectChip(s.label, periodization == s.key, { periodization = s.key })
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                scheme.description,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Блоки: ${scheme.sequenceLine}",
                style = MaterialTheme.typography.bodySmall,
                color = Lime,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Рекомендуется: ${scheme.recommendedFor}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }

        Spacer(Modifier.height(12.dp))
        CardBox {
            SectionLabel("Разгрузочные недели")
            Spacer(Modifier.height(4.dp))
            Text(
                "После скольких нагрузочных недель подряд идёт разгрузочная: объём и нагрузка снижаются " +
                    "примерно на 28 %, качественные тренировки заменяются лёгкими. Неделя старта и подводка " +
                    "имеют приоритет над разгрузкой.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "Нагрузочных недель до разгрузочной:",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..4).forEach { n ->
                    SelectChip(n.toString(), loadWeeks == n, { loadWeeks = n })
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Волна: $loadWeeks ${Fmt.plural(loadWeeks, "нагрузочная", "нагрузочные", "нагрузочных")} + 1 разгрузочная " +
                    "(цикл ${loadWeeks + 1} ${Fmt.plural(loadWeeks + 1, "неделя", "недели", "недель")})",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(Modifier.height(12.dp))
        CardBox {
            SectionLabel("Дни велотренировок")
            Spacer(Modifier.height(4.dp))
            Text(
                "Отметьте дни, когда тренируетесь на велосипеде. В эти дни план ставит велосессии " +
                    "(качественная, длинная или аэробная), в остальные — бег и силовая. Если тренировочных " +
                    "дней два и больше, хотя бы один день остаётся беговым.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (0..3).forEach { d ->
                    SelectChip(
                        Fmt.weekdayShort(d + 1),
                        (bikeMask shr d) and 1 == 1,
                        { bikeMask = bikeMask xor (1 shl d) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (4..6).forEach { d ->
                    SelectChip(
                        Fmt.weekdayShort(d + 1),
                        (bikeMask shr d) and 1 == 1,
                        { bikeMask = bikeMask xor (1 shl d) },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                when {
                    bikeDays.isEmpty() -> "Велосипедных дней нет — план только с бегом и силовой."
                    else -> {
                        val used = minOf(bikeDays.size, maxBike)
                        val daysText = bikeDays.take(used).joinToString(", ") { Fmt.weekdayShort(it + 1) }
                        "Вело: $daysText" + if (bikeDays.size > used) {
                            " (выбрано ${bikeDays.size}, но при $trainingDays ${Fmt.plural(trainingDays, "дне", "днях", "днях")} " +
                                "в неделю вело-дней не больше $maxBike — минимум один день остаётся беговым)"
                        } else ""
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(Modifier.height(12.dp))
        CardBox {
            SectionLabel("Дней в неделю")
            Spacer(Modifier.height(4.dp))
            Text(
                "Сколько тренировок планировать каждую неделю (включая велосипедные и силовую). " +
                    "Ключевые занятия — интервалы, длительная и силовая — остаются в плане первыми.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..4).forEach { day ->
                    SelectChip(day.toString(), trainingDays == day, { trainingDays = day })
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (5..7).forEach { day ->
                    SelectChip(day.toString(), trainingDays == day, { trainingDays = day })
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Выбрано: $trainingDays ${Fmt.plural(trainingDays, "день", "дня", "дней")} в неделю",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(Modifier.height(12.dp))
        DayPicker(
            title = "Длительная тренировка",
            hint = "Длинная пробежка или велотренировка в аэробной зоне (ставится на свободный от вело день).",
            selected = longRunDay,
            onSelect = { longRunDay = it },
        )

        Spacer(Modifier.height(12.dp))
        DayPicker(
            title = "Высокоинтенсивная (интервалы)",
            hint = "Пороговая работа, VO2max или темповый бег.",
            selected = highIntensityDay,
            onSelect = { highIntensityDay = it },
        )

        Spacer(Modifier.height(12.dp))
        DayPicker(
            title = "Силовая тренировка",
            hint = "Круговая силовая. Не ставится в неделю старта, на подводке и в разгрузочную неделю.",
            selected = strengthDay,
            onSelect = { strengthDay = it },
        )

        Spacer(Modifier.height(12.dp))
        CardBox {
            SectionLabel("Частота силовых")
            Spacer(Modifier.height(4.dp))
            Text(
                "Как часто ставить силовую: каждую неделю, раз в 2 недели и т. д. В неделю старта, на подводке и в разгрузку силовая снимается.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..4).forEach { n ->
                    SelectChip(
                        if (n == 1) "каждую неделю" else "$n нед.",
                        strengthEveryWeeks == n,
                        { strengthEveryWeeks = n },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (strengthEveryWeeks == 1) "Выбрано: каждую неделю"
                else "Выбрано: раз в $strengthEveryWeeks ${Fmt.plural(strengthEveryWeeks, "неделю", "недели", "недель")}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        if (hasConflict) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Выбранные дни пересекаются: лишнее занятие автоматически сдвинется на ближайший свободный день.",
                style = MaterialTheme.typography.bodySmall,
                color = Orange,
            )
        }

        Spacer(Modifier.height(16.dp))
        PrimaryButton(
            "Сохранить и пересобрать план",
            onClick = {
                vm.saveSchedule(
                    profile.copy(
                        trainingDays = trainingDays,
                        longRunDay = longRunDay,
                        highIntensityDay = highIntensityDay,
                        strengthDay = strengthDay,
                        strengthEveryWeeks = strengthEveryWeeks,
                        periodization = periodization,
                        loadWeeksBeforeUnload = loadWeeks,
                        bikeDaysMask = bikeMask,
                    ),
                )
                onBack()
            },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Изменения применятся к плану на ближайшие 4 недели; волна разгрузок отсчитывается от первой генерации плана.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun DayPicker(
    title: String,
    hint: String,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    CardBox {
        SectionLabel(title)
        Spacer(Modifier.height(4.dp))
        Text(hint, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..4).forEach { day ->
                SelectChip(Fmt.weekdayShort(day), selected == day, { onSelect(day) })
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (5..7).forEach { day ->
                SelectChip(Fmt.weekdayShort(day), selected == day, { onSelect(day) })
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Выбрано: ${Fmt.weekdayName(selected)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
