package com.startline.app.domain

import com.startline.app.data.Activity
import com.startline.app.data.Fmt
import com.startline.app.data.Sport
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/** Оценка текущих порогов бега по гонкам и пороговым интервалам, с основанием и датой. */
data class ThresholdEstimate(
    val paceSec: Int? = null,
    val lthrRun: Int? = null,
    /** Основание для темпа: «гонки 20.11.2026» или «интервальной тренировки …». */
    val paceBasis: String? = null,
    val paceBasisDate: LocalDate? = null,
    val hrBasis: String? = null,
    val hrBasisDate: LocalDate? = null,
    /** Готовая строка: «Текущий темп ПАНО примерно 4:15 /км, на основании гонки …». */
    val paceSummary: String? = null,
    val hrSummary: String? = null,
    val raceCount: Int = 0,
    val intervalCount: Int = 0,
    /** Ровные тренировки, вручную включённые галочкой «Учитывать в расчётах» (как гонки). */
    val includedCount: Int = 0,
) {
    val hasData: Boolean get() = paceSec != null || lthrRun != null
}

/**
 * Расчёт текущих порогов бега (темп и пульс ПАНО) без сети, по уже загруженным данным:
 *  - гонки (отметка «гонка»): темп пересчитывается к порогу по дистанции
 *    (5 км ×1.055, 10 км ×1.015, полумарафон ×0.975, марафон ×0.93), пульс — по длительности;
 *  - вручную включённые тренировки (галочка «Учитывать в расчётах»): ровный бег считается
 *    как гонка (вес зависит от RPE; при низком RPE пульс не искажает ПАНО), а явные
 *    интервалы разбираются по рабочим отрезкам с поправкой и весом по RPE;
 *  - свежие результаты весят больше (затухание ∝ exp(−возраст/120 дней)),
 *    итог — взвешенное среднее; в основании указывается самый весомый источник и его дата.
 * Автоматически учитываются только гонки (включая подтип RACE); остальные тренировки —
 * после галочки «Учитывать в расчётах».
 */
object ThresholdEstimator {

    private enum class Kind { RACE, INTERVAL, INCLUDED_RUN }

    private data class Candidate(
        val kind: Kind,
        val date: LocalDate,
        val title: String,
        val paceSec: Double?,
        val lthr: Int?,
        val weight: Double,
    )

    fun estimate(activities: List<Activity>, today: LocalDate = LocalDate.now()): ThresholdEstimate {
        val candidates = ArrayList<Candidate>()
        var raceCount = 0
        var intervalCount = 0
        var includedCount = 0

        for (a in activities) {
            if (a.sport != Sport.RUN || a.date.isAfter(today)) continue
            val age = ChronoUnit.DAYS.between(a.date, today).coerceAtLeast(0)
            val recency = exp(-age / 120.0).coerceAtLeast(0.08)

            if (a.isRace) {
                val c = raceCandidate(a)?.takeIf { it.weight > 0 }?.let {
                    it.copy(weight = it.weight * 3.0 * recency)
                }
                if (c != null) {
                    candidates.add(c)
                    raceCount++
                }
                continue
            }

            if (a.includeInCalc) {
                val manual = when {
                    a.intervals?.structured == true -> includedIntervalCandidate(a)
                    // Интервальная по названию, но отрезков нет — общий темп не выдаём за гонку.
                    IntervalSessions.looksLikeIntervals(a) -> null
                    else -> includedSteadyCandidate(a)
                }
                if (manual != null) {
                    candidates.add(manual.copy(weight = manual.weight * recency))
                    when (manual.kind) {
                        Kind.INTERVAL -> intervalCount++
                        Kind.INCLUDED_RUN -> includedCount++
                        else -> {}
                    }
                }
            }
            // Автоматически в расчёт идут только гонки (включая подтип RACE);
            // остальные тренировки — только по галочке «Учитывать в расчётах».
        }

        if (candidates.isEmpty()) return ThresholdEstimate()

        val paceCandidates = candidates.filter { it.paceSec != null && it.paceSec!! in 120.0..600.0 }
        val hrCandidates = candidates.filter { it.lthr != null && it.lthr!! in 110..220 }

        val paceAvg = weightedAverage(paceCandidates.map { it.paceSec!! to it.weight })
        val paceRounded = paceAvg?.let { ((it / 5.0).roundToInt() * 5).coerceIn(120, 600) }
        val paceBasis = paceCandidates.maxByOrNull { it.weight }

        val hrAvg = weightedAverage(hrCandidates.map { it.lthr!!.toDouble() to it.weight })
        val hrRounded = hrAvg?.let { it.roundToInt().coerceIn(110, 220) }
        val hrBasis = hrCandidates.maxByOrNull { it.weight }

        val paceLabel = paceBasis?.let { basisLabel(it) }
        val hrLabel = hrBasis?.let { basisLabel(it) }

        return ThresholdEstimate(
            paceSec = paceRounded,
            lthrRun = hrRounded,
            paceBasis = paceLabel,
            paceBasisDate = paceBasis?.date,
            hrBasis = hrLabel,
            hrBasisDate = hrBasis?.date,
            paceSummary = if (paceRounded != null && paceBasis != null) {
                "Текущий темп ПАНО примерно ${Fmt.paceShort(paceRounded)} /км, " +
                    "на основании ${paceLabel!!} (${agoText(paceBasis.date, today)})."
            } else {
                null
            },
            hrSummary = if (hrRounded != null && hrBasis != null) {
                "Текущий пульс ПАНО примерно $hrRounded уд/мин, " +
                    "на основании ${hrLabel!!} (${agoText(hrBasis.date, today)})."
            } else {
                null
            },
            raceCount = raceCount,
            intervalCount = intervalCount,
            includedCount = includedCount,
        )
    }

