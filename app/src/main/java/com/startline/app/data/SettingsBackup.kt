package com.startline.app.data

import org.json.JSONObject
import java.time.Instant

/**
 * Резервная копия настроек пользователя — пункт 4.2 плана.
 * Функции чистые (без Android-зависимостей), чтобы их можно было тестировать.
 */
object SettingsBackup {

    const val VERSION = 2

    /**
     * @param includeKeys включать ли API-ключи. По умолчанию НЕ включаются:
     * файл резервной копии лежит на диске в открытом виде, поэтому записывать в него
     * ключи можно только по явному выбору пользователя (с предупреждением в UI).
     */
    fun exportJson(profile: Profile, includeKeys: Boolean = false, now: Instant = Instant.now()): String {
        val root = JSONObject()
        root.put("version", VERSION)
        root.put("exportedAt", now.toString())
        root.put("name", profile.name)
        root.put("heightCm", profile.heightCm ?: JSONObject.NULL)
        root.put("weightKg", profile.weightKg ?: JSONObject.NULL)
        root.put("age", profile.age ?: JSONObject.NULL)
        root.put("sex", profile.sex)
        root.put("hrMaxRun", profile.hrMaxRun ?: JSONObject.NULL)
        root.put("hrMaxBike", profile.hrMaxBike ?: JSONObject.NULL)
        root.put("hrRest", profile.hrRest ?: JSONObject.NULL)
        root.put("lthrRun", profile.lthrRun ?: JSONObject.NULL)
        root.put("lthrBike", profile.lthrBike ?: JSONObject.NULL)
        root.put("thresholdPaceSec", profile.thresholdPaceSec ?: JSONObject.NULL)
        root.put("ftpWatts", profile.ftpWatts ?: JSONObject.NULL)
        root.put("intervalsId", profile.intervalsId)
        root.put("trainingDays", profile.trainingDays)
        root.put("longRunDay", profile.longRunDay)
        root.put("highIntensityDay", profile.highIntensityDay)
        root.put("strengthDay", profile.strengthDay)
        root.put("strengthEveryWeeks", profile.strengthEveryWeeks)
        root.put("aiBaseUrl", profile.aiBaseUrl)
        root.put("aiModel", profile.aiModel)
        root.put("aiAnonymize", profile.aiAnonymize)
        root.put("periodization", profile.periodization)
        root.put("loadWeeksBeforeUnload", profile.loadWeeksBeforeUnload)
        root.put("bikeDaysMask", profile.bikeDaysMask)
        root.put("runDaysMask", profile.runDaysMask)
        root.put("waveAnchorEpochDay", profile.waveAnchorEpochDay)
        root.put("taperPcts", formatTaperPcts(profile.taperPercentages()))
        if (includeKeys) {
            root.put("intervalsKey", profile.intervalsKey)
            root.put("aiKey", profile.aiKey)
        } else {
            root.put("intervalsKey", "")
            root.put("aiKey", "")
        }
        return root.toString(2)
    }

    /** Читает резервную копию. Пустые или повреждённые поля возвращают значения по умолчанию. */
    fun importJson(json: String): Profile {
        val root = JSONObject(json)
        val version = root.optInt("version", 0)
        if (version <= 0) throw IllegalArgumentException("Файл резервной копии без версии настроек")
        if (version > VERSION) throw IllegalArgumentException("Резервная копия сделана новой версией приложения")

        fun intOrNull(key: String): Int? {
            if (root.isNull(key)) return null
            val value = root.opt(key)
            if (value is Number) return value.toInt()
            return value?.toString()?.filter { it.isDigit() }?.toIntOrNull()
        }

        fun doubleOrNull(key: String): Double? {
            if (root.isNull(key)) return null
            val value = root.opt(key)
            if (value is Number) return value.toDouble()
            return value?.toString()?.replace(',', '.')?.toDoubleOrNull()
        }

        return Profile(
            name = root.optString("name"),
            heightCm = intOrNull("heightCm"),
            weightKg = doubleOrNull("weightKg"),
            age = intOrNull("age"),
            sex = root.optString("sex", "M").ifBlank { "M" },
            hrMaxRun = intOrNull("hrMaxRun"),
            hrMaxBike = intOrNull("hrMaxBike"),
            hrRest = intOrNull("hrRest"),
            lthrRun = intOrNull("lthrRun"),
            lthrBike = intOrNull("lthrBike"),
            thresholdPaceSec = intOrNull("thresholdPaceSec"),
            ftpWatts = intOrNull("ftpWatts"),
            intervalsId = root.optString("intervalsId", "0").ifBlank { "0" },
            intervalsKey = root.optString("intervalsKey"),
            trainingDays = (intOrNull("trainingDays") ?: 6).coerceIn(1, 7),
            longRunDay = (intOrNull("longRunDay") ?: 6).coerceIn(1, 7),
            highIntensityDay = (intOrNull("highIntensityDay") ?: 2).coerceIn(1, 7),
            strengthDay = (intOrNull("strengthDay") ?: 4).coerceIn(1, 7),
            strengthEveryWeeks = (intOrNull("strengthEveryWeeks") ?: 1).coerceIn(1, 4),
            aiBaseUrl = root.optString("aiBaseUrl").ifBlank { "https://openrouter.ai/api/v1" },
            aiModel = root.optString("aiModel").ifBlank { "deepseek/deepseek-chat-v3-0324:free" },
            aiKey = root.optString("aiKey"),
            aiAnonymize = if (root.has("aiAnonymize")) root.optBoolean("aiAnonymize", true) else true,
            periodization = root.optString("periodization").takeIf { it.isNotBlank() } ?: "VOLUME_FIRST",
            loadWeeksBeforeUnload = (intOrNull("loadWeeksBeforeUnload") ?: 3).coerceIn(1, 4),
            bikeDaysMask = (intOrNull("bikeDaysMask") ?: 0).coerceIn(0, 127),
            runDaysMask = (intOrNull("runDaysMask") ?: 0).coerceIn(0, 127),
            waveAnchorEpochDay = root.optLong("waveAnchorEpochDay", 0L).coerceAtLeast(0L),
            taperPcts = formatTaperPcts(parseTaperPcts(root.optString("taperPcts"))),
        )
    }
}
