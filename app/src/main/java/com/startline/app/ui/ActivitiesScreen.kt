package com.startline.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.startline.app.data.Activity
import com.startline.app.data.Fmt
import com.startline.app.data.Sport
import com.startline.app.domain.AthleteModelBuilder
import com.startline.app.domain.HrZones
import com.startline.app.domain.IntervalSessions
import com.startline.app.domain.ThresholdEstimator
import com.startline.app.domain.WorkoutDetails
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
fun ActivitiesScreen(vm: AppViewModel, onOpenActivity: (String) -> Unit) {
    var filter by remember { mutableStateOf<Sport?>(null) }
    var showPeriod by remember { mutableStateOf(false) }
    val today = LocalDate.now()
    val filtered = remember(filter, vm.activities) {
        if (filter == null) vm.activities else vm.activities.filter { it.sport == filter }
    }
    val monthActivities = remember(filtered, today) {
        filtered.filter { it.date.year == today.year && it.date.month == today.month }
    }
    val zoneColors = listOf(TextSecondary, Cyan, Lime, Orange, Red)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            ScreenHeader(
                title = "Тренировки",
                subtitle = "Загружено ${vm.activities.size} активностей",
                actions = { RefreshAction(vm.syncing || vm.periodSyncing, onClick = { vm.syncNow() }) },
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectChip("Все", filter == null, { filter = null })
                SelectChip("Бег", filter == Sport.RUN, { filter = Sport.RUN })
                SelectChip("Велосипед", filter == Sport.BIKE, { filter = Sport.BIKE }, color = Cyan)
            }
        }
        item {
            CardBox {
                SectionLabel("За этот месяц")
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(
                        Fmt.distance(monthActivities.sumOf { it.distanceM }),
                        "дистанция",
                        Modifier.weight(1f),
                        Lime,
                    )
                    StatTile(
                        Fmt.one(monthActivities.sumOf { it.movingSec } / 3600.0),
                        "часов",
                        Modifier.weight(1f),
                        Cyan,
                    )
                    StatTile(
                        Fmt.load(monthActivities.sumOf { it.load }),
                        "нагрузка",
                        Modifier.weight(1f),
                        TextPrimary,
                    )
                    StatTile(
                        "${monthActivities.size}",
                        "тренировок",
                        Modifier.weight(1f),
                        TextPrimary,
                    )
                }
            }
        }
        item {
            CardBox {
                SectionLabel("Произвольный период")
                Spacer(Modifier.height(4.dp))
                Text(
                    "Загрузить тренировки из intervals.icu",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Активности и wellness за выбранные даты; форма (CTL/ATL/TSB), пороги и план пересчитаются.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(10.dp))
                PrimaryButton(
                    "Загрузить период",
                    onClick = { showPeriod = true },
                    loading = vm.periodSyncing,
                    enabled = !vm.syncing,
                )
            }
        }
        if (filtered.isEmpty()) {
            item { EmptyCard("Нет тренировок. Проверьте ключ intervals.icu и синхронизацию.") }
        }
        items(filtered, key = { it.id }) { activity ->
            ActivityCard(activity) { onOpenActivity(activity.id) }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }

    if (showPeriod) {
        PeriodLoadDialog(
            syncing = vm.periodSyncing,
            onDismiss = { if (!vm.periodSyncing) showPeriod = false },
            onLoad = { from, to ->
                vm.syncPeriod(from, to)
                showPeriod = false
            },
        )
    }
}

@Composable
private fun ActivityCard(activity: Activity, onClick: () -> Unit) {
    CardBox(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (activity.sport == Sport.RUN) Lime.copy(alpha = 0.12f) else Cyan.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                SportIcon(activity.sport, 20)
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    activity.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    buildString {
                        append(Fmt.date(activity.date))
                        if (activity.startLocal.length >= 16) append(" · ${activity.startLocal.substring(11, 16)}")
                        append(" · ${activity.sport.label}")
                        if (activity.isTrainer) append(" · тренажёр")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )
            }
            if (activity.rpe != null) {
                Pill("RPE ${activity.rpe}", Cyan)
                Spacer(Modifier.width(4.dp))
            }
            Pill("${Fmt.load(activity.load)}", if (activity.sport == Sport.RUN) Lime else Cyan)
            if (activity.isRace) {
                Spacer(Modifier.width(4.dp))
                Pill("ГОНКА", Orange, solid = true)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatTile(Fmt.distance(activity.distanceM), "дистанция", Modifier.weight(1f))
            StatTile(Fmt.duration(activity.movingSec), "время", Modifier.weight(1f))
            StatTile(
                if (activity.sport == Sport.RUN) Fmt.pace(activity.avgSpeed?.let { 1000.0 / it })
                else Fmt.speedKmh(activity.avgSpeed),
                if (activity.sport == Sport.RUN) "темп" else "скорость",
                Modifier.weight(1f),
            )
            StatTile(
                activity.avgHr?.toString() ?: "—",
                "пульс ср.",
                Modifier.weight(1f),
                if ((activity.avgHr ?: 0) > 0) Orange else TextPrimary,
            )
        }
    }
}

