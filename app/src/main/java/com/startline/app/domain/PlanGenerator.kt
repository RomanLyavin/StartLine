package com.startline.app.domain

import com.startline.app.data.Fmt
import com.startline.app.data.Profile
import com.startline.app.data.Race
import com.startline.app.data.RacePriority
import com.startline.app.data.Sport
import com.startline.app.data.Workout
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Генератор плана (по умолчанию 4 недели) с видимыми блоками периодизации:
 *  - схемы периодизации из [PeriodizationScheme]: классическая объём→интенсивность,
 *    обратная МПК→объём, поляризованная 80/20, двойной порог (2 двойных дня) и
 *    пороговая неделя Onus / Norwegian singles (3 пороговые сессии);
 *  - пороговая интенсивность чуть ниже LT2 (темп ~+5…+15 с/км к ПАНО, RPE 5/10,
 *    пульс на 10–15 ниже ПАНО), лёгкие и длительные — не выше 70 % макс. пульса;
 *  - волна разгрузок: [Profile.loadWeeksBeforeUnload] нагрузочных недель + 1 разгрузочная
 *    (объём и нагрузка ×0.72, качественные сессии заменяются лёгкими);
 *  - дни велотренировок из [Profile.bikeDaysMask] (остальные дни — бег/силовая,
 *    при trainingDays ≥ 2 остаётся минимум один беговой день);
 *  - структура интервалов (reps/repSec/restSec/zoneIndex) и адаптация по факту
 *    выполнения [ExecutionFeedback] (медленнее темп/мощность, меньше повторов,
 *    первая неделя плана легче).
 * Неделя старта и подводка (2 недели до главного старта) перекрывают схему и разгрузку.
 */
object PlanEngine {

    private enum class SlotRole {
        LONG, EASY, HIGH, EXTRA, STRENGTH, BIKE_QUALITY, BIKE_LONG, BIKE_ENDURANCE,
    }

    private data class PlanSlot(
        val dayOffset: Int,
        val sport: Sport,
        val role: SlotRole,
        /** 0 — не качественный слот; 1 — вторая качественная сессия; 2 — третья (Norwegian singles). */
        val qualitySlot: Int = 0,
    )

    private val QUALITY_TYPES = setOf("vo2", "threshold", "tempo", "sweetspot", "bike_vo2")

