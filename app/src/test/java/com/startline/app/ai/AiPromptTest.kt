package com.startline.app.ai

import com.startline.app.data.Activity
import com.startline.app.data.Profile
import com.startline.app.data.Race
import com.startline.app.data.RacePriority
import com.startline.app.data.Sport
import com.startline.app.data.Workout
import com.startline.app.domain.AthleteModel
import com.startline.app.domain.FatigueState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AiPromptTest {

    private val today = LocalDate.of(2026, 12, 17)

    private val profile = Profile(userId = 1, name = "Иван", age = 35, weightKg = 70.0)
    private val fatigue = FatigueState(ctl = 50.0, atl = 40.0, tsb = 10.0, readiness = 80, hasData = true)
    private val race = Race(
        id = 1, userId = 1, sport = Sport.RUN, name = "Секретный марафон Ивана",
        date = today.plusDays(20), priority = RacePriority.A,
    )
    private val activity = Activity(
        id = "a1", userId = 1, sport = Sport.RUN, name = "Личная пробежка у дома", date = today,
        startLocal = "", startEpoch = 0, distanceM = 10000.0, movingSec = 3000, elapsedSec = 3000,
        load = 55.0, avgHr = 150, maxHr = 170, avgSpeed = 3.3, elevationM = null, calories = null,
        avgPower = null, normPower = null, ctl = null, atl = null,
    )
    private val workout = Workout(
        id = 1, userId = 1, sport = Sport.RUN, date = today, type = "easy", title = "Лёгкий бег",
        description = "", durationMin = 40, target = "Пульс 140–150", load = 30.0, phase = "База",
    )

    private fun userPrompt(anonymize: Boolean): String =
        AiPrompt.user(profile, fatigue, AthleteModel(), listOf(activity), listOf(race), listOf(workout), today, anonymize)

    @Test
    fun anonymizedPromptHidesRaceNameAndActivityName() {
        val prompt = userPrompt(anonymize = true)
        assertFalse(prompt.contains("Секретный марафон Ивана"))
        assertFalse(prompt.contains("Личная пробежка у дома"))
        assertTrue(prompt.contains("Старт A"))
        assertTrue(prompt.contains(today.plusDays(20).toString()))
    }

    @Test
    fun explicitNonAnonymizedPromptIncludesRaceName() {
        val prompt = userPrompt(anonymize = false)
        assertTrue(prompt.contains("Секретный марафон Ивана"))
        assertFalse(prompt.contains("Личная пробежка у дома"))
    }
}
