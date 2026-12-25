package com.startline.app.domain

import com.startline.app.data.Profile
import com.startline.app.data.Race
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Фокус тренировочного блока/недели. */
enum class TrainingFocus {
    AEROBIC,
    THRESHOLD,
    THRESHOLD_VO2,
    VO2,
    POLARIZED,
    RACE_SPECIFIC,
    TAPER,
    RACE,
    RECOVERY,
}

data class SchemeBlock(
    val title: String,
    val focus: TrainingFocus,
    val weeks: Int = 1,
    val loadFactor: Double = 1.0,
)

/**
 * Схемы периодизации для бега на средние и длинные дистанции (5 км – марафон).
 * Основаны на обзорах Casado 2022 (пирамидальная TID у элиты), Kenneally 2018
 * (пирамидальная/поляризованная эффективнее пороговой), González-Ravé 2022
 * (обратная периодизация не превосходит классику, но допустима как вариант)
 * и исследовании двойного порога 2026 (3 нагрузочные + 1 разгрузочная).
 */
enum class PeriodizationScheme(
    val key: String,
    val label: String,
    val description: String,
    val recommendedFor: String,
    val blocks: List<SchemeBlock>,
) {
    VOLUME_FIRST(
        key = "VOLUME_FIRST",
        label = "Классическая: объём → интенсивность",
        description = "Сначала растёт аэробный объём, затем добавляется пороговая работа, МПК и специфика гонки. " +
            "Пирамидальное распределение интенсивности — типичный подход элитных бегунов на 10 км – марафоне.",
        recommendedFor = "10 км, полумарафон, марафон",
        blocks = listOf(
            SchemeBlock("Аэробный объём", TrainingFocus.AEROBIC, loadFactor = 1.00),
            SchemeBlock("Развитие объёма", TrainingFocus.AEROBIC, loadFactor = 1.05),
            SchemeBlock("Пороговый блок", TrainingFocus.THRESHOLD, loadFactor = 1.06),
            SchemeBlock("МПК и скорость", TrainingFocus.VO2, loadFactor = 1.05),
            SchemeBlock("Специфика гонки", TrainingFocus.RACE_SPECIFIC, loadFactor = 1.04),
        ),
    ),
    VO2_FIRST(
        key = "VO2_FIRST",
        label = "Обратная: МПК → объём → интенсивность",
        description = "Вначале идут блоки МПК/скорости, затем увеличивается аэробный объём, потом порог и специфика. " +
            "Обратная периодизация в обзорах не превосходит классику, но даёт разнообразие и подходит для 5–10 км.",
        recommendedFor = "5 км, 10 км",
        blocks = listOf(
            SchemeBlock("Блок МПК №1", TrainingFocus.VO2, loadFactor = 0.95),
            SchemeBlock("Блок МПК №2", TrainingFocus.VO2, loadFactor = 1.00),
            SchemeBlock("Аэробный объём", TrainingFocus.AEROBIC, loadFactor = 1.04),
            SchemeBlock("Развитие объёма", TrainingFocus.AEROBIC, loadFactor = 1.08),
            SchemeBlock("Порог и специфика", TrainingFocus.THRESHOLD, loadFactor = 1.06),
        ),
    ),
    POLARIZED(
        key = "POLARIZED",
        label = "Поляризованная 80/20",
        description = "Около 80 % — лёгкий аэробный объём Z1–Z2, две качественные тренировки в неделю (МПК + порог). " +
            "Нужно минимум 4 беговых дня в неделю (без учёта вело и силовой), иначе останется одна качественная.",
        recommendedFor = "5 км, 10 км, полумарафон",
        blocks = listOf(
            SchemeBlock("База 80/20", TrainingFocus.POLARIZED, loadFactor = 1.00),
            SchemeBlock("Объём 80/20", TrainingFocus.POLARIZED, loadFactor = 1.05),
            SchemeBlock("МПК 80/20", TrainingFocus.POLARIZED, loadFactor = 1.06),
            SchemeBlock("Специфика 80/20", TrainingFocus.RACE_SPECIFIC, loadFactor = 1.03),
        ),
    ),
    DOUBLE_THRESHOLD(
        key = "DOUBLE_THRESHOLD",
        label = "Пороговая (двойной порог)",
        description = "Две пороговые тренировки в неделю (при 4+ беговых днях, без учёта вело и силовой) на фоне лёгкого объёма, " +
            "контроль по пульсу/самочувствию. В исследовании 2026 г. на бегунах 1500–3000 м применялась схема " +
            "3 нагрузочные недели + 1 разгрузочная (лактат 2.0–2.5 и 3.5–4.0 ммоль/л).",
        recommendedFor = "5 км, 10 км, полумарафон",
        blocks = listOf(
            SchemeBlock("Втягивание в порог", TrainingFocus.THRESHOLD, loadFactor = 0.96),
            SchemeBlock("Пороговый блок", TrainingFocus.THRESHOLD, loadFactor = 1.03),
            SchemeBlock("Двойной порог", TrainingFocus.THRESHOLD, loadFactor = 1.07),
            SchemeBlock("Порог + МПК", TrainingFocus.THRESHOLD_VO2, loadFactor = 1.05),
        ),
    );

    val cycleWeeks: Int get() = blocks.sumOf { it.weeks }
    val sequenceLine: String get() = blocks.joinToString(" → ") { it.title }

    companion object {
        fun fromKey(key: String?): PeriodizationScheme =
            entries.firstOrNull { it.key == key } ?: VOLUME_FIRST
    }
}