    fun generate(
        profile: Profile,
        fatigue: FatigueState,
        races: List<Race>,
        today: LocalDate = LocalDate.now(),
        weeks: Int = 4,
        /** Опора для календарной привязки частоты силовых (обычно today). */
        strengthAnchorDay: LocalDate = today,
        /** Поправка после недовыполненной/пропущенной качественной тренировки. */
        feedback: ExecutionFeedback = ExecutionFeedback(),
    ): List<Workout> {
        // Старты с отключённым вручную тейпером не выбираются целью подводки и не создают
        // недели подводки/специфики/стартовой недели в плане.
        val futureRaces = races
            .filter { !it.date.isBefore(today) && !it.taperDisabled }
            .sortedBy { it.date }
        val targetRace = futureRaces.filter { it.priority == RacePriority.A }.minByOrNull { it.date }
            ?: futureRaces.minByOrNull { it.date }
        val scheme = PeriodizationScheme.fromKey(profile.periodization)
        val monday = today.with(DayOfWeek.MONDAY)
        val anchorMonday = PeriodizationPlanner.anchorMonday(profile, today)

        val result = ArrayList<Workout>()
        val athleteFactor = when {
            fatigue.ctl < 20 -> 0.85
            fatigue.ctl < 45 -> 0.95
            fatigue.ctl < 70 -> 1.0
            else -> 1.08
        }
        val slots = allocateSlots(profile, scheme)
        val hasSecondaryQuality = slots.any { it.qualitySlot > 0 }
        val thresholdScheme = scheme == PeriodizationScheme.DOUBLE_THRESHOLD ||
            scheme == PeriodizationScheme.NORWEGIAN_SINGLES
        val slowdown = feedback.intensitySlowdown.coerceIn(0.0, 0.15)
        val powerFactor = feedback.powerFactor.coerceIn(0.80, 1.0)

        for (w in 0 until weeks) {
            val weekStart = monday.plusWeeks(w.toLong())
            val weekEnd = weekStart.plusDays(6)
            val block = PeriodizationPlanner.weekBlock(scheme, profile, weekStart, monday, w, anchorMonday, targetRace)
            val recovery = block.isRecovery
            // В разгрузочную неделю берём фокус блока схемы, а качественные сессии
            // заменяются лёгкими уже после нормировки (объём ×0.72).
            val focus = if (recovery) block.baseFocus else block.focus
            val draft = ArrayList<Workout>()

            // Частота силовых привязана к календарной неделе от опорной даты,
            // чтобы пересборка плана в середине блока не сдвигала график.
            val everyWeeks = profile.strengthEveryWeeks.coerceIn(1, 4).toLong()
            val baseWeek = Math.floorDiv(strengthAnchorDay.toEpochDay(), 7L)
            val strengthWeekIndex = Math.floorDiv(weekStart.toEpochDay(), 7L) - baseWeek
            val strengthWeekOk = Math.floorMod(strengthWeekIndex, everyWeeks) == 0L

            fun add(
                dayOffset: Int,
                sport: Sport,
                type: String,
                title: String,
                description: String,
                durationMin: Int,
                target: String,
                load: Double,
                reps: Int = 0,
                repSec: Int = 0,
                restSec: Int = 0,
                zoneIndex: Int = 0,
            ) {
                val date = weekStart.plusDays(dayOffset.toLong())
                if (date.isBefore(today) || date.isAfter(today.plusDays(weeks * 7L))) return
                draft.add(
                    Workout(
                        userId = profile.userId,
                        sport = sport,
                        date = date,
                        type = type,
                        title = title,
                        description = description,
                        durationMin = durationMin,
                        target = target,
                        load = load,
                        phase = block.title,
                        reps = reps,
                        repSec = repSec,
                        restSec = restSec,
                        zoneIndex = zoneIndex,
                    )
                )
            }

            fun addEasyRun(
                day: Int,
                duration: Int = 45,
                load: Double = 45.0,
                title: String = "Лёгкий бег",
                desc: String = "Очень легко (Z1–Z2): темп не быстрее 70 % макс. пульса — это ограничитель, а не цель. " +
                    "Дыхание ровное, можно говорить; в конце можно 4×20 сек ускорения.",
            ) {
                val detailed = "Разминка: 5 мин очень легко / быстрый шаг.\n" +
                    "Основная часть: $desc\n" +
                    "Заминка: 5 мин очень легко, растяжка."
                add(day, Sport.RUN, "easy", title, detailed, duration, easyHrTarget(profile), load, zoneIndex = 2)
            }

            fun addLongRun(
                day: Int,
                duration: Int,
                load: Double,
                desc: String,
                title: String = "Длинная пробежка",
            ) {
                val detailed = "Разминка: 5 мин очень легко.\n" +
                    "Основная часть: $desc\n" +
                    "Заминка: 5 мин очень легко, растяжка."
                add(day, Sport.RUN, "long", title, detailed, duration, easyHrTarget(profile), load, zoneIndex = 2)
            }

            /** Качественная беговая работа: число повторов и темп меняются по ExecutionFeedback. */
            fun runQuality(
                day: Int,
                type: String,
                title: String,
                warmup: String,
                reps: Int,
                repSec: Int,
                restSec: Int,
                zone: Int,
                zoneText: String,
                cooldown: String,
                durationMin: Int,
                load: Double,
                tail: String = "",
                fastSecOffset: Int? = null,
                slowSecOffset: Int? = null,
            ) {
                val adjustedReps = (reps + feedback.repsDelta).coerceAtLeast(1)
                val repLabel = if (repSec % 60 == 0) "${repSec / 60} мин" else "$repSec сек"
                val restLabel = if (restSec % 60 == 0) "${restSec / 60} мин" else "$restSec сек"
                val target = when {
                    fastSecOffset != null && slowSecOffset != null ->
                        runPaceOffsetTarget(profile, fastSecOffset, slowSecOffset, slowdown)
                    zone >= 5 -> runPaceTarget(profile, 0.90 * (1.0 + slowdown), 0.95 * (1.0 + slowdown))
                    // Порог: чуть ниже верхнего порога (LT2) — примерно +5…+15 с/км к темпу ПАНО.
                    zone == 4 -> runPaceOffsetTarget(profile, 5, 15, slowdown)
                    else -> runHrTarget(profile, zone - 1)
                }
                val warmupValue = warmup.removePrefix("Разминка").trim().ifBlank { "15 мин" }
                val cooldownValue = cooldown.removePrefix("заминка").trim().ifBlank { "10 мин" }
                val desc = buildString {
                    append("Разминка: $warmupValue — легко (Z1–Z2), в конце 2–3 коротких ускорения.")
                    append("\nОсновная часть: $adjustedReps×$repLabel в $zoneText, $target. ")
                    append("Отдых между отрезками: $restLabel — трусцой/очень легко (Z1).")
                    if (cooldown.isNotBlank()) append("\nЗаминка: $cooldownValue — очень легко (Z1), растяжка.")
                    if (tail.isNotBlank()) append("\n").append(tail)
                }
                add(
                    day, Sport.RUN, type, title, desc, durationMin, target, load,
                    reps = adjustedReps, repSec = repSec, restSec = restSec, zoneIndex = zone,
                )
            }

            /** Качественная велоработа: мощность умножается на powerFactor, повторы — на repsDelta. */
            fun bikeQuality(
                day: Int,
                type: String,
                title: String,
                reps: Int,
                repSec: Int,
                restSec: Int,
                zone: Int,
                zoneText: String,
                durationMin: Int,
                load: Double,
            ) {
                val adjustedReps = (reps + feedback.repsDelta).coerceAtLeast(1)
                val repLabel = if (repSec % 60 == 0) "${repSec / 60} мин" else "$repSec сек"
                val restLabel = if (restSec % 60 == 0) "${restSec / 60} мин" else "$restSec сек"
                val target = bikePowerTarget(profile, zone, powerFactor)
                val desc = "Разминка: 15 мин легко (Z1–Z2), плавно раскрутить каденс.\n" +
                    "Основная часть: $adjustedReps×$repLabel в $zoneText, $target. " +
                    "Отдых между отрезками: $restLabel — очень легко (Z1).\n" +
                    "Заминка: 10 мин очень легко (Z1)."
                add(
                    day, Sport.BIKE, type, title, desc, durationMin, target, load,
                    reps = adjustedReps, repSec = repSec, restSec = restSec, zoneIndex = zone,
                )
            }

            /**
             * Двойной пороговый день (Onus Athletics / норвежский метод): утром длинные
             * отрезки в нижней части пороговой зоны, через 5–8 ч — короткие чуть быстрее,
             * ближе к верхнему порогу. Две сессии в один день.
             */
            fun addDoubleThresholdDay(
                day: Int,
                titlePrefix: String,
                amReps: Int,
                amRepSec: Int,
                amRestSec: Int,
                amDuration: Int,
                amLoad: Double,
                pmReps: Int,
                pmRepSec: Int,
                pmRestSec: Int,
                pmDuration: Int,
                pmLoad: Double,
            ) {
                runQuality(
                    day, "threshold", "$titlePrefix (утро)", "Разминка 15 мин",
                    amReps, amRepSec, amRestSec, 4, "Z4 ниже ПАНО", "заминка 10 мин",
                    amDuration, amLoad,
                    "Двойной порог, 1-я сессия дня: длинные отрезки в нижней части порога. " +
                        thresholdCue(profile),
                    fastSecOffset = 8, slowSecOffset = 16,
                )
                runQuality(
                    day, "threshold", "$titlePrefix (вечер)", "Разминка 10 мин",
                    pmReps, pmRepSec, pmRestSec, 4, "Z4 ближе к верхнему порогу", "заминка 5 мин",
                    pmDuration, pmLoad,
                    "Двойной порог, 2-я сессия через 5–8 ч: короткие отрезки чуть быстрее. " +
                        thresholdCue(profile),
                    fastSecOffset = 0, slowSecOffset = 8,
                )
            }

            fun addHighRun(day: Int, focus: TrainingFocus, blockTitle: String) {
                when (focus) {
                    TrainingFocus.AEROBIC -> {
                        if (blockTitle == "Аэробный объём") {
                            runQuality(
                                day, "tempo", "Аэробный темп", "Разминка 15 мин", 2, 720, 180, 3,
                                "Z3 (аэробный темп)", "заминка 10 мин", 50, 70.0,
                                "Спокойный устойчивый темп ниже порога; можно говорить короткими фразами.",
                            )
                        } else {
                            runQuality(
                                day, "tempo", "Аэробный темп", "Разминка 15 мин", 3, 600, 180, 3,
                                "Z3 (аэробный темп)", "заминка 10 мин", 56, 80.0,
                                "Ровный темп, дыхание под контролем — это ещё аэробная работа.",
                            )
                        }
                    }
                    TrainingFocus.THRESHOLD -> {
                        when {
                            scheme == PeriodizationScheme.DOUBLE_THRESHOLD && hasSecondaryQuality && !recovery -> {
                                addDoubleThresholdDay(
                                    day, "Двойной порог №1",
                                    4, 360, 120, 55, 82.0,
                                    5, 120, 60, 38, 44.0,
                                )
                            }
                            scheme == PeriodizationScheme.NORWEGIAN_SINGLES -> {
                                if (blockTitle == "Втягивание в порог") {
                                    runQuality(
                                        day, "threshold", "Пороговая работа: 3×8 мин", "Разминка 15 мин",
                                        3, 480, 120, 4, "Z4 чуть ниже ПАНО", "заминка 10 мин", 52, 78.0,
                                        "Norwegian singles: ~24 мин пороговой работы. " + thresholdCue(profile),
                                    )
                                } else {
                                    runQuality(
                                        day, "threshold", "Пороговая работа: 3×10 мин", "Разминка 15 мин",
                                        3, 600, 120, 4, "Z4 чуть ниже ПАНО", "заминка 10 мин", 55, 86.0,
                                        "Norwegian singles: ~30 мин пороговой работы. " + thresholdCue(profile),
                                    )
                                }
                            }
                            blockTitle == "Втягивание в порог" -> runQuality(
                                day, "threshold", "Пороговая работа", "Разминка 15 мин",
                                2, 600, 120, 4, "Z4 чуть ниже ПАНО", "заминка 10 мин", 50, 78.0,
                                "Темп чуть медленнее порога, задача — привыкнуть к работе на ПАНО. " +
                                    thresholdCue(profile),
                            )
                            blockTitle == "Двойной порог" -> runQuality(
                                day, "threshold", "Пороговая работа №1", "Разминка 15 мин",
                                4, 360, 120, 4, "Z4 чуть ниже ПАНО", "заминка 10 мин", 56, 90.0,
                                thresholdCue(profile),
                            )
                            else -> runQuality(
                                day, "threshold", "Пороговая работа", "Разминка 15 мин",
                                3, 480, 120, 4, "Z4 чуть ниже ПАНО", "заминка 10 мин", 55, 86.0,
                                thresholdCue(profile),
                            )
                        }
                    }
                    TrainingFocus.THRESHOLD_VO2 -> runQuality(
                        day, "threshold", "Пороговая работа", "Разминка 15 мин", 3, 480, 120, 4,
                        "Z4 чуть ниже ПАНО", "заминка 10 мин", 55, 86.0, thresholdCue(profile),
                    )
                    TrainingFocus.VO2 -> {
                        val tail = "Темп задавайте от соревновательного темпа 3–5 км, а не от VO2max с часов (Onus Athletics)."
                        if (blockTitle == "Блок МПК №2") {
                            runQuality(
                                day, "vo2", "Интервалы VO2max", "Разминка 15 мин", 6, 180, 120, 5,
                                "Z5 (МПК)", "заминка 10 мин", 56, 96.0, tail,
                            )
                        } else {
                            runQuality(
                                day, "vo2", "Интервалы VO2max", "Разминка 15 мин", 5, 180, 120, 5,
                                "Z5 (МПК)", "заминка 10 мин", 52, 86.0, tail,
                            )
                        }
                    }
                    TrainingFocus.POLARIZED -> runQuality(
                        day, "vo2", "Интервалы VO2max", "Разминка 15 мин", 5, 180, 120, 5,
                        "Z5 (МПК)", "заминка 10 мин", 52, 86.0,
                        "Поляризованная неделя: остальные беговые тренировки — лёгкий объём Z1–Z2 " +
                            "(≤70 % макс. пульса). Темп быстрых отрезков — от соревновательного темпа 3–5 км.",
                    )
                    TrainingFocus.RACE_SPECIFIC -> runQuality(
                        day, "threshold", "Специфика гонки: темповые отрезки", "Разминка 15 мин", 4, 240, 120, 4,
                        "Z4 (гоночный темп)", "заминка 10 мин", 52, 80.0,
                        "Работайте в целевом темпе старта, без ускорений в конце отрезков.",
                        fastSecOffset = -5, slowSecOffset = 5,
                    )
                    else -> addEasyRun(day)
                }
            }

            fun addSecondQuality(day: Int, focus: TrainingFocus, blockTitle: String, ordinal: Int) {
                when (focus) {
                    TrainingFocus.POLARIZED -> runQuality(
                        day, "threshold", "Порог: темповые отрезки", "Разминка 15 мин", 2, 900, 180, 4,
                        "Z4 чуть ниже ПАНО", "заминка 10 мин", 56, 84.0,
                        "Вторая качественная недели: порог, без гонки за темпом. " + thresholdCue(profile),
                    )
                    TrainingFocus.THRESHOLD -> {
                        when {
                            scheme == PeriodizationScheme.NORWEGIAN_SINGLES -> {
                                if (ordinal >= 2) {
                                    runQuality(
                                        day, "threshold", "Пороговая работа: 10×3 мин", "Разминка 15 мин",
                                        10, 180, 60, 4, "Z4 чуть ниже ПАНО", "заминка 10 мин", 55, 84.0,
                                        "Norwegian singles: короткие отрезки, ~30 мин работы. " + thresholdCue(profile),
                                    )
                                } else {
                                    runQuality(
                                        day, "threshold", "Пороговая работа: 5×6 мин", "Разминка 15 мин",
                                        5, 360, 120, 4, "Z4 чуть ниже ПАНО", "заминка 10 мин", 55, 84.0,
                                        "Norwegian singles: ~30 мин пороговой работы. " + thresholdCue(profile),
                                    )
                                }
                            }
                            scheme == PeriodizationScheme.DOUBLE_THRESHOLD && hasSecondaryQuality && !recovery -> {
                                addDoubleThresholdDay(
                                    day, "Двойной порог №2",
                                    3, 480, 120, 54, 82.0,
                                    6, 120, 60, 38, 46.0,
                                )
                            }
                            blockTitle == "Втягивание в порог" -> runQuality(
                                day, "threshold", "Пороговая работа №2", "Разминка 15 мин", 2, 600, 120, 4,
                                "Z4 чуть ниже ПАНО", "заминка 10 мин", 48, 72.0,
                                "Вторая пороговая недели — короче первой. " + thresholdCue(profile),
                            )
                            blockTitle == "Двойной порог" -> runQuality(
                                day, "threshold", "Пороговая работа №2", "Разминка 15 мин", 4, 360, 120, 4,
                                "Z4 чуть ниже ПАНО", "заминка 10 мин", 54, 84.0,
                                "Вторая пороговая недели; следите за пульсом и самочувствием. " + thresholdCue(profile),
                            )
                            else -> runQuality(
                                day, "threshold", "Пороговая работа №2", "Разминка 15 мин", 3, 480, 120, 4,
                                "Z4 чуть ниже ПАНО", "заминка 10 мин", 52, 80.0, thresholdCue(profile),
                            )
                        }
                    }
                    TrainingFocus.THRESHOLD_VO2 -> {
                        if (scheme == PeriodizationScheme.NORWEGIAN_SINGLES) {
                            if (ordinal >= 2) {
                                runQuality(
                                    day, "threshold", "Пороговая работа: 5×6 мин", "Разминка 10 мин",
                                    5, 360, 120, 4, "Z4 чуть ниже ПАНО", "заминка 10 мин", 55, 82.0,
                                    "Norwegian singles: ~30 мин пороговой работы. " + thresholdCue(profile),
                                )
                            } else {
                                runQuality(
                                    day, "vo2", "Интервалы VO2max", "Разминка 15 мин", 5, 180, 120, 5,
                                    "Z5 (МПК)", "заминка 10 мин", 52, 84.0,
                                    "Темп задавайте от соревновательного темпа 3–5 км, а не от VO2max с часов (Onus Athletics).",
                                )
                            }
                        } else {
                            runQuality(
                                day, "vo2", "Интервалы VO2max", "Разминка 15 мин", 5, 180, 120, 5,
                                "Z5 (МПК)", "заминка 10 мин", 52, 84.0,
                                "Темп задавайте от соревновательного темпа 3–5 км, а не от VO2max с часов (Onus Athletics).",
                            )
                        }
                    }
                    TrainingFocus.RACE_SPECIFIC -> runQuality(
                        day, "threshold", "Пороговые отрезки", "Разминка 15 мин", 3, 480, 120, 4,
                        "Z4 (гоночный темп)", "заминка 10 мин", 52, 78.0,
                        "Работайте в целевом темпе старта.",
                        fastSecOffset = -5, slowSecOffset = 5,
                    )
                    else -> addEasyRun(day, 50, 50.0)
                }
            }

            // --- занятия по слотам недели ---
            for (slot in slots) {
                val day = slot.dayOffset
                when (slot.role) {
                    SlotRole.BIKE_QUALITY -> {
                        if (focus == TrainingFocus.TAPER || focus == TrainingFocus.RACE) {
                            add(
                                day, Sport.BIKE, "endurance", "Велосипед: аэробно",
                                "Разминка: 5 мин легко (Z1).\nОсновная часть: спокойная езда Z2, ровный каденс, пить каждые 15–20 мин.\nЗаминка: 5 мин очень легко (Z1).",
                                45, bikeHrTarget(profile, 1), 44.0, zoneIndex = 2,
                            )
                        } else if (focus == TrainingFocus.VO2 || block.schemeBlockTitle == "МПК 80/20") {
                            bikeQuality(
                                day, "bike_vo2", "Велосипед: VO2max", 5, 180, 180, 5,
                                "Z5 (105–115% FTP)", 62, 90.0,
                            )
                        } else {
                            bikeQuality(
                                day, "sweetspot", "Велосипед: sweet spot", 3, 720, 300, 4,
                                "88–92% FTP", 62, 90.0,
                            )
                        }
                    }
                    SlotRole.BIKE_LONG -> {
                        if (focus == TrainingFocus.TAPER || focus == TrainingFocus.RACE) {
                            add(
                                day, Sport.BIKE, "endurance", "Велосипед: аэробно",
                                "Разминка: 5 мин легко (Z1).\nОсновная часть: спокойная езда Z2, ровный каденс, без длинных подъёмов.\nЗаминка: 5 мин очень легко (Z1).",
                                50, bikeHrTarget(profile, 1), 46.0, zoneIndex = 2,
                            )
                        } else {
                            add(
                                day, Sport.BIKE, "long", "Длинная велотренировка",
                                "Разминка: 10 мин легко (Z1–Z2).\nОсновная часть: ровная езда Z2, каденс 85–95. Питание 60–80 г углеводов в час, если работа дольше 2 ч; пить каждые 15–20 мин.\nЗаминка: 10 мин очень легко (Z1).",
                                110, bikeHrTarget(profile, 1), 104.0, zoneIndex = 2,
                            )
                        }
                    }
                    SlotRole.BIKE_ENDURANCE -> {
                        if (focus == TrainingFocus.TAPER || focus == TrainingFocus.RACE) {
                            add(
                                day, Sport.BIKE, "endurance", "Велосипед: аэробно",
                                "Разминка: 5 мин легко (Z1).\nОсновная часть: спокойная езда Z2, ровный каденс, пить каждые 15–20 мин.\nЗаминка: 5 мин очень легко (Z1).",
                                45, bikeHrTarget(profile, 1), 38.0, zoneIndex = 2,
                            )
                        } else {
                            add(
                                day, Sport.BIKE, "endurance", "Велосипед: аэробно",
                                "Разминка: 10 мин легко (Z1–Z2).\nОсновная часть: ровная езда Z2, каденс 85–95; пить каждые 15–20 мин.\nЗаминка: 5 мин очень легко (Z1).",
                                75, bikeHrTarget(profile, 1), 64.0, zoneIndex = 2,
                            )
                        }
                    }
                    SlotRole.STRENGTH -> {
                        if (strengthWeekOk && focus != TrainingFocus.TAPER && focus != TrainingFocus.RACE) {
                            add(
                                day, Sport.STRENGTH, "strength", "Силовая тренировка (тяжёлая)",
                                "Разминка: 10 мин — суставная гимнастика, лёгкое кардио, 2–3 разминочных подхода.\n" +
                                    "Основная часть: тяжёлая силовая — 3–4 подхода по 5–6 повторов приседаний, румынской тяги, " +
                                    "выпадов и жима с весом ~80–85 % 1ПМ (без отказа). Отдых 2–3 мин между подходами.\n" +
                                    "Заминка: 5 мин — спокойная ходьба, растяжка.\n" +
                                    "Onus Athletics: ставить через несколько часов после качественной тренировки или в лёгкий день, " +
                                    "не перед ключевой сессией — тогда усталость попадает на лёгкие дни. В разгрузку и на подводке силовая снимается.",
                                40, "3–4×5–6 · 80–85 % 1ПМ", 32.0,
                            )
                        }
                    }
                    SlotRole.LONG -> when (focus) {
                        TrainingFocus.TAPER -> addLongRun(
                            day, 50, 52.0, "Короткая ровная пробежка Z2, без ускорений. Свежесть важнее объёма.",
                        )
                        TrainingFocus.RACE -> addLongRun(
                            day, 40, 36.0, "Лёгкая ровная пробежка Z2, без ускорений. Ноги должны быть свежими.",
                        )
                        else -> if (thresholdScheme) {
                            // Onus Athletics: длительная в пороговых схемах — просто более длинный лёгкий бег.
                            addLongRun(
                                day, 100, 95.0,
                                "Просто более длинный лёгкий бег: пульс не выше 70 % макс. (ограничитель, а не цель), " +
                                    "без ускорений и без прогрессии темпа.",
                                title = "Длинная лёгкая пробежка",
                            )
                        } else {
                            addLongRun(
                                day, 100, 95.0,
                                "Ровный лёгкий бег: пульс не выше 70 % макс. (ограничитель, а не цель), без ускорений в конце.",
                            )
                        }
                    }
                    SlotRole.HIGH -> when (focus) {
                        TrainingFocus.TAPER, TrainingFocus.RACE -> add(
                            day, Sport.RUN, "opener", "Открытие перед стартом",
                            "Разминка: 15 мин легко (Z1–Z2).\n" +
                                "Основная часть: 3×1 мин в темпе старта, отдых 2 мин трусцой/очень легко.\n" +
                                "Заминка: 5 мин очень легко. Не загоняйте себя.",
                            30, runPaceTarget(profile, 1.15, 1.30), 28.0,
                            reps = 3, repSec = 60, restSec = 120, zoneIndex = 4,
                        )
                        else -> addHighRun(day, focus, block.schemeBlockTitle)
                    }
                    SlotRole.EASY -> when (focus) {
                        TrainingFocus.TAPER -> addEasyRun(
                            day, 40, 40.0, desc = "Спокойный бег Z2, дыхание ровное, без ускорений.",
                        )
                        TrainingFocus.RACE -> addEasyRun(
                            day, 35, 34.0, desc = "Спокойный бег Z2, дыхание ровное, без ускорений.",
                        )
                        else -> if (thresholdScheme) {
                            // Onus Athletics: одна короткая быстрая сессия в неделю (горки/ускорения) на лёгком дне.
                            addEasyRun(
                                day, 45, 45.0,
                                title = "Лёгкий бег + короткие ускорения",
                                desc = "Очень легко: пульс не выше 70 % макс. (ограничитель, а не цель). В конце " +
                                    "6×20 сек короткие ускорения в горку или быстрые отрезки с полным отдыхом — " +
                                    "короткая быстрая сессия недели (Onus Athletics).",
                            )
                        } else {
                            addEasyRun(day)
                        }
                    }
                    SlotRole.EXTRA -> {
                        if (slot.qualitySlot > 0 && focus != TrainingFocus.TAPER && focus != TrainingFocus.RACE) {
                            addSecondQuality(day, focus, block.schemeBlockTitle, slot.qualitySlot)
                        } else {
                            when (focus) {
                                TrainingFocus.TAPER -> addEasyRun(day, 35, 32.0)
                                TrainingFocus.RACE -> addEasyRun(day, 30, 28.0)
                                else -> addEasyRun(day, 50, 50.0)
                            }
                        }
                    }
                }
            }

            // --- старты недели ---
            val weekRaces = races.filter { !it.date.isBefore(weekStart) && !it.date.isAfter(weekEnd) && !it.date.isBefore(today) }
            for (race in weekRaces) {
                draft.removeAll { it.date == race.date }
                draft.removeAll { it.date == race.date.minusDays(1) && it.type !in listOf("easy", "recovery") }
                val duration = raceDuration(profile, race)
                val load = when (race.priority) {
                    RacePriority.A -> 110.0
                    RacePriority.B -> 80.0
                    RacePriority.C -> 55.0
                }
                draft.add(
                    Workout(
                        userId = profile.userId,
                        sport = race.sport,
                        date = race.date,
                        type = "race",
                        title = "Старт: ${race.name}",
                        description = buildString {
                            append("Разминка: 15 мин легко (Z1–Z2) + 3–4 коротких ускорения и 2–3 мин в целевом темпе.\n")
                            append("Основная часть: старт, приоритет ${race.priority.key}. ")
                            if (race.distanceKm != null) append("Дистанция ${Fmt.one(race.distanceKm)} км. ")
                            append(
                                if (race.priority == RacePriority.A) {
                                    "Главный старт: разложите силы, первые 20% дистанции — спокойно; питание и питьё по плану."
                                } else {
                                    "Контрольный старт: отработайте питание и темп, без геройства."
                                }
                            )
                            append("\nЗаминка: 10 мин очень легко (Z1), затем восстановление и питание.")
                        },
                        durationMin = duration,
                        target = if (race.sport == Sport.RUN) {
                            runPaceTarget(profile, 1.0, 1.08)
                        } else {
                            bikePowerTarget(profile, 4)
                        },
                        load = load,
                        phase = block.title,
                        zoneIndex = if (race.priority == RacePriority.A) 4 else 3,
                    )
                )
                val openerDay = race.date.minusDays(1)
                if (!openerDay.isBefore(today)) {
                    draft.add(
                        Workout(
                            userId = profile.userId,
                            sport = race.sport,
                            date = openerDay,
                            type = "opener",
                            title = "Открытие перед стартом",
                            description = "Разминка: 15 мин легко (Z1–Z2).\n" +
                                "Основная часть: 3×1 мин в темпе старта, отдых 2 мин трусцой/очень легко.\n" +
                                "Заминка: 5 мин очень легко. Ноги должны быть свежими.",
                            durationMin = 28,
                            target = if (race.sport == Sport.RUN) runPaceTarget(profile, 1.1, 1.25) else bikeHrTarget(profile, 1),
                            load = 18.0,
                            phase = block.title,
                            reps = 3, repSec = 60, restSec = 120, zoneIndex = 4,
                        )
                    )
                }
            }

            // --- нормировка базовой недели под текущую форму (CTL), без недельных множителей ---
            val rawLoad = draft.filter { it.type != "race" }.sumOf { it.load }
            if (rawLoad > 0.0) {
                val baseTarget = maxOf(120.0, fatigue.ctl * 7.0 * athleteFactor)
                val ratio = (baseTarget / rawLoad).coerceIn(0.75, 1.45)
                for (i in draft.indices) {
                    val w = draft[i]
                    if (w.type == "race") continue
                    draft[i] = w.copy(
                        durationMin = (((w.durationMin * ratio) / 5.0).roundToInt().coerceAtLeast(3)) * 5,
                        load = (w.load * ratio * 10).roundToInt() / 10.0,
                    )
                }
            }

            // --- множитель недели: блок схемы/прогрессия, риск перегрузки, адаптация (первая неделя) ---
            val weeklyFactor = block.loadFactor *
                (if (fatigue.risk == RiskLevel.HIGH) 0.8 else 1.0) *
                (if (w == 0) feedback.weekFactor.coerceIn(0.85, 1.0) else 1.0)
            for (i in draft.indices) {
                val w = draft[i]
                if (w.type == "race") continue
                draft[i] = w.copy(
                    durationMin = maxOf(15, ((w.durationMin * weeklyFactor) / 5.0).roundToInt() * 5),
                    load = (w.load * weeklyFactor * 10).roundToInt() / 10.0,
                )
            }

            // --- разгрузочная неделя: качественные заменяются лёгкими, силовая снимается ---
            // (объём и нагрузка уже снижены множителем разгрузочного блока ~0.72)
            if (recovery) {
                val adjusted = ArrayList<Workout>(draft.size)
                for (w in draft) {
                    if (w.type == "race") {
                        adjusted.add(w)
                        continue
                    }
                    if (w.type == "strength") continue
                    if (w.type in QUALITY_TYPES) {
                        adjusted.add(
                            if (w.sport == Sport.BIKE) {
                                w.copy(
                                    type = "recovery",
                                    title = "Велосипед: восстановительно",
                                    description = "Разминка: 5 мин очень легко (Z1).\n" +
                                        "Основная часть: очень легко Z1, без подъёмов и ускорений. Разгрузочная неделя: нагрузка снижена.\n" +
                                        "Заминка: 5 мин очень легко (Z1).",
                                    target = bikeHrTarget(profile, 0),
                                    reps = 0, repSec = 0, restSec = 0, zoneIndex = 1,
                                    phase = block.title,
                                )
                            } else {
                                w.copy(
                                    type = "recovery",
                                    title = "Восстановительный бег",
                                    description = "Разминка: 5 мин очень легко.\n" +
                                        "Основная часть: очень легко, Z1–Z2, без ускорений. Разгрузочная неделя: объём и нагрузка снижены.\n" +
                                        "Заминка: 5 мин очень легко, растяжка.",
                                    target = runHrTarget(profile, 0),
                                    reps = 0, repSec = 0, restSec = 0, zoneIndex = 1,
                                    phase = block.title,
                                )
                            }
                        )
                    } else {
                        adjusted.add(w)
                    }
                }
                draft.clear()
                draft.addAll(adjusted)
            }

            result.addAll(draft)
        }

        return result.sortedWith(compareBy({ it.date }, { it.sport.ordinal }))
    }

