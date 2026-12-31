package com.startline.app.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class Sport(val key: String, val label: String) {
    RUN("run", "Бег"),
    BIKE("bike", "Велосипед"),
    STRENGTH("strength", "Сила");

    companion object {
        fun fromKey(key: String?): Sport? = entries.firstOrNull { it.key == key }

        fun fromIcu(type: String?): Sport? = when (type) {
            "Run", "VirtualRun", "TrailRun" -> RUN
            "Ride", "VirtualRide", "MountainBikeRide", "GravelRide", "TrackRide",
            "Cyclocross", "EBikeRide" -> BIKE
            else -> null
        }

        /**
         * Тип активности из сервисов часов (Amazfit, Garmin, Huawei, Polar).
         * Имена различаются, поэтому сравнение идёт по нормализованному значению.
         */
        fun fromWatchType(type: String?): Sport? {
            val t = type.orEmpty().trim().lowercase()
            return when {
                t in setOf("run", "running", "trail_run", "trailrunning", "athletics", "indoor_running") -> RUN
                t in setOf("bike", "cycling", "ride", "mountain_bike", "mtb", "indoor_cycling",
                    "gravel", "cyclocross", "ebike", "bicycling") -> BIKE
                t in setOf("strength", "strength_training", "strengthtraining", "gym", "functional") -> STRENGTH
                else -> null
            }
        }
    }
}

enum class RacePriority(val key: String, val label: String, val hint: String) {
    A("A", "A", "Главный старт сезона"),
    B("B", "B", "Контрольный старт"),
    C("C", "C", "Тренировочный старт");

    companion object {
        fun fromKey(key: String?): RacePriority =
            entries.firstOrNull { it.key == key } ?: C
    }
}

data class User(
    val id: Long,
    val email: String,
)

data class Profile(
    val userId: Long = 0,
    val name: String = "",
    val heightCm: Int? = null,
    val weightKg: Double? = null,
    val age: Int? = null,
    val sex: String = "M",
    val hrMaxRun: Int? = null,
    val hrMaxBike: Int? = null,
    val hrRest: Int? = null,
    val lthrRun: Int? = null,
    val lthrBike: Int? = null,
    val thresholdPaceSec: Int? = null,
    val ftpWatts: Int? = null,
    val intervalsId: String = "0",
    val intervalsKey: String = "",
    val trainingDays: Int = 6,
    val longRunDay: Int = 6,
    val highIntensityDay: Int = 2,
    val strengthDay: Int = 4,
    /** Частота силовых: 1 — каждую неделю, 2 — раз в 2 недели и т. д. */
    val strengthEveryWeeks: Int = 1,
    val aiBaseUrl: String = "https://openrouter.ai/api/v1",
    val aiModel: String = "deepseek/deepseek-chat-v3-0324:free",
    val aiKey: String = "",
    /** Не отправлять в ИИ названия стартов и прочие имена (обезличивание запроса). */
    val aiAnonymize: Boolean = true,
    /** Ключ схемы периодизации (PeriodizationScheme.key). */
    val periodization: String = "VOLUME_FIRST",
    /** Сколько нагрузочных недель подряд идёт до одной разгрузочной (1..4). */
    val loadWeeksBeforeUnload: Int = 3,
    /** Битовая маска дней велотренировок: бит 0 — понедельник … бит 6 — воскресенье. */
    val bikeDaysMask: Int = 0,
    /** Битовая маска дней беговых тренировок: бит 0 — понедельник … бит 6 — воскресенье (0 — авто). */
    val runDaysMask: Int = 0,
    /** Понедельник (epochDay), с которого отсчитываются блоки и волны разгрузок. */
    val waveAnchorEpochDay: Long = 0L,
    /** Проценты объёма ступеней тейпера (через запятую): подводка 1, 2, 3 и стартовая неделя. */
    val taperPcts: String = "80,60,40,30",
) {
    /** Четыре процента объёма ступеней тейпера (значения 5..100; некорректные заменяются на стандартные). */
    fun taperPercentages(): List<Int> = parseTaperPcts(taperPcts)

    val isFilled: Boolean
        get() = name.isNotBlank() && weightKg != null && hrMaxRun != null && hrRest != null &&
            lthrRun != null && lthrBike != null && thresholdPaceSec != null

    fun ageGroup(): String = when {
        age == null -> "возраст не указан"
        age < 30 -> "18–29"
        age < 40 -> "30–39"
        age < 50 -> "40–49"
        age < 60 -> "50–59"
        else -> "60+"
    }
}