/** Итоговый блок конкретной недели плана (с учётом близости старта и разгрузочной волны). */
data class WeekBlock(
    val title: String,
    val focus: TrainingFocus,
    val loadFactor: Double,
    val isRecovery: Boolean = false,
    val schemeBlockTitle: String = title,
    /** Фокус блока схемы до наложения разгрузочной волны. */
    val baseFocus: TrainingFocus = focus,
)

object PeriodizationPlanner {

    fun anchorMonday(profile: Profile, today: LocalDate): LocalDate {
        val fallback = today.with(java.time.DayOfWeek.MONDAY)
        if (profile.waveAnchorEpochDay <= 0L) return fallback
        val date = LocalDate.ofEpochDay(profile.waveAnchorEpochDay)
        return date.with(java.time.DayOfWeek.MONDAY)
    }

    /**
     * Возвращает блок для недели плана.
     * Приоритет: неделя старта → подводка → специфика (за 2 недели) → схема периодизации.
     * Поверх схемы действует волна разгрузок: после [Profile.loadWeeksBeforeUnload]
     * нагрузочных недель одна разгрузочная (фокус RECOVERY, множитель 0.72).
     */
    fun weekBlock(
        scheme: PeriodizationScheme,
        profile: Profile,
        weekStart: LocalDate,
        planMonday: LocalDate,
        weekIndexInPlan: Int,
        anchorMonday: LocalDate,
        targetRace: Race?,
    ): WeekBlock {
        val raceOffset = targetRace?.let {
            Math.floorDiv(ChronoUnit.DAYS.between(planMonday, it.date), 7L).toInt()
        }
        if (raceOffset != null) {
            when (raceOffset - weekIndexInPlan) {
                0 -> return WeekBlock("Стартовая неделя", TrainingFocus.RACE, 0.45, schemeBlockTitle = "Старт")
                1 -> return WeekBlock("Подводка", TrainingFocus.TAPER, 0.62, schemeBlockTitle = "Подводка")
                2 -> return WeekBlock("Специфика гонки", TrainingFocus.RACE_SPECIFIC, 1.02, schemeBlockTitle = "Специфика гонки")
            }
        }

        val weekIndex = Math.floorDiv(ChronoUnit.DAYS.between(anchorMonday, weekStart), 7L).toInt()
        val cycleLen = scheme.cycleWeeks.coerceAtLeast(1)
        val cycleNum = Math.floorDiv(weekIndex, cycleLen)
        val posInCycle = Math.floorMod(weekIndex, cycleLen)
        var acc = 0
        var block = scheme.blocks.last()
        for (b in scheme.blocks) {
            if (posInCycle < acc + b.weeks) {
                block = b
                break
            }
            acc += b.weeks
        }

        val loadWeeks = profile.loadWeeksBeforeUnload.coerceIn(1, 4)
        val wavePos = Math.floorMod(weekIndex, loadWeeks + 1)
        val recovery = wavePos == loadWeeks
        if (recovery) {
            return WeekBlock(
                title = "${block.title} · разгрузка",
                focus = TrainingFocus.RECOVERY,
                loadFactor = 0.72,
                isRecovery = true,
                schemeBlockTitle = block.title,
                baseFocus = block.focus,
            )
        }
        val progression = 1.0 + 0.02 * cycleNum.coerceIn(0, 3)
        return WeekBlock(
            title = block.title,
            focus = block.focus,
            loadFactor = block.loadFactor * progression,
            isRecovery = false,
            schemeBlockTitle = block.title,
        )
    }
}