    /**
     * Раскладывает занятия по дням недели.
     *  - Выбранные дни велотренировок ([Profile.bikeDaysMask]) занимают велосессии;
     *    при trainingDays ≥ 2 хотя бы один день остаётся беговым.
     *  - Беговые слоты: длительная (longRunDay), лёгкая, высокоинтенсивная (highIntensityDay),
     *    дополнительные качественные (поляризованная/двойной порог — один день, Norwegian singles — два),
     *    силовая (strengthDay), ещё лёгкие.
     * Количество занятий ограничено настройкой «дней в неделю».
     */
    private fun allocateSlots(profile: Profile, scheme: PeriodizationScheme): List<PlanSlot> {
        if ((profile.runDaysMask and 0x7F) != 0) return allocateSlotsByRunDays(profile, scheme)
        val trainingDays = profile.trainingDays.coerceIn(1, 7)
        val mask = profile.bikeDaysMask and 0x7F
        val bikeDays = (0..6).filter { (mask shr it) and 1 == 1 }
        val maxBike = if (trainingDays == 1) 1 else trainingDays - 1
        val usedBikeDays = bikeDays.take(maxBike.coerceAtLeast(0))
        val runBudget = (trainingDays - usedBikeDays.size).coerceAtLeast(0)

        val slots = ArrayList<PlanSlot>()
        val usedDays = HashSet<Int>()

        // --- велосипед ---
        usedBikeDays.forEachIndexed { i, day ->
            usedDays.add(day)
            val role = when {
                usedBikeDays.size == 1 -> if (trainingDays >= 3) SlotRole.BIKE_QUALITY else SlotRole.BIKE_ENDURANCE
                i == 0 && trainingDays >= 3 -> SlotRole.BIKE_QUALITY
                i == usedBikeDays.lastIndex -> if (trainingDays >= 4) SlotRole.BIKE_LONG else SlotRole.BIKE_ENDURANCE
                else -> SlotRole.BIKE_ENDURANCE
            }
            slots.add(PlanSlot(day, Sport.BIKE, role))
        }

        // --- бег и силовая на свободных (не вело) днях ---
        val allowed = (0..6).filter { it !in usedDays }.toSet()
        fun place(role: SlotRole, preferred: Int): Boolean {
            val day = nearestFreeDay(preferred, usedDays, allowed) ?: return false
            usedDays.add(day)
            slots.add(PlanSlot(day, if (role == SlotRole.STRENGTH) Sport.STRENGTH else Sport.RUN, role))
            return true
        }

        // Порядок важен: высокоинтенсивная ставится раньше лёгкой и на свой день,
        // иначе лёгкая занимает день highIntensityDay и качественная уезжает на другой день.
        if (runBudget >= 1) place(SlotRole.LONG, profile.longRunDay - 1)
        if (runBudget >= 3) place(SlotRole.HIGH, profile.highIntensityDay - 1)
        if (runBudget >= 2) place(SlotRole.EASY, 0)

        var remaining = runBudget - 3
        if (remaining > 0) {
            // Сколько дополнительных качественных дней можно поставить: 1 — поляризованной/двойному порогу,
            // 2 — пороговой неделе Onus / Norwegian singles (3 пороговые сессии в неделю).
            val maxSecondary = when (scheme) {
                PeriodizationScheme.POLARIZED, PeriodizationScheme.DOUBLE_THRESHOLD -> 1
                PeriodizationScheme.NORWEGIAN_SINGLES -> 2
                else -> 0
            }
            var placedSecondary = 0
            if (maxSecondary > 0) {
                // 1-я дополнительная качественная — четверг (после вторника), 2-я — суббота/пятница,
                // чтобы пороговые сессии не шли подряд (Onus Athletics: 3 пороговые в неделю через лёгкие дни).
                val secondaryPrefs = listOf(
                    listOf(3, 1, 4, 2, 5, 6, 0),
                    listOf(5, 4, 6, 2, 3, 1, 0),
                )
                while (placedSecondary < maxSecondary && remaining > 0 && placedSecondary < secondaryPrefs.size) {
                    for (pref in secondaryPrefs[placedSecondary]) {
                        val day = nearestFreeDay(pref, usedDays, allowed) ?: continue
                        usedDays.add(day)
                        placedSecondary++
                        slots.add(PlanSlot(day, Sport.RUN, SlotRole.EXTRA, qualitySlot = placedSecondary))
                        remaining--
                        break
                    }
                }
            }
            if (remaining > 0 && place(SlotRole.STRENGTH, profile.strengthDay - 1)) remaining--
            val extraPrefs = listOf(4, 2, 6, 1, 5, 3, 0)
            var pi = 0
            while (remaining > 0 && pi < extraPrefs.size) {
                if (place(SlotRole.EXTRA, extraPrefs[pi])) remaining--
                pi++
            }
        }
        return slots
    }