data class Activity(
    val id: String,
    val userId: Long,
    val sport: Sport,
    val name: String,
    val date: LocalDate,
    val startLocal: String,
    val startEpoch: Long,
    val distanceM: Double,
    val movingSec: Int,
    val elapsedSec: Int,
    val load: Double,
    val avgHr: Int?,
    val maxHr: Int?,
    val avgSpeed: Double?,
    val elevationM: Double?,
    val calories: Int?,
    val avgPower: Int?,
    val normPower: Int?,
    val ctl: Double?,
    val atl: Double?,
    /** Признак «гонка»: тренировка отмечена как старт (источник — intervals.icu или часы). */
    val isRace: Boolean = false,
    /** Откуда попала тренировка: intervals.icu или подключённые часы. */
    val source: String = "intervals",
    /** Показатель воспринимаемой нагрузки (RPE) 1–10 из intervals.icu (icu_rpe); null — не задан. */
    val rpe: Int? = null,
    /** Сводка рабочих отрезков интервальной тренировки (из intervals.icu); null — не загружена. */
    val intervals: ActivityIntervals? = null,
    /** Ручная галочка «Учитывать в расчётах» (глубокий разбор: ровный бег как гонка, интервалы по RPE). */
    val includeInCalc: Boolean = false,
    /** Тренировка на тренажёре/дорожке (поле trainer intervals.icu); не считается гонкой по названию. */
    val isTrainer: Boolean = false,
    /** RPE задан вручную в приложении (хранится отдельно и имеет приоритет над значением из intervals.icu). */
    val rpeManual: Boolean = false,
)

/** Стандартные проценты объёма ступеней тейпера: подводка 1, 2, 3 и стартовая неделя. */
val DEFAULT_TAPER_PCTS: List<Int> = listOf(80, 60, 40, 30)

/** Разбирает строку процентов тейпера; всегда возвращает 4 значения в диапазоне 5..100. */
fun parseTaperPcts(raw: String?): List<Int> {
    val parts = raw.orEmpty().split(",").map { it.trim().toIntOrNull() }
    return DEFAULT_TAPER_PCTS.mapIndexed { index, fallback ->
        val v = parts.getOrNull(index)
        if (v != null && v in 5..100) v else fallback
    }
}

/** Строка процентов тейпера для хранения в профиле. */
fun formatTaperPcts(values: List<Int>): String =
    DEFAULT_TAPER_PCTS.mapIndexed { index, fallback ->
        val v = values.getOrNull(index)
        if (v != null && v in 5..100) v else fallback
    }.joinToString(",")

/** GPS-точка трека (широта/долгота, градусы). */
data class GeoPoint(val lat: Double, val lon: Double)

/**
 * Сводка рабочих отрезков интервальной тренировки из intervals.icu.
 * Нужна для оценки текущих порогов по качественным сессиям, а не только по гонкам.
 */
data class ActivityIntervals(
    val reps: Int,
    val repSec: Int,
    /** Средний темп рабочих отрезков, сек/км (для бега). */
    val paceSec: Double?,
    /** Средний пульс рабочих отрезков, уд/мин. */
    val avgHr: Int?,
    val label: String = "",
    /** Разминка (длинные краевые WORK-отрезки, исключённые из повторов), сек. */
    val warmupSec: Int = 0,
    /** Заминка (длинные краевые WORK-отрезки), сек. */
    val cooldownSec: Int = 0,
    /** Число и суммарная длительность пауз/восстановлений между рабочими отрезками. */
    val restCount: Int = 0,
    val restSec: Int = 0,
    /** true — найдены явные повторяющиеся рабочие отрезки + отдых/разминка/заминка. */
    val structured: Boolean = false,
    /** Версия разбора: 1 — сводка v7 без разминки/заминки/structured, 2 — глубокий разбор. */
    val analysisVersion: Int = 2,
)

data class WellnessDay(
    val date: LocalDate,
    val ctl: Double?,
    val atl: Double?,
    val rampRate: Double?,
    val restingHr: Int?,
    val weightKg: Double?,
    val sleepSecs: Int?,
    val sleepScore: Double?,
)

data class Race(
    val id: Long = 0,
    val userId: Long,
    val sport: Sport,
    val name: String,
    val date: LocalDate,
    val priority: RacePriority,
    val distanceKm: Double? = null,
    val targetSec: Int? = null,
    val notes: String = "",
    /** Тейпер (подводка) для этого старта отключён вручную: не цель подводки и не создаёт недели подводки/специфики. */
    val taperDisabled: Boolean = false,
) {
    fun daysLeft(today: LocalDate = LocalDate.now()): Long = ChronoUnit.DAYS.between(today, date)
}

