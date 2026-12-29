package com.startline.app.domain

import com.startline.app.data.Activity
import com.startline.app.data.Sport
import com.startline.app.data.Workout
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Поправка к следующему плану по факту выполнения последней качественной тренировки.
 * Хранится в SharedPreferences (JSON), чтобы повторная пересборка плана не применяла
 * снижение интенсивности несколько раз подряд.
 */
data class ExecutionFeedback(
    /** Есть ли корректировка следующего плана. */
    val needsAdjustment: Boolean = false,
    /** partial — выполнена частично, missed — пропущена. */
    val kind: String = "",
    val lastTitle: String = "",
    val plannedReps: Int = 0,
    val completedReps: Int = 0,
    val completionRatio: Double = 1.0,
    /** На сколько замедлить темп (доля: 0.035 = +3.5 % к секундам на км). */
    val intensitySlowdown: Double = 0.0,
    /** Множитель целевой мощности велосипеда (0.965 = −3.5 %). */
    val powerFactor: Double = 1.0,
    /** Поправка к числу повторов следующей качественной тренировки. */
    val repsDelta: Int = 0,
    /** Множитель недельной нагрузки для первой недели нового плана. */
    val weekFactor: Double = 1.0,
    val note: String = "",
) {
    fun toJson(): String = JSONObject().apply {
        put("needsAdjustment", needsAdjustment)
        put("kind", kind)
        put("lastTitle", lastTitle)
        put("plannedReps", plannedReps)
        put("completedReps", completedReps)
        put("completionRatio", completionRatio)
        put("intensitySlowdown", intensitySlowdown)
        put("powerFactor", powerFactor)
        put("repsDelta", repsDelta)
        put("weekFactor", weekFactor)
        put("note", note)
    }.toString()

    companion object {
        fun fromJson(raw: String?): ExecutionFeedback? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val o = JSONObject(raw)
                ExecutionFeedback(
                    needsAdjustment = o.optBoolean("needsAdjustment", false),
                    kind = o.optString("kind", ""),
                    lastTitle = o.optString("lastTitle", ""),
                    plannedReps = o.optInt("plannedReps", 0),
                    completedReps = o.optInt("completedReps", 0),
                    completionRatio = o.optDouble("completionRatio", 1.0).takeIf { !it.isNaN() } ?: 1.0,
                    intensitySlowdown = o.optDouble("intensitySlowdown", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                    powerFactor = o.optDouble("powerFactor", 1.0).takeIf { !it.isNaN() } ?: 1.0,
                    repsDelta = o.optInt("repsDelta", 0),
                    weekFactor = o.optDouble("weekFactor", 1.0).takeIf { !it.isNaN() } ?: 1.0,
                    note = o.optString("note", ""),
                )
            }.getOrNull()
        }
    }
}

/** Пара «активность ↔ запланированная качественная тренировка» для оценки выполнения. */
data class QualityMatch(val activity: Activity, val workout: Workout)

/**
 * Оценивает фактическое выполнение качественных тренировок по данным активностей
 * (длительность/нагрузка относительно плана), без сети и без пульсового ряда:
 *  - недовыполнение (например, 4 из 6 повторов, ratio < 0.85) → следующая качественная
 *    сессия медленнее на ~3.5 %, на 1 повтор меньше, первая неделя плана −5 % нагрузки;
 *  - пропуск качественной тренировки → следующая медленнее на 2 %, недельная нагрузка −8 %;
 *  - выполнено полностью → корректировки нет.
 */
object ExecutionAnalyzer {
    private const val HISTORY_DAYS = 14L
    private const val PARTIAL_THRESHOLD = 0.85
    private const val MIN_ACTIVITY_SEC = 300

    private val qualityTypes = setOf("vo2", "threshold", "tempo", "sweetspot", "bike_vo2", "race_pace")

    fun isQualityType(type: String): Boolean = type in qualityTypes

    /** Последняя качественная активность за 14 дней, сопоставленная с планом того же дня. */
    fun latestQualityMatch(workouts: List<Workout>, activities: List<Activity>, today: LocalDate): QualityMatch? {
        val from = today.minusDays(HISTORY_DAYS)
        val planned = workouts.filter { isQualityType(it.type) && !it.date.isBefore(from) && !it.date.isAfter(today) }
        if (planned.isEmpty()) return null
        val candidates = activities
            .filter { !it.date.isBefore(from) && !it.date.isAfter(today) && it.movingSec >= MIN_ACTIVITY_SEC }
            .sortedWith(compareByDescending<Activity> { it.date }.thenByDescending { it.startEpoch })
        for (a in candidates) {
            val onDay = planned.filter { it.date == a.date && it.sport == a.sport }
            if (onDay.isNotEmpty()) {
                // Если в день две качественные — берём более тяжёлую (или вело-качественную).
                val w = onDay.maxWithOrNull(compareBy<Workout>({ it.load }, { if (it.sport == Sport.BIKE) 1 else 0 }))!!
                return QualityMatch(a, w)
            }
        }
        return null
    }