    /**
     * Явное расписание по дням недели: пользователь отмечает конкретные дни бега
     * ([Profile.runDaysMask]) и вело ([Profile.bikeDaysMask]).
     *  - На каждом выбранном дне бега ставится беговая сессия (длинная, лёгкая,
     *    качественная или дополнительная по схеме);
     *  - День, отмеченный и для бега, и для вело, занимает велосипед (бег в этот день не ставится);
     *  - Силовая ставится дополнительно в выбранный день силовой (если он не совпадает с бегом/вело —
     *    как отдельная тренировка в этот день; частота и подводка/разгрузка учитываются в недельном цикле).
     */
    private fun allocateSlotsByRunDays(profile: Profile, scheme: PeriodizationScheme): List<PlanSlot> {
        val bikeMask = profile.bikeDaysMask and 0x7F
        val bikeDays = (0..6).filter { (bikeMask shr it) and 1 == 1 }
        val bikeSet = bikeDays.toSet()
        val runMask = profile.runDaysMask and 0x7F
        val runDays = (0..6).filter { ((runMask shr it) and 1 == 1) && it !in bikeSet }
        val totalDays = bikeDays.size + runDays.size
        val slots = ArrayList<PlanSlot>()
        val usedDays = HashSet<Int>()

        bikeDays.forEachIndexed { i, day ->
            usedDays.add(day)
            val role = when {
                bikeDays.size == 1 -> if (totalDays >= 3) SlotRole.BIKE_QUALITY else SlotRole.BIKE_ENDURANCE
                i == 0 && totalDays >= 3 -> SlotRole.BIKE_QUALITY
                i == bikeDays.lastIndex -> if (totalDays >= 4) SlotRole.BIKE_LONG else SlotRole.BIKE_ENDURANCE
                else -> SlotRole.BIKE_ENDURANCE
            }
            slots.add(PlanSlot(day, Sport.BIKE, role))
        }

        val allowedRun = runDays.toSet()
        fun placeRun(role: SlotRole, preferred: Int): Boolean {
            val day = nearestFreeDay(preferred, usedDays, allowedRun) ?: return false
            usedDays.add(day)
            slots.add(PlanSlot(day, Sport.RUN, role))
            return true
        }

        val runBudget = runDays.size
        // HIGH раньше EASY: день высокоинтенсивной тренировки должен достаться качественной сессии,
        // а не лёгкому бегу (иначе при отсутствии понедельника EASY занимает вторник и HIGH уезжает).
        if (runBudget >= 1) placeRun(SlotRole.LONG, profile.longRunDay - 1)
        if (runBudget >= 3) placeRun(SlotRole.HIGH, profile.highIntensityDay - 1)
        if (runBudget >= 2) placeRun(SlotRole.EASY, 0)

        var remaining = runBudget - 3
        if (remaining > 0) {
            val maxSecondary = when (scheme) {
                PeriodizationScheme.POLARIZED, PeriodizationScheme.DOUBLE_THRESHOLD -> 1
                PeriodizationScheme.NORWEGIAN_SINGLES -> 2
                else -> 0
            }
            var placedSecondary = 0
            if (maxSecondary > 0) {
                val secondaryPrefs = listOf(
                    listOf(3, 1, 4, 2, 5, 6, 0),
                    listOf(5, 4, 6, 2, 3, 1, 0),
                )
                while (placedSecondary < maxSecondary && remaining > 0 && placedSecondary < secondaryPrefs.size) {
                    var placed = false
                    for (pref in secondaryPrefs[placedSecondary]) {
                        val day = nearestFreeDay(pref, usedDays, allowedRun) ?: continue
                        usedDays.add(day)
                        placedSecondary++
                        remaining--
                        slots.add(PlanSlot(day, Sport.RUN, SlotRole.EXTRA, qualitySlot = placedSecondary))
                        placed = true
                        break
                    }
                    if (!placed) break
                }
            }
            val extraPrefs = listOf(4, 2, 6, 1, 5, 3, 0)
            var pi = 0
            while (remaining > 0 && pi < extraPrefs.size) {
                if (placeRun(SlotRole.EXTRA, extraPrefs[pi])) remaining--
                pi++
            }
        }

        // Силовая — отдельной сессией в выбранный день (в недельном цикле учитывается частота/подводка/разгрузка).
        slots.add(PlanSlot((profile.strengthDay - 1).coerceIn(0, 6), Sport.STRENGTH, SlotRole.STRENGTH))
        return slots
    }

