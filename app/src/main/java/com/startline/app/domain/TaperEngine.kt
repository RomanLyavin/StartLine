package com.startline.app.domain

import com.startline.app.data.DEFAULT_TAPER_PCTS
import com.startline.app.data.Fmt
import com.startline.app.data.Race
import com.startline.app.data.parseTaperPcts
import java.time.LocalDate

/**
 * Шаг плана подводки к соревнованию (тейпера).
 * volumePct — рекомендуемый процент от обычного тренировочного объёма.
 */
data class TaperStep(
    val phase: String,
    val fromDay: Long,
    val toDay: Long,
    val volumePct: Int,
    val intensity: String,
    val note: String,
)

data class TaperPlan(
    val race: Race?,
    val daysLeft: Long?,
    val current: TaperStep?,
    val steps: List<TaperStep>,
    val recommendation: String,
) {
    val hasRace: Boolean get() = race != null
}

/**
 * Классическая ступенчатая подводка: объём падает, интенсивность
 * сохраняется. Используется ближайший старт из календаря пользователя,
 * для которого тейпер не отключён вручную ([Race.taperDisabled]).
 * Проценты объёма ступеней настраиваются в профиле ([pcts]: подводка 1, 2, 3 и стартовая неделя).
 */
object TaperEngine {
    /** Ступени подводки с заданными процентами объёма (5..100). */
    fun steps(pcts: List<Int> = DEFAULT_TAPER_PCTS): List<TaperStep> {
        val p = normalize(pcts)
        val total = listOf(
            TaperStep(
                "База",
                21, Long.MAX_VALUE,
                100,
                "Обычная",
                "Тренируйтесь по плану, накопление нагрузки.",
            ),
            TaperStep(
                "Подводка 1",
                14, 20,
                p[0],
                "Обычная + темп",
                volumeNote(p[0], "сохраните одну темповую сессию"),
            ),
            TaperStep(
                "Подводка 2",
                7, 13,
                p[1],
                "Пороговая",
                volumeNote(p[1], "добавьте короткие отрезки у порога"),
            ),
            TaperStep(
                "Подводка 3",
                3, 6,
                p[2],
                "Соревновательный темп",
                volumeNote(p[2], "одна тренировка в темпе старта"),
            ),
            TaperStep(
                "Стартовая неделя",
                1, 2,
                p[3],
                "Лёгкая + ускорения",
                volumeNote(p[3], "только короткие ускорения, много отдыха, контроль самочувствия"),
            ),
            TaperStep(
                "День гонки",
                0, 0,
                0,
                "По плану старта",
                "Разминка, старт, заминка. Тренировочной нагрузки нет.",
            ),
        )
        return total
    }

    private fun normalize(pcts: List<Int>): List<Int> =
        DEFAULT_TAPER_PCTS.mapIndexed { i, d -> pcts.getOrNull(i)?.takeIf { it in 5..100 } ?: d }

    private fun volumeNote(pct: Int, tail: String): String {
        val cut = 100 - pct
        val head = when {
            cut <= 0 -> "Объём без снижения"
            else -> "Сократите объём на $cut%"
        }
        return "$head, $tail."
    }

    fun plan(
        races: List<Race>,
        today: LocalDate = LocalDate.now(),
        pcts: List<Int> = DEFAULT_TAPER_PCTS,
    ): TaperPlan {
        val stepList = steps(pcts)
        val upcoming = races
            .filter { !it.date.isBefore(today) && !it.taperDisabled }
            .minByOrNull { it.date }
        if (upcoming == null) {
            val hasDisabled = races.any { !it.date.isBefore(today) && it.taperDisabled }
            return TaperPlan(
                race = null,
                daysLeft = null,
                current = null,
                steps = stepList,
                recommendation = if (hasDisabled) {
                    "Для ближайших стартов тейпер отключён вручную. Включите его в карточке старта в календаре."
                } else {
                    "Добавьте старт в календарь, чтобы получить план подводки."
                },
            )
        }
        val days = java.time.temporal.ChronoUnit.DAYS.between(today, upcoming.date)
        val current = stepList.firstOrNull { days in it.fromDay..it.toDay }
        val text = if (current == null) {
            "До старта ${days} дн. Следуйте обычному плану."
        } else {
            "${current.phase}: ${current.note}"
        }
        return TaperPlan(
            race = upcoming,
            daysLeft = days,
            current = current,
            steps = stepList,
            recommendation = "До старта «${upcoming.name}» (${Fmt.dateFull(upcoming.date)}) — ${days} дн. $text",
        )
    }

    /** Проценты тейпера из профиля (строкой в БД). */
    fun planFromProfile(races: List<Race>, today: LocalDate, taperPcts: String?): TaperPlan =
        plan(races, today, parseTaperPcts(taperPcts))
}
