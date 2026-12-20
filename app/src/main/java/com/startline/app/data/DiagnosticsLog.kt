package com.startline.app.data

import android.content.SharedPreferences
import org.json.JSONArray

/**
 * Локальный журнал последних ошибок (без сети и без PII): e-mail и токены
 * вырезаются, строки обрезаются до 200 символов. Помогает диагностировать
 * проблемы синхронизации/ИИ/почты без сбора данных на сервере.
 */
object DiagnosticsLog {
    private const val KEY = "diagnostics_log"
    private const val MAX_ENTRIES = 20
    private val emailRegex = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val tokenRegex = Regex(
        "(?i)(bearer\\s+\\S+|sk-[A-Za-z0-9_\\-]{6,}|AIza[A-Za-z0-9_\\-]{6,}|" +
            "gh[pousr]_[A-Za-z0-9]{10,}|csk-[A-Za-z0-9_\\-]{6,}|gsk_[A-Za-z0-9_\\-]{6,})"
    )

    fun sanitize(message: String): String = message
        .replace(emailRegex, "<email>")
        .replace(tokenRegex, "<token>")
        .replace(Regex("[\\r\\n\\t]+"), " ")
        .trim()
        .take(200)

    fun record(prefs: SharedPreferences, source: String, message: String) {
        val line = "${System.currentTimeMillis()}|${sanitize(source)}|${sanitize(message)}"
        val list = read(prefs).toMutableList()
        list.add(line)
        val trimmed = list.takeLast(MAX_ENTRIES)
        val array = JSONArray()
        trimmed.forEach { array.put(it) }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    fun read(prefs: SharedPreferences): List<String> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val result = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val value = array.optString(i)
            if (value.isNotBlank()) result.add(value)
        }
        return result
    }

    fun clear(prefs: SharedPreferences) {
        prefs.edit().remove(KEY).apply()
    }
}