@Composable
fun ActivityDetailScreen(vm: AppViewModel, activity: Activity, onBack: () -> Unit) {
    val profile = vm.profile
    val context = LocalContext.current
    LaunchedEffect(activity.id) { vm.openActivity(activity.id) }
    DisposableEffect(activity.id) {
        onDispose { vm.closeActivity() }
    }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Тренировка", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                Text(
                    "${Fmt.dateFull(activity.date)} · ${activity.sport.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            Pill(activity.sport.label, if (activity.sport == Sport.RUN) Lime else Cyan)
            if (activity.isTrainer && !activity.isRace) {
                Spacer(Modifier.width(6.dp))
                Pill("тренажёр", Cyan)
            }
            if (activity.isRace) {
                Spacer(Modifier.width(6.dp))
                Pill("ГОНКА", Orange, solid = true)
            }
            if (activity.source != "intervals") {
                Spacer(Modifier.width(6.dp))
                Pill(activity.source, Cyan)
            }
        }

        Text(
            activity.name,
            style = MaterialTheme.typography.titleLarge,
            color = TextPrimary,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            GhostButton(
                if (activity.isRace) "Снять отметку «гонка»" else "Отметить как гонку",
                onClick = { vm.setRaceOverride(activity.id, !activity.isRace) },
            )
            Text(
                "гонка: интервалы.icu (в т. ч. подтип RACE) + вручную",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
        Spacer(Modifier.height(8.dp))

        val includedInCalc = activity.isRace || activity.includeInCalc
        val thresholdSport = activity.sport == Sport.RUN || activity.sport == Sport.BIKE
        if (thresholdSport) {
            val singleEstimate = remember(activity, includedInCalc) {
                if (includedInCalc) ThresholdEstimator.estimate(listOf(activity), LocalDate.now()) else null
            }
            CardBox {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = includedInCalc,
                        onCheckedChange = { checked ->
                            if (!activity.isRace) vm.setIncludeInCalc(activity.id, checked)
                        },
                        enabled = !activity.isRace,
                        colors = CheckboxDefaults.colors(
                            checkedColor = Lime,
                            uncheckedColor = TextSecondary,
                            checkmarkColor = Bg,
                            disabledCheckedColor = Lime,
                            disabledUncheckedColor = TextSecondary,
                        ),
                    )
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Учитывать в расчётах",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Text(
                            when {
                                activity.isRace ->
                                    "Гонка (подтип «гонка» / RACE или ручная отметка) учитывается автоматически; " +
                                        "исключить можно, сняв отметку «гонка» выше."
                                activity.sport == Sport.BIKE && activity.isTrainer ->
                                    "Тренажёр не считается гонкой автоматически; поставьте галочку вручную, " +
                                        "чтобы учесть тренировку в расчёте FTP и пульса ПАНО (вело)."
                                activity.sport == Sport.BIKE ->
                                    "Глубокий разбор: ровная велотренировка — как гонка (мощность → FTP, пульс → ПАНО вело); " +
                                        "явные интервалы — по рабочим отрезкам с учётом RPE."
                                activity.isTrainer ->
                                    "Тренажёр не считается гонкой автоматически; поставьте галочку вручную, " +
                                        "если тренировку нужно учесть в расчёте порогов бега."
                                else ->
                                    "Глубокий разбор: ровный бег — как гонка; явные интервалы бега и отдыха — " +
                                        "по рабочим отрезкам с учётом RPE."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                    }
                }
                if (includedInCalc && singleEstimate != null) {
                    Spacer(Modifier.height(8.dp))
                    Text("Расчёт по этой тренировке", style = MaterialTheme.typography.labelMedium, color = Cyan)
                    Spacer(Modifier.height(4.dp))
                    if (activity.sport == Sport.BIKE) {
                        Text(
                            "Предполагаемый FTP: ${singleEstimate.ftpWatts?.let { "$it Вт" } ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                        )
                        Text(
                            "Пульс ПАНО (вело): ${singleEstimate.lthrBike?.let { "$it уд/мин" } ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                        )
                    } else {
                        Text(
                            "Предполагаемый темп ПАНО: ${singleEstimate.paceSec?.let { "${Fmt.paceShort(it)} /км" } ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                        )
                        Text(
                            "Пульс ПАНО: ${singleEstimate.lthrRun?.let { "$it уд/мин" } ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Подробности расчёта", style = MaterialTheme.typography.labelMedium, color = Cyan)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        calcAnalysisText(activity),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        CardBox {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(Fmt.distance(activity.distanceM), "дистанция", Modifier.weight(1f), Lime)
                StatTile(Fmt.duration(activity.movingSec), "время", Modifier.weight(1f))
                StatTile(Fmt.load(activity.load), "нагрузка", Modifier.weight(1f), Orange)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    if (activity.sport == Sport.RUN) Fmt.pace(activity.avgSpeed?.let { 1000.0 / it })
                    else Fmt.speedKmh(activity.avgSpeed),
                    if (activity.sport == Sport.RUN) "средний темп" else "средняя скорость",
                    Modifier.weight(1f),
                )
                StatTile(activity.avgHr?.toString() ?: "—", "пульс средний", Modifier.weight(1f), Orange)
                StatTile(activity.maxHr?.toString() ?: "—", "пульс макс", Modifier.weight(1f), Red)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(activity.elevationM?.let { "${it.toInt()} м" } ?: "—", "набор", Modifier.weight(1f))
                StatTile(activity.calories?.toString() ?: "—", "ккал", Modifier.weight(1f))
                StatTile(
                    activity.normPower?.toString() ?: activity.avgPower?.toString() ?: "—",
                    "мощность NP/ср",
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    activity.rpe?.let { "$it/10" } ?: "—",
                    "RPE 1–10",
                    Modifier.weight(1f),
                    Cyan,
                )
                StatTile(
                    when {
                        activity.isRace -> "гонка"
                        activity.isTrainer -> "тренажёр"
                        activity.includeInCalc -> "в расчёте"
                        else -> "тренировка"
                    },
                    "отметка",
                    Modifier.weight(1f),
                    when {
                        activity.isRace -> Orange
                        activity.isTrainer -> Cyan
                        activity.includeInCalc -> Lime
                        else -> TextPrimary
                    },
                )
                StatTile(
                    activity.intervals?.takeIf { it.reps > 0 }?.let {
                        "${it.reps}×${WorkoutDetails.durationLabel(it.repSec)}"
                    } ?: "—",
                    "интервалы",
                    Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        CardBox {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    SectionLabel("Оценка усилия")
                    Text("RPE вручную", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }
                if (activity.rpeManual) Pill("вручную", Cyan, solid = true)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (activity.rpeManual) {
                    "Задан вручную: ${activity.rpe}/10. Имеет приоритет над значением из intervals.icu и передаётся туда."
                } else {
                    "Из intervals.icu: ${activity.rpe?.let { "$it/10" } ?: "не задан"}. Нажмите значение, чтобы задать вручную."
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            listOf(1..5, 6..10).forEachIndexed { index, range ->
                if (index > 0) Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    range.forEach { v ->
                        SelectChip(
                            text = "$v",
                            selected = activity.rpe == v,
                            onClick = {
                                if (activity.rpe == v && activity.rpeManual) {
                                    vm.setManualRpe(activity.id, null)
                                } else {
                                    vm.setManualRpe(activity.id, v)
                                }
                            },
                            color = Cyan,
                        )
                    }
                }
            }
            if (activity.rpeManual) {
                Spacer(Modifier.height(8.dp))
                GhostButton("Сбросить ручной RPE", onClick = { vm.setManualRpe(activity.id, null) })
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            "RPE, подтип «гонка» (RACE), признак «тренажёр» и отрезки загружаются из отдельных полей intervals.icu. " +
                "Гонки учитываются автоматически; для остальных тренировок поставьте галочку «Учитывать в расчётах» — " +
                "ровная тренировка пойдёт как гонка, явные интервалы — по рабочим отрезкам и RPE (вкладка «Модель»). " +
                "Бег и велосипед считаются раздельно: у бега — темп и пульс ПАНО, у велосипеда — FTP и пульс ПАНО (вело).",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
        )

        Spacer(Modifier.height(12.dp))

        CardBox {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    SectionLabel("Маршрут")
                    Text("Карта тренировки", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }
                if (vm.streamsLoading) {
                    Text("загрузка…", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
            Spacer(Modifier.height(10.dp))
            when {
                vm.streamsLoading -> LoadingBlock()
                vm.streamsError != null -> Text(
                    "Не удалось загрузить GPS-трек: ${vm.streamsError}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                vm.streams != null -> {
                    val gps = vm.streams!!.latlng
                    if (gps.size >= 2) {
                        OsmMapView(
                            points = gps,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Данные карты: © OpenStreetMap contributors",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse("https://www.openstreetmap.org/copyright"),
                                                )
                                            )
                                        }
                                    },
                            )
                            Text(
                                "GPS-трек · ${gps.size} точек",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                            )
                        }
                    } else {
                        Text(
                            if (activity.isTrainer) {
                                "Нет GPS-трека: тренировка на тренажёре."
                            } else {
                                "Нет GPS-трека: активность записана без GPS."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
                else -> Text("Нет данных", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }

        Spacer(Modifier.height(12.dp))

        CardBox {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    SectionLabel("Пульсовой ряд")
                    Text("Динамика пульса", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }
                if (vm.streamsLoading) {
                    Text("загрузка…", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
            Spacer(Modifier.height(10.dp))
            when {
                vm.streamsLoading -> LoadingBlock()
                vm.streamsError != null -> Text(
                    vm.streamsError!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                vm.streams != null -> {
                    val lthr = if (activity.sport == Sport.RUN) profile?.lthrRun else profile?.lthrBike
                    HrLineChart(vm.streams!!.heartrate)
                    if (lthr != null && lthr > 0) {
                        val fractions = HrZones.distribution(vm.streams!!.heartrate, lthr)
                        Spacer(Modifier.height(12.dp))
                        ZoneBar(fractions, colors = listOf(TextSecondary, Cyan, Lime, Orange, Red))
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            fractions.forEachIndexed { index, fraction ->
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Z${index + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                    )
                                    Text(
                                        "${(fraction * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
                else -> Text("Нет данных", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }

        Spacer(Modifier.height(12.dp))
        CardBox {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Источник: intervals.icu", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text(
                        "Полный анализ и сегменты доступны в веб-версии.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = Lime, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(8.dp))
            GhostButton("Открыть в intervals.icu", onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://intervals.icu/activities/${activity.id}"))
                    )
                }
            })
        }

        Spacer(Modifier.height(12.dp))
        CardBox {
            Text("Удаление тренировки", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                "Удаляет тренировку из приложения. В intervals.icu она не меняется; синхронизация не вернёт её обратно.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            GhostButton("Удалить тренировку", onClick = { confirmDelete = true })
        }

        Spacer(Modifier.height(24.dp))
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = SurfaceDark,
            title = { Text("Удалить тренировку?", style = MaterialTheme.typography.titleLarge, color = TextPrimary) },
            text = {
                Text(
                    "«${activity.name}» будет удалена из приложения и не вернётся при синхронизации. " +
                        "В intervals.icu тренировка останется.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteActivity(activity.id)
                    onBack()
                }) { Text("Удалить", color = Red) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Отмена", color = TextSecondary) }
            },
        )
    }
}

/** Текст глубокого разбора тренировки для карточки «Учитывать в расчётах». */
private fun calcAnalysisText(activity: Activity): String {
    val isBike = activity.sport == Sport.BIKE
    if (activity.isRace) {
        return if (isBike) {
            "В расчёте как гонка: FTP оценивается по средней/нормализованной мощности с поправкой " +
                "на длительность, пульс ПАНО (вело) — по среднему пульсу с поправкой на длительность."
        } else {
            "В расчёте как гонка: средний темп пересчитывается к ПАНО по дистанции, пульс — по длительности."
        }
    }
    val ints = activity.intervals
        ?: return "Разбор ещё не загружен — нажмите галочку ещё раз или синхронизируйте тренировки."
    val rpe = activity.rpe?.let { "RPE $it" } ?: "RPE не задан"
    if (!ints.structured) {
        if (IntervalSessions.looksLikeIntervals(activity)) {
            return "Разбор: в названии есть интервалы, но intervals.icu не вернул рабочие отрезки — " +
                "в расчёт не включается, чтобы общий темп/мощность не исказил порог. " +
                "Проверьте разметку интервалов на сайте."
        }
        return if (isBike) {
            "Разбор: явных интервалов с отдыхом/разминкой/заминкой не найдено — ровная велотренировка, " +
                "учитывается как гонка (мощность → FTP, пульс → ПАНО вело; вес по $rpe)."
        } else {
            "Разбор: явных интервалов с отдыхом/разминкой/заминкой не найдено — ровный бег, " +
                "учитывается как гонка (вес по $rpe)."
        }
    }
    val rest = if (ints.restCount > 0) {
        "отдых ${ints.restCount}×${shortMin(ints.restSec)}"
    } else {
        "без явных пауз"
    }
    val warmup = if (ints.warmupSec > 0) "разминка ${shortMin(ints.warmupSec)}, " else ""
    val cooldown = if (ints.cooldownSec > 0) ", заминка ${shortMin(ints.cooldownSec)}" else ""
    val hr = ints.avgHr?.let { "$it уд/мин" } ?: "—"
    if (isBike) {
        val power = activity.normPower ?: activity.avgPower
        val powerText = power?.let { "мощность ср. $it Вт" } ?: "мощность не указана"
        return "Разбор: явные интервалы ${ints.reps}×${shortMin(ints.repSec)}; " +
            "$rest; ${warmup}пульс рабочих отрезков $hr, $powerText$cooldown. " +
            "$rpe → вывод по рабочим отрезкам и RPE (FTP — по мощности, ПАНО вело — по пульсу)."
    }
    val pace = ints.paceSec?.let { Fmt.pace(it) } ?: "—"
    return "Разбор: явные интервалы ${ints.reps}×${shortMin(ints.repSec)}; " +
        "$rest; ${warmup}рабочие отрезки $pace, пульс $hr$cooldown. $rpe → вывод по рабочим отрезкам и RPE."
}

private fun shortMin(sec: Int): String =
    if (sec >= 60) "${(sec / 60.0).toInt() + if (sec % 60 >= 30) 1 else 0} мин" else "$sec сек"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodLoadDialog(
    syncing: Boolean,
    onDismiss: () -> Unit,
    onLoad: (LocalDate, LocalDate) -> Unit,
) {
    val today = remember { LocalDate.now() }
    var from by remember { mutableStateOf(today.minusDays(29)) }
    var to by remember { mutableStateOf(today) }
    var pickFrom by remember { mutableStateOf(false) }
    var pickTo by remember { mutableStateOf(false) }
    val invalid = from.isAfter(to)

    AlertDialog(
        onDismissRequest = { if (!syncing) onDismiss() },
        containerColor = SurfaceDark,
        title = { Text("Загрузка периода", style = MaterialTheme.typography.titleLarge, color = TextPrimary) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "Выберите начало и окончание периода. Из intervals.icu будут загружены активности и wellness, " +
                        "после чего форма (CTL/ATL/TSB), пороги и план пересчитаются.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectChip("30 дней", false, { from = today.minusDays(29); to = today })
                    SelectChip("3 мес.", false, { from = today.minusMonths(3); to = today })
                    SelectChip("6 мес.", false, { from = today.minusMonths(6); to = today })
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectChip("Год", false, { from = today.minusYears(1); to = today })
                    SelectChip("С начала года", false, { from = today.withDayOfYear(1); to = today })
                }
                Spacer(Modifier.height(12.dp))
                PeriodDateButton("Начало периода", from, onClick = { pickFrom = true })
                Spacer(Modifier.height(8.dp))
                PeriodDateButton("Окончание периода", to, onClick = { pickTo = true })
                if (invalid) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Начало периода позже окончания",
                        style = MaterialTheme.typography.bodySmall,
                        color = Red,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onLoad(from, to) },
                enabled = !invalid && !syncing,
            ) {
                Text("Загрузить", color = if (!invalid && !syncing) Lime else TextSecondary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !syncing) {
                Text("Отмена", color = TextSecondary)
            }
        },
    )

    if (pickFrom || pickTo) {
        val initial = if (pickFrom) from else to
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { pickFrom = false; pickTo = false },
            confirmButton = {
                TextButton(onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        if (pickFrom) from = picked else to = picked
                    }
                    pickFrom = false
                    pickTo = false
                }) { Text("OK", color = Lime) }
            },
            dismissButton = {
                TextButton(onClick = { pickFrom = false; pickTo = false }) {
                    Text("Отмена", color = TextSecondary)
                }
            },
        ) {
            DatePicker(state = state)
        }
    }
}

@Composable
private fun PeriodDateButton(label: String, date: LocalDate, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface2)
            .border(1.dp, Border, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text(Fmt.dateFull(date), style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        }
        Text("изменить", style = MaterialTheme.typography.labelSmall, color = Lime)
    }
}