    private fun nearestFreeDay(preferred: Int, used: Set<Int>, allowed: Set<Int>): Int? {
        val pref = preferred.coerceIn(0, 6)
        for (delta in 0..6) {
            val forward = (pref + delta) % 7
            if (forward in allowed && forward !in used) return forward
            val backward = (pref - delta + 7) % 7
            if (backward in allowed && backward !in used) return backward
        }
        return null
    }

    private fun raceDuration(profile: Profile, race: Race): Int {
        val distance = race.distanceKm
        val minutes = when (race.sport) {
            Sport.RUN -> {
                val pace = race.targetSec?.let { if (distance != null && distance > 0) it / distance else null }
                    ?: profile.thresholdPaceSec?.toDouble()
                if (distance != null && pace != null) distance * pace * 1.05 / 60.0 else 60.0
            }
            Sport.BIKE -> if (distance != null) distance / 30.0 * 60.0 else 90.0
            Sport.STRENGTH -> 45.0
        }
        return minutes.roundToInt().coerceIn(25, 360)
    }

    private fun hrZone(profile: Profile, sport: Sport, index: Int): Pair<Int, Int>? {
        val zones = AthleteModelBuilder.buildHrZones(profile, sport)
        val z = zones.getOrNull(index) ?: return null
        return z.low to z.high
    }

