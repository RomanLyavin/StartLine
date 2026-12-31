package com.startline.app.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.util.Base64

class IntervalsException(message: String) : IOException(message)

data class IcuAthlete(
    val id: String,
    val name: String,
    val weightKg: Double?,
    val restingHr: Int?,
    val sex: String?,
)

/**
 * Клиент intervals.icu API. Используется Basic Auth: пользователь API_KEY, пароль = ключ.
 * Документация: https://intervals.icu/api/v1/docs
 */
class IntervalsClient(
    private val apiKey: String,
    private val athleteId: String = "0",
    baseUrl: String = "https://intervals.icu",
    private val http: OkHttpClient = Network.client,
) {
    private val base = baseUrl.trimEnd('/')
    private val auth: String = "Basic " + Base64.getEncoder()
        .encodeToString("API_KEY:$apiKey".toByteArray(Charsets.UTF_8))

    fun fetchAthlete(): IcuAthlete {
        val json = JSONObject(get("/api/v1/athlete/${enc(athleteId)}"))
        return IcuAthlete(
            id = json.optString("id", athleteId),
            name = json.optString("name", ""),
            weightKg = json.doubleOrNull("icu_weight") ?: json.doubleOrNull("weight"),
            restingHr = json.intOrNull("icu_resting_hr"),
            sex = json.optString("sex").takeIf { it.isNotBlank() },
        )
    }

    fun fetchActivities(
        userId: Long,
        oldest: LocalDate,
        newest: LocalDate,
        profile: Profile,
    ): List<Activity> {
        val url = "/api/v1/athlete/${enc(athleteId)}/activities?oldest=$oldest&newest=$newest"
        val array = JSONArray(get(url))
        val result = ArrayList<Activity>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            parseActivity(o, userId, profile, fallbackLoad = true)?.let { result.add(it) }
        }
        return result
    }

    /**
     * Разбирает объект Activity из intervals.icu. RPE — из `icu_rpe` (1–10), гонка —
     * только из отдельных полей `race`/`sub_type=RACE`; `trainer` (тренажёр) и
     * виртуальные типы гонкой по названию не считаются.
     */
    private fun parseActivity(
        o: JSONObject,
        userId: Long,
        profile: Profile?,
        fallbackLoad: Boolean,
    ): Activity? {
        val sport = Sport.fromIcu(o.optString("type")) ?: return null
        val rawId = o.optString("id")
        if (rawId.isBlank()) return null
        val startLocal = o.optString("start_date_local")
        if (startLocal.length < 10) return null
        val date = runCatching { LocalDate.parse(startLocal.substring(0, 10)) }.getOrNull() ?: return null
        val moving = o.intOrNull("moving_time") ?: 0
        val avgHr = o.intOrNull("average_heartrate")
        val lthr = when (sport) {
            Sport.RUN -> profile?.lthrRun
            Sport.BIKE -> profile?.lthrBike
            Sport.STRENGTH -> null
        }
        val load = o.doubleOrNull("icu_training_load")
            ?: if (fallbackLoad) fallbackLoad(moving, avgHr, lthr) else 0.0
        val startEpoch = o.optString("start_date").let {
            runCatching { Instant.parse(it).epochSecond }.getOrDefault(0L)
        }
        val explicitRace = o.optBoolean("race", false) ||
            o.optString("sub_type").equals("RACE", ignoreCase = true)
        val trainer = o.optBoolean("trainer", false)
        return Activity(
            id = rawId,
            userId = userId,
            sport = sport,
            name = o.optString("name").ifBlank { "Тренировка" },
            date = date,
            startLocal = startLocal,
            startEpoch = startEpoch,
            distanceM = o.doubleOrNull("distance") ?: o.doubleOrNull("icu_distance") ?: 0.0,
            movingSec = moving,
            elapsedSec = o.intOrNull("elapsed_time") ?: moving,
            load = load,
            avgHr = avgHr,
            maxHr = o.intOrNull("max_heartrate"),
            avgSpeed = o.doubleOrNull("average_speed"),
            elevationM = o.doubleOrNull("total_elevation_gain"),
            calories = o.intOrNull("calories"),
            avgPower = o.intOrNull("average_watts") ?: o.intOrNull("icu_average_watts"),
            normPower = o.intOrNull("weighted_average_watts") ?: o.intOrNull("icu_weighted_avg_watts"),
            ctl = o.doubleOrNull("icu_ctl"),
            atl = o.doubleOrNull("icu_atl"),
            isRace = RaceFlags.isRace(
                o.optString("type"),
                o.optString("name"),
                explicitFlag = explicitRace,
                trainer = trainer,
                allowNameHeuristics = false,
            ),
            source = "intervals",
            rpe = o.intOrNull("icu_rpe")?.takeIf { it in 1..10 },
            isTrainer = trainer,
        )
    }

    private fun fallbackLoad(movingSec: Int, avgHr: Int?, lthr: Int?): Double {
        if (movingSec <= 0) return 0.0
        val hours = movingSec / 3600.0
        if (avgHr == null || lthr == null || lthr <= 0) return hours * 40.0
        val ratio = avgHr.toDouble() / lthr
        return (hours * ratio * ratio * 100.0).coerceIn(0.0, 300.0)
    }

    fun fetchWellness(userId: Long, oldest: LocalDate, newest: LocalDate): List<WellnessDay> {
        val url = "/api/v1/athlete/${enc(athleteId)}/wellness?oldest=$oldest&newest=$newest"
        val array = JSONArray(get(url))
        val result = ArrayList<WellnessDay>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val date = runCatching { LocalDate.parse(id) }.getOrNull() ?: continue
            result.add(
                WellnessDay(
                    date = date,
                    ctl = o.doubleOrNull("ctl"),
                    atl = o.doubleOrNull("atl"),
                    rampRate = o.doubleOrNull("rampRate"),
                    restingHr = o.intOrNull("restingHR"),
                    weightKg = o.doubleOrNull("weight"),
                    sleepSecs = o.intOrNull("sleepSecs"),
                    sleepScore = o.doubleOrNull("sleepScore"),
                )
            )
        }
        return result
    }

    fun fetchStreams(activityId: String): ActivityStreams {
        val array = JSONArray(get("/api/v1/activity/${enc(activityId)}/streams"))
        var time: List<Int> = emptyList()
        var hr: List<Int?> = emptyList()
        var speed: List<Double?> = emptyList()
        var distance: List<Double?> = emptyList()
        var altitude: List<Double?> = emptyList()
        var latlng: List<GeoPoint> = emptyList()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val data = o.optJSONArray("data") ?: continue
            when (o.optString("type")) {
                "time" -> time = ints(data)
                "heartrate" -> hr = nullableInts(data)
                "velocity_smooth" -> speed = nullableDoubles(data)
                "distance" -> distance = nullableDoubles(data)
                "altitude", "fixed_altitude" -> altitude = nullableDoubles(data)
                "latlng" -> {
                    // intervals.icu отдаёт latlng как два параллельных массива:
                    // data — широта, data2 — долгота.
                    val lat = nullableDoubles(data)
                    val lon = o.optJSONArray("data2")?.let { nullableDoubles(it) }.orEmpty()
                    latlng = lat.indices.mapNotNull { idx ->
                        val la = lat.getOrNull(idx) ?: return@mapNotNull null
                        val lo = lon.getOrNull(idx) ?: return@mapNotNull null
                        if (la in -90.0..90.0 && lo in -180.0..180.0) GeoPoint(la, lo) else null
                    }
                }
            }
        }
        if (time.isEmpty()) {
            val n = maxOf(hr.size, speed.size, distance.size, latlng.size)
            time = (0 until n).toList()
        }
        return ActivityStreams(time, hr, speed, distance, altitude, latlng)
    }

    fun fetchActivity(userId: Long, activityId: String): Activity? =
        fetchActivityRaw(activityId)?.let { o ->
            parseActivity(o, userId, profile = null, fallbackLoad = false)?.copy(id = activityId)
        }

    /** Загружает отрезки активности и сворачивает рабочие повторы в сводку для оценки порогов. */
    fun fetchActivityIntervals(activityId: String): ActivityIntervals {
        val json = JSONObject(get("/api/v1/activity/${enc(activityId)}/intervals"))
        val array = json.optJSONArray("icu_intervals") ?: JSONArray()
        val raw = ArrayList<IntervalSummarizer.RawInterval>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            raw.add(
                IntervalSummarizer.RawInterval(
                    type = o.optString("type"),
                    movingSec = o.intOrNull("moving_time") ?: 0,
                    avgSpeed = o.doubleOrNull("average_speed"),
                    avgHr = o.intOrNull("average_heartrate"),
                    label = o.optString("label"),
                )
            )
        }
        return IntervalSummarizer.summarize(raw)
    }

    private fun fetchActivityRaw(activityId: String): JSONObject? = runCatching {
        JSONObject(get("/api/v1/activity/${enc(activityId)}"))
    }.getOrNull()

    /**
     * Обновляет RPE (icu_rpe, 1–10) активности на intervals.icu: PUT /api/v1/activity/{id}.
     * Активности Strava обновлять нельзя — сервер вернёт ошибку, её текст передаём пользователю.
     */
    fun updateActivityRpe(activityId: String, rpe: Int) {
        require(rpe in 1..10) { "RPE должен быть от 1 до 10" }
        val body = JSONObject().put("icu_rpe", rpe).toString()
        put("/api/v1/activity/${enc(activityId)}", body)
    }

    private fun put(path: String, jsonBody: String): String {
        val url = base + path
        val request = Request.Builder()
            .url(url)
            .put(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", auth)
            .header("Accept", "application/json")
            .build()
        try {
            http.newCall(request).execute().use { response ->
                val code = response.code
                val body = response.body?.string().orEmpty()
                if (code !in 200..299) {
                    val detail = runCatching { JSONObject(body).optString("error") }.getOrNull()
                        ?.takeIf { it.isNotBlank() } ?: body.take(200)
                    throw IntervalsException(
                        when (code) {
                            401, 403 -> "intervals.icu отклонил API-ключ (код $code). Проверьте ключ в профиле."
                            404 -> "intervals.icu: активность не найдена (код 404)."
                            429 -> "intervals.icu: слишком много запросов, попробуйте позже."
                            else -> "intervals.icu вернул ошибку $code: $detail"
                        }
                    )
                }
                return body
            }
        } catch (e: IntervalsException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Нет связи с intervals.icu: ${e.message ?: "неизвестная ошибка"}", e)
        }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }

    private fun get(path: String): String {
        val url = base + path
        val request = {
            Request.Builder()
                .url(url)
                .get()
                .header("Authorization", auth)
                .header("Accept", "application/json")
                .build()
        }
        try {
            // GET идемпотентен: повторяем 429/5xx по RetryPolicy.
            Network.executeWithRetry(http, request).use { response ->
                val code = response.code
                val body = response.body?.string().orEmpty()
                if (code !in 200..299) {
                    val detail = runCatching { JSONObject(body).optString("error") }.getOrNull()
                        ?.takeIf { it.isNotBlank() } ?: body.take(200)
                    throw IntervalsException(
                        when (code) {
                            401, 403 -> "intervals.icu отклонил API-ключ (код $code). Проверьте ключ в профиле."
                            404 -> "intervals.icu: данные не найдены (код 404). Проверьте ID атлета."
                            429 -> "intervals.icu: слишком много запросов, попробуйте позже."
                            else -> "intervals.icu вернул ошибку $code: $detail"
                        }
                    )
                }
                return body
            }
        } catch (e: IntervalsException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Нет связи с intervals.icu: ${e.message ?: "неизвестная ошибка"}", e)
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun JSONObject.doubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val v = optDouble(key, Double.NaN)
        return if (v.isNaN()) null else v
    }

    private fun JSONObject.intOrNull(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        val v = optDouble(key, Double.NaN)
        return if (v.isNaN()) null else v.toInt()
    }

    private fun ints(a: JSONArray): List<Int> = (0 until a.length()).map { a.optInt(it, 0) }

    private fun nullableInts(a: JSONArray): List<Int?> = (0 until a.length()).map {
        if (a.isNull(it)) null else a.optDouble(it, Double.NaN).takeIf { v -> !v.isNaN() }?.toInt()
    }

    private fun nullableDoubles(a: JSONArray): List<Double?> = (0 until a.length()).map {
        if (a.isNull(it)) null else a.optDouble(it, Double.NaN).takeIf { v -> !v.isNaN() }
    }
}