    /**
     * Последняя пропущенная качественная тренировка (дата раньше сегодня, активности в тот день нет).
     * @param handledIds тренировки, по которым пользователь уже указал причину и выбрал
     * «перенести» или «игнорировать» — они не снижают следующий план.
     */
    fun latestMissed(
        workouts: List<Workout>,
        activities: List<Activity>,
        today: LocalDate,
        handledIds: Set<Long> = emptySet(),
    ): Workout? {
        val from = today.minusDays(HISTORY_DAYS)
        val withActivity = activities.filter { it.movingSec >= MIN_ACTIVITY_SEC }.map { it.date to it.sport }.toSet()
        return workouts
            .filter { isQualityType(it.type) && it.date.isBefore(today) && !it.date.isBefore(from) }
            .filter { it.id !in handledIds }
            .filter { (it.date to it.sport) !in withActivity }
            .sortedWith(compareByDescending<Workout> { it.date }.thenByDescending { it.load })
            .firstOrNull()
    }

    fun evaluateMissed(missed: Workout): ExecutionFeedback {
        val reps = missed.reps
        val repsText = if (reps > 0) "объём следующей качественной снижен на 1 повтор, " else ""
        return ExecutionFeedback(
            needsAdjustment = true,
            kind = "missed",
            lastTitle = missed.title,
            plannedReps = reps,
            completedReps = 0,
            completionRatio = 0.0,
            intensitySlowdown = 0.02,
            powerFactor = 0.98,
            repsDelta = if (reps > 0) -1 else 0,
            weekFactor = 0.92,
            note = "Пропущена качественная тренировка «${missed.title}» (${missed.date}): $repsText" +
                "интенсивность следующей снижена на ~2%, недельная нагрузка −8%.",
        )
    }

    /** Оценка выполненной качественной тренировки: полное выполнение снимает корректировку. */
    fun evaluateDone(workout: Workout, activity: Activity): ExecutionFeedback {
        val plannedMin = workout.durationMin.coerceAtLeast(1).toDouble()
        val actualMin = activity.movingSec / 60.0
        val durationRatio = (actualMin / plannedMin).coerceIn(0.0, 1.2)
        val loadRatio = if (workout.load > 0.0) (activity.load / workout.load).coerceIn(0.0, 1.2) else durationRatio
        val rawRatio = minOf(1.0, (durationRatio + loadRatio) / 2.0)
        val plannedReps = workout.reps
        // Порог проверяем по фактической доле объёма, а не по округлённому числу повторов:
        // иначе недовыполнение на 13 % при 5 повторах превращалось бы в «4 из 5» = 80 %.
        if (rawRatio >= PARTIAL_THRESHOLD) {
            return ExecutionFeedback(completionRatio = rawRatio)
        }
        val completedReps = if (plannedReps > 0) {
            (plannedReps * rawRatio).roundToInt().coerceIn(0, plannedReps - 1)
        } else 0
        val ratio = if (plannedReps > 0) completedReps.toDouble() / plannedReps else rawRatio
        val repsText = if (plannedReps > 0) {
            "$completedReps из $plannedReps повторов"
        } else {
            "${(ratio * 100).roundToInt()}% объёма"
        }
        return ExecutionFeedback(
            needsAdjustment = true,
            kind = "partial",
            lastTitle = workout.title,
            plannedReps = plannedReps,
            completedReps = completedReps,
            completionRatio = ratio,
            intensitySlowdown = 0.035,
            powerFactor = 0.965,
            repsDelta = if (plannedReps > 0) -1 else 0,
            weekFactor = 0.95,
            note = "Тренировка «${workout.title}» (${workout.date}) выполнена не полностью ($repsText) — " +
                "интенсивность следующей качественной снижена на ~3–4%" +
                (if (plannedReps > 0) ", повторов на 1 меньше." else ".") +
                " Первая неделя плана −5% нагрузки.",
        )
    }
}