    private fun runHrTarget(profile: Profile, zone: Int): String {
        val r = hrZone(profile, Sport.RUN, zone) ?: return "Ровный темп по дыханию"
        return "Пульс ${r.first}–${r.second}"
    }

    private fun bikeHrTarget(profile: Profile, zone: Int): String {
        val r = hrZone(profile, Sport.BIKE, zone) ?: return "Ровный темп по дыханию"
        return "Пульс ${r.first}–${r.second}"
    }

    /**
     * Верхняя граница лёгкого/длительного бега по Onus Athletics: не выше ~70 % максимального пульса.
     * Это ограничитель («speed limit»), а не целевая зона; если максимум неизвестен — ~78 % от ПАНО.
     */
    private fun easyHrTarget(profile: Profile): String {
        val maxHr = profile.hrMaxRun
        val lthr = profile.lthrRun
        val cap = when {
            maxHr != null && maxHr > 0 -> (maxHr * 0.70).roundToInt()
            lthr != null && lthr > 0 -> (lthr * 0.78).roundToInt()
            else -> null
        }
        return if (cap != null) "Пульс до $cap (≤70 % макс.)" else "Очень легко, по дыханию"
    }

    private fun runPaceTarget(profile: Profile, fastFactor: Double, slowFactor: Double): String {
        val t = profile.thresholdPaceSec ?: return "Темп по дыханию"
        val fast = (t * fastFactor).roundToInt()
        val slow = (t * slowFactor).roundToInt()
        return "Темп ${Fmt.paceShort(fast)}–${Fmt.paceShort(slow)} /км"
    }

