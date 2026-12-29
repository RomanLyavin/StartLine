package com.startline.app.data

/**
 * Признак «гонка». Для intervals.icu источник истины — отдельные поля API:
 * `race=true` или `sub_type=RACE`; `trainer=true` и виртуальные типы
 * (VirtualRun/VirtualRide) гонкой по названию не считаются. Эвристика по
 * названию остаётся только для источников без явного поля (часы).
 */
object RaceFlags {

    private val raceTypes = setOf(
        "race", "competition", "match", "event",
        "гонка", "старт", "соревнование",
    )

    /**
     * Только достаточно однозначные маркеры. Раньше сюда входили "10k", "5k",
     * "race", "racing", "event", "cx " — обычные тренировки вроде «10k easy run»
     * или «event simulation» ошибочно помечались как гонка. Теперь сомнительные
     * случаи решает пользователь (ручная отметка в карточке активности).
     */
    private val nameMarkers = listOf(
        "гонка", "соревнование", "забег", "марафон", "полумарафон", "критериум",
        "marathon", "time trial", "triathlon", "duathlon", "parkrun", "ultra marathon",
        "crit race",
    )

    private val virtualTypes = setOf("virtualrun", "virtualride")

    /**
     * @param type тип активности из API
     * @param name название активности
     * @param explicitFlag явный флаг гонки, если источник его передаёт (race=true / sub_type=RACE)
     * @param trainer активность на тренажёре (поле trainer intervals.icu)
     * @param allowNameHeuristics разрешить определение по названию (только без явных полей, напр. часы)
     */
    fun isRace(
        type: String?,
        name: String?,
        explicitFlag: Boolean = false,
        trainer: Boolean = false,
        allowNameHeuristics: Boolean = true,
    ): Boolean {
        if (explicitFlag) return true
        val t = type.orEmpty().trim().lowercase()
        if (t in raceTypes) return true
        // Тренажёр/виртуальная активность без явной отметки гонкой не считается,
        // даже если в названии есть «забег»/«марафон».
        if (trainer || t in virtualTypes) return false
        if (!allowNameHeuristics) return false
        val n = name.orEmpty().trim().lowercase()
        return nameMarkers.any { n.contains(it) }
    }
}
