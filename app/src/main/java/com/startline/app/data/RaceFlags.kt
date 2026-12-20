package com.startline.app.data

/**
 * Общий признак «гонка». intervals.icu не имеет отдельного флага гонки в
 * публичном API, поэтому старт определяется по типу активности и названию.
 * Поддерживаются английские и русские обозначения стартов. Используется и
 * для тренировок, полученных от сервисов часов.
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

    /**
     * @param type тип активности из API
     * @param name название активности
     * @param explicitFlag явный флаг гонки, если источник его передаёт
     */
    fun isRace(type: String?, name: String?, explicitFlag: Boolean = false): Boolean {
        if (explicitFlag) return true
        val t = type.orEmpty().trim().lowercase()
        if (t in raceTypes) return true
        val n = name.orEmpty().trim().lowercase()
        return nameMarkers.any { n.contains(it) }
    }
}