    private fun raceCandidate(a: Activity, minDistanceM: Double = 3000.0): Candidate? {
        if (a.movingSec < 600 || a.distanceM < minDistanceM) return null
        val km = a.distanceM / 1000.0
        val racePace = a.movingSec / km
        if (racePace !in 150.0..420.0) return null
        val pace = raceToThresholdPace(racePace, km)
        // Средний пульс марафона/сверхдлинной гонки (> 2 ч) плохо показывает ПАНО
        // (дрейф, гликоген, жара) — такие гонки используем для темпа, но не для пульса.
        val lthr = a.avgHr
            ?.takeIf { a.movingSec <= 120 * 60 && it in 125..215 }
            ?.let { raceHrToLthr(it, a.movingSec) }
            ?.takeIf { it in 110..220 }
        return Candidate(
            kind = Kind.RACE,
            date = a.date,
            title = a.name,
            paceSec = pace,
            lthr = lthr,
            weight = 1.0,
        )
    }

    /**
     * Ровная тренировка, вручную включённая галочкой «Учитывать в расчётах»:
     * считается как гонка (пересчёт темпа по дистанции и пульса по длительности),
     * но вес зависит от RPE; при RPE ≤ 4 пульс не используется (лёгкий бег не показывает ПАНО).
     */
    private fun includedSteadyCandidate(a: Activity): Candidate? {
        if (a.movingSec < 600 || a.distanceM < 2500) return null
        val km = a.distanceM / 1000.0
        val avgPace = a.movingSec / km
        if (avgPace !in 150.0..420.0) return null
        val rpe = a.rpe
        val lthr = a.avgHr
            ?.takeIf { it in 125..215 }
            ?.let { hr ->
                when {
                    rpe != null && rpe <= 4 -> null
                    rpe != null && rpe in 5..6 -> hr
                    else -> raceHrToLthr(hr, a.movingSec)
                }
            }
            ?.takeIf { it in 110..220 }
        val weight = when {
            rpe == null -> 1.5
            rpe <= 4 -> 0.1
            rpe <= 6 -> 1.2
            else -> 2.5
        }
        return Candidate(
            kind = Kind.INCLUDED_RUN,
            date = a.date,
            title = a.name,
            paceSec = raceToThresholdPace(avgPace, km),
            lthr = lthr,
            weight = weight,
        )
    }

    /**
     * Интервальная тренировка, вручную включённая галочкой: поправка к темпу рабочих
     * отрезков и вес — по RPE (5 — порог, 8–10 — быстрее порога, 3–4 — медленнее).
     */
    private fun includedIntervalCandidate(a: Activity): Candidate? {
        val intervals = a.intervals ?: return null
        if (intervals.reps < 2) return null
        val workPace = intervals.paceSec ?: return null
        if (workPace !in 120.0..600.0) return null
        val rpe = a.rpe
        val n = a.name.lowercase()
        val belowThreshold = n.contains("до пано") || n.contains("до  пано") ||
            n.contains("ниже пано") || n.contains("ниже порога")
        val paceOffset = includedIntervalPaceOffset(rpe) + if (belowThreshold) -4.0 else 0.0
        val lthr = intervals.avgHr
            ?.takeIf { it in 110..210 }
            ?.let { base ->
                var hr = base
                if (intervals.repSec < 180) hr += 3 else if (intervals.repSec < 240) hr += 1
                when {
                    rpe != null && rpe >= 9 -> hr -= 4
                    rpe == 8 -> hr -= 2
                    rpe != null && rpe <= 4 -> hr += 2
                }
                hr
            }
            ?.takeIf { it in 110..220 }
        val weight = when {
            rpe == null -> 1.5
            rpe <= 4 -> 0.2
            rpe in 5..7 -> 2.2
            rpe == 8 -> 1.8
            else -> 1.4
        }
        return Candidate(
            kind = Kind.INTERVAL,
            date = a.date,
            title = a.name,
            paceSec = workPace + paceOffset,
            lthr = lthr,
            weight = weight,
        )
    }