    /** Темп как смещение в секундах на км от темпа ПАНО (например, +5…+15 с/км — чуть ниже порога). */
    private fun runPaceOffsetTarget(
        profile: Profile,
        fastOffsetSec: Int,
        slowOffsetSec: Int,
        slowdown: Double = 0.0,
    ): String {
        val t = profile.thresholdPaceSec ?: return "Темп по дыханию"
        val base = t * (1.0 + slowdown)
        val fast = (base + fastOffsetSec).roundToInt()
        val slow = (base + slowOffsetSec).roundToInt()
        return "Темп ${Fmt.paceShort(fast)}–${Fmt.paceShort(slow)} /км"
    }

    /**
     * Подсказка для пороговых тренировок по Onus Athletics: работать чуть ниже верхнего порога (LT2),
     * а не на пределе; пульс — потолок на 10–15 ниже ПАНО, а не цель.
     */
    private fun thresholdCue(profile: Profile): String {
        val lthr = profile.lthrRun
        val hr = if (lthr != null && lthr > 20) ", пульс ≤ ${lthr - 10} (на 10–15 ниже ПАНО)" else ""
        return "Чуть ниже верхнего порога: ~10 с/км медленнее ПАНО, RPE 5/10$hr; " +
            "заканчивать с ощущением «могу ещё один отрезок»."
    }

    /** Целевая мощность: Z5 — 105–115% FTP, Z4 (sweet spot) — 88–92% FTP; factor — поправка адаптации. */
    private fun bikePowerTarget(profile: Profile, zone: Int, factor: Double = 1.0): String {
        val ftp = profile.ftpWatts
        return if (ftp != null && ftp > 0) {
            val k = factor.coerceIn(0.8, 1.0)
            if (zone >= 5) {
                "Мощность ${(ftp * 1.05 * k).roundToInt()}–${(ftp * 1.15 * k).roundToInt()} Вт"
            } else {
                "Мощность ${(ftp * 0.88 * k).roundToInt()}–${(ftp * 0.92 * k).roundToInt()} Вт"
            }
        } else {
            bikeHrTarget(profile, if (zone >= 5) 4 else if (zone >= 4) 2 else 1)
        }
    }
}