data class Workout(
    val id: Long = 0,
    val userId: Long,
    val sport: Sport,
    val date: LocalDate,
    val type: String,
    val title: String,
    val description: String,
    val durationMin: Int,
    val target: String,
    val load: Double,
    val phase: String,
    /** Структура интервальной работы: число повторов (0 — без повторов). */
    val reps: Int = 0,
    /** Длительность одного повтора, сек. */
    val repSec: Int = 0,
    /** Отдых между повторами, сек. */
    val restSec: Int = 0,
    /** Целевая пульсовая зона 1..5 (0 — не задана). */
    val zoneIndex: Int = 0,
    /** id исходной пропущенной тренировки, если эта запись создана переносом. */
    val rescheduledFromId: Long = 0,
)

/** Причина пропуска запланированной тренировки. */
enum class MissedReason(val key: String, val label: String) {
    ILLNESS("illness", "Болезнь"),
    INJURY("injury", "Травма"),
    NO_TIME("no_time", "Нет времени");

    companion object {
        fun fromKey(key: String?): MissedReason? = entries.firstOrNull { it.key == key }
    }
}

/** Что пользователь решил сделать с пропущенной тренировкой. */
enum class MissedAction(val key: String, val label: String) {
    RESCHEDULED("rescheduled", "Перенесено"),
    IGNORED("ignored", "Игнорировано");

    companion object {
        fun fromKey(key: String?): MissedAction? = entries.firstOrNull { it.key == key }
    }
}

/** Решение по пропущенной тренировке (причина + перенос или игнорирование). */
data class WorkoutOutcome(
    val workoutId: Long,
    val reason: MissedReason,
    val action: MissedAction,
    val movedTo: LocalDate? = null,
)

data class ActivityStreams(
    val time: List<Int>,
    val heartrate: List<Int?>,
    val speed: List<Double?>,
    val distance: List<Double?>,
    val altitude: List<Double?>,
    /** GPS-трек из потока latlng (data — широта, data2 — долгота); пусто, если GPS не записан. */
    val latlng: List<GeoPoint> = emptyList(),
)

data class UserRecord(
    val user: User,
    val passwordHash: String,
    val salt: String,
)

object Fmt {
    private val dateRu = DateTimeFormatter.ofPattern("d MMMM", Locale("ru"))
    private val dateFullRu = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ru"))
    private val dateShort = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val weekdays = listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")
    private val weekdayNames = listOf(
        "Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье",
    )
    private val months = listOf(
        "января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря",
    )
    private val monthsNom = listOf(
        "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
        "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь",
    )

    fun date(d: LocalDate): String = d.format(dateRu)
    fun dateFull(d: LocalDate): String = d.format(dateFullRu)
    fun dateShort(d: LocalDate): String = d.format(dateShort)
    fun monthNom(m: Int): String = monthsNom[m - 1]
    fun weekday(d: LocalDate): String = weekdays[d.dayOfWeek.value - 1]

    /** День недели по ISO: 1 — понедельник, 7 — воскресенье. */
    fun weekdayName(day: Int): String = weekdayNames[(day - 1).coerceIn(0, 6)]

    fun weekdayShort(day: Int): String = weekdays[(day - 1).coerceIn(0, 6)].replaceFirstChar { it.uppercase() }

    fun dayMonth(d: LocalDate): String = "${d.dayOfMonth} ${months[d.monthValue - 1]}"

    fun duration(sec: Int): String {
        if (sec <= 0) return "—"
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun durationMin(min: Int): String {
        val h = min / 60
        val m = min % 60
        return if (h > 0) "$h ч ${m.toString().padStart(2, '0')} мин" else "$m мин"
    }

    fun distance(m: Double): String = when {
        m >= 10000 -> "%.1f км".format(m / 1000)
        m >= 1000 -> "%.2f км".format(m / 1000)
        else -> "%.0f м".format(m)
    }

    fun pace(secPerKm: Double?): String {
        if (secPerKm == null || secPerKm <= 0 || secPerKm > 3600) return "—"
        val s = secPerKm.toInt()
        return "%d:%02d /км".format(s / 60, s % 60)
    }

    fun paceShort(secPerKm: Int?): String {
        if (secPerKm == null || secPerKm <= 0) return "—"
        return "%d:%02d".format(secPerKm / 60, secPerKm % 60)
    }

    fun speedKmh(mps: Double?): String {
        if (mps == null || mps <= 0) return "—"
        return "%.1f км/ч".format(mps * 3.6)
    }

    fun load(v: Double?): String = if (v == null) "—" else "%.0f".format(v)

    fun signed(v: Double): String = if (v >= 0) "+%.0f".format(v) else "%.0f".format(v)

    fun one(v: Double): String = "%.1f".format(v)

    fun hoursMin(totalMin: Int): String {
        val h = totalMin / 60
        val m = totalMin % 60
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}" else "${m}м"
    }

    fun plural(n: Int, one: String, few: String, many: String): String = when {
        n % 10 == 1 && n % 100 != 11 -> one
        n % 10 in 2..4 && n % 100 !in 12..14 -> few
        else -> many
    }
}