    /** Поправка темпа рабочих отрезков к порогу по RPE (сек/км). */
    fun includedIntervalPaceOffset(rpe: Int?): Double = when (rpe) {
        null -> 8.0
        1 -> -20.0
        2 -> -16.0
        3 -> -12.0
        4 -> -8.0
        5 -> 0.0
        6 -> 5.0
        7 -> 8.0
        8 -> 15.0
        9 -> 22.0
        else -> 30.0
    }

    /** Перевод соревновательного темпа к пороговому (сек/км) по дистанции. */
    fun raceToThresholdPace(racePaceSec: Double, distanceKm: Double): Double {
        val factor = when {
            distanceKm <= 0.0 -> 1.0
            distanceKm <= 5.0 -> 1.055
            distanceKm <= 10.0 -> logInterpolate(distanceKm, 5.0, 1.055, 10.0, 1.015)
            // Небольшой запас по GPS-дистанции: полумарафон 21.2 км и марафон 42.4 км
            // не должны проваливаться в следующий коэффициент.
            distanceKm <= 22.0 -> logInterpolate(distanceKm, 10.0, 1.015, 21.0975, 0.975)
            distanceKm <= 43.0 -> logInterpolate(distanceKm, 21.0975, 0.975, 42.195, 0.93)
            else -> 0.90
        }
        return racePaceSec * factor
    }

    /** Пульс ПАНО по среднему пульсу гонки с поправкой на длительность. */
    fun raceHrToLthr(avgHr: Int, movingSec: Int): Int {
        val minutes = movingSec / 60.0
        val delta = when {
            minutes <= 25 -> -6
            minutes <= 40 -> -4
            minutes <= 60 -> -2
            minutes <= 100 -> 0
            minutes <= 150 -> 2
            else -> 5
        }
        return avgHr + delta
    }

    private fun logInterpolate(x: Double, x1: Double, y1: Double, x2: Double, y2: Double): Double {
        if (x <= x1) return y1
        if (x >= x2) return y2
        val t = ln(x / x1) / ln(x2 / x1)
        return y1 + (y2 - y1) * t
    }

    private fun weightedAverage(values: List<Pair<Double, Double>>): Double? {
        if (values.isEmpty()) return null
        val total = values.sumOf { it.second }
        if (total <= 0.0) return null
        return values.sumOf { it.first * it.second } / total
    }

    private fun basisLabel(c: Candidate): String = when (c.kind) {
        Kind.RACE -> "гонки ${Fmt.dateShort(c.date)}"
        Kind.INTERVAL -> "интервальной тренировки «${c.title.take(42)}» ${Fmt.dateShort(c.date)}"
        Kind.INCLUDED_RUN -> "учтённой тренировки «${c.title.take(42)}» ${Fmt.dateShort(c.date)}"
    }

    /** «сегодня», «9 дней назад», «1 мес. 9 дней назад» — как в примере пользователя. */
    fun agoText(date: LocalDate, today: LocalDate): String {
        val days = ChronoUnit.DAYS.between(date, today).coerceAtLeast(0)
        return when {
            days == 0L -> "сегодня"
            days < 30 -> "$days ${pluralDays(days)} назад"
            days < 365 -> {
                val months = days / 30
                val rest = days % 30
                if (rest == 0L) "$months мес. назад"
                else "$months мес. $rest ${pluralDays(rest)} назад"
            }
            else -> {
                val years = days / 365
                val months = ((days % 365) / 30).toInt()
                val one = if (years % 10 == 1L && years % 100 != 11L) "год" else if (years % 10 in 2..4) "года" else "лет"
                if (months == 0) "$years $one назад" else "$years $one $months мес. назад"
            }
        }
    }

    private fun pluralDays(n: Long): String = when {
        n % 10 == 1L && n % 100 != 11L -> "день"
        n % 10 in 2..4 && n % 100 !in 12..14 -> "дня"
        else -> "дней"
    }
}
