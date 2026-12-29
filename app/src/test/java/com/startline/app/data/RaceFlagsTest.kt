package com.startline.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RaceFlagsTest {

    @Test
    fun detectsRaceByType() {
        assertTrue(RaceFlags.isRace("Race", "Тренировка"))
        assertTrue(RaceFlags.isRace("competition", "Выходная"))
    }

    @Test
    fun detectsRaceByNameOnBothLanguages() {
        assertTrue(RaceFlags.isRace("Run", "Полумарафон Москва"))
        assertTrue(RaceFlags.isRace("Ride", "Time trial"))
        assertTrue(RaceFlags.isRace("Run", "гонка в парке"))
    }

    @Test
    fun ordinaryTrainingIsNotRace() {
        assertFalse(RaceFlags.isRace("Run", "Лёгкая 12 км"))
        assertFalse(RaceFlags.isRace(null, null))
    }

    @Test
    fun explicitFlagWins() {
        assertTrue(RaceFlags.isRace("Run", "Лёгкая", explicitFlag = true))
        assertTrue(RaceFlags.isRace("VirtualRun", "Тренажёр", explicitFlag = true, trainer = true))
    }

    @Test
    fun trainerAndVirtualTypesAreNotRace() {
        assertFalse(RaceFlags.isRace("VirtualRun", "Evening Вирт. забег"))
        assertFalse(RaceFlags.isRace("VirtualRun", "Evening Вирт. забег", trainer = true))
        assertFalse(RaceFlags.isRace("Run", "Марафон на дорожке", trainer = true))
        assertFalse(RaceFlags.isRace("VirtualRide", "Гонка Zwift"))
        assertTrue(RaceFlags.isRace("Run", "Полумарафон Москва", trainer = false))
    }

    @Test
    fun intervalsFieldsDisableNameHeuristics() {
        assertFalse(RaceFlags.isRace("Run", "Полумарафон Москва", allowNameHeuristics = false))
        assertTrue(RaceFlags.isRace("Run", "Без названия", explicitFlag = true, allowNameHeuristics = false))
    }

    @Test
    fun genericTrainingNamesAreNotRace() {
        assertFalse(RaceFlags.isRace("Run", "10k easy run"))
        assertFalse(RaceFlags.isRace("Run", "5k intervals"))
        assertFalse(RaceFlags.isRace("Run", "event simulation"))
        assertFalse(RaceFlags.isRace("Run", "race pace intervals"))
        assertFalse(RaceFlags.isRace("Ride", "cx skills training"))
    }
}
