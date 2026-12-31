package com.startline.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SettingsBackupTest {

    private val profile = Profile(
        userId = 7,
        name = "Roman",
        heightCm = 178,
        weightKg = 71.5,
        age = 34,
        sex = "M",
        hrMaxRun = 192,
        hrMaxBike = 188,
        hrRest = 48,
        lthrRun = 160,
        lthrBike = 170,
        thresholdPaceSec = 255,
        ftpWatts = 240,
        intervalsId = "ath123",
        intervalsKey = "3jfe3dr911fsq3pgpqh873br1",
        trainingDays = 5,
        longRunDay = 6,
        highIntensityDay = 2,
        strengthDay = 4,
        aiModel = "deepseek/deepseek-chat-v3-0324:free",
        aiKey = "sk-test",
    )

    @Test
    fun roundTripKeepsAllFields() {
        val json = SettingsBackup.exportJson(profile, includeKeys = true)
        val restored = SettingsBackup.importJson(json)
        // В копии нет идентификатора пользователя — он берётся из текущей сессии.
        assertEquals(profile.copy(userId = 0), restored)
    }

    @Test
    fun defaultExportDoesNotLeakKeys() {
        val restored = SettingsBackup.importJson(SettingsBackup.exportJson(profile))
        assertEquals("", restored.intervalsKey)
        assertEquals("", restored.aiKey)
        assertEquals(profile.name, restored.name)
        assertEquals(profile.aiModel, restored.aiModel)
    }

    @Test
    fun keysCanBeExcludedFromCopy() {
        val restored = SettingsBackup.importJson(SettingsBackup.exportJson(profile, includeKeys = false))
        assertEquals("", restored.intervalsKey)
        assertEquals("", restored.aiKey)
        assertEquals(profile.name, restored.name)
        assertEquals(profile.trainingDays, restored.trainingDays)
    }

    @Test
    fun importKeepsScheduleDays() {
        val restored = SettingsBackup.importJson(SettingsBackup.exportJson(profile, includeKeys = true))
        assertEquals(5, restored.trainingDays)
        assertEquals(4, restored.strengthDay)
    }

    @Test
    fun importKeepsStrengthFrequency() {
        val withFrequency = profile.copy(strengthEveryWeeks = 2)
        val restored = SettingsBackup.importJson(SettingsBackup.exportJson(withFrequency, includeKeys = true))
        assertEquals(2, restored.strengthEveryWeeks)
    }

    @Test
    fun importClampsOutOfRangeSchedule() {
        val json = """{"version":1,"trainingDays":99,"strengthEveryWeeks":0}"""
        val restored = SettingsBackup.importJson(json)
        assertEquals(7, restored.trainingDays)
        assertEquals(1, restored.strengthEveryWeeks)
    }

    @Test
    fun copyWithoutVersionIsRejected() {
        val error = runCatching { SettingsBackup.importJson("""{"name":"Roman"}""") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun copyFromNewerVersionIsRejected() {
        val json = """{"version":99,"name":"Roman"}"""
        val error = runCatching { SettingsBackup.importJson(json) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun exportContainsTimestamp() {
        val json = SettingsBackup.exportJson(profile, now = Instant.parse("2026-11-24T12:00:00Z"))
        assertTrue(json.contains("2026-11-24T12:00:00Z"))
    }

    @Test
    fun anonymizationSettingRoundTrips() {
        val disabled = profile.copy(aiAnonymize = false)
        val restored = SettingsBackup.importJson(SettingsBackup.exportJson(disabled, includeKeys = true))
        assertEquals(false, restored.aiAnonymize)
        val defaultJson = """{"version":1,"name":"Roman"}"""
        assertEquals(true, SettingsBackup.importJson(defaultJson).aiAnonymize)
    }

    @Test
    fun periodizationSettingsRoundTrip() {
        val custom = profile.copy(
            periodization = "DOUBLE_THRESHOLD",
            loadWeeksBeforeUnload = 2,
            bikeDaysMask = 0b0100101,
            runDaysMask = 0b0011010,
            waveAnchorEpochDay = 20_800L,
        )
        val restored = SettingsBackup.importJson(SettingsBackup.exportJson(custom, includeKeys = true))
        assertEquals("DOUBLE_THRESHOLD", restored.periodization)
        assertEquals(2, restored.loadWeeksBeforeUnload)
        assertEquals(0b0100101, restored.bikeDaysMask)
        assertEquals(0b0011010, restored.runDaysMask)
        assertEquals(20_800L, restored.waveAnchorEpochDay)
        assertEquals(custom.copy(userId = 0), restored)
    }

    @Test
    fun oldBackupWithoutPlanSettingsGetsDefaults() {
        val restored = SettingsBackup.importJson("""{"version":1,"name":"Roman"}""")
        assertEquals("VOLUME_FIRST", restored.periodization)
        assertEquals(3, restored.loadWeeksBeforeUnload)
        assertEquals(0, restored.bikeDaysMask)
        assertEquals(0, restored.runDaysMask)
        assertEquals(0L, restored.waveAnchorEpochDay)
    }

    @Test
    fun taperPercentagesRoundTripAndClamp() {
        val custom = profile.copy(taperPcts = "75,55,35,20")
        val restored = SettingsBackup.importJson(SettingsBackup.exportJson(custom, includeKeys = true))
        assertEquals("75,55,35,20", restored.taperPcts)
        assertEquals(custom.copy(userId = 0), restored)
        val old = SettingsBackup.importJson("""{"version":1,"name":"Roman"}""")
        assertEquals("80,60,40,30", old.taperPcts)
        val bad = SettingsBackup.importJson("""{"version":2,"taperPcts":"abc,2,999,50"}""")
        assertEquals("80,60,40,50", bad.taperPcts)
    }

    @Test
    fun importClampsOutOfRangePlanSettings() {
        val json = """{"version":1,"periodization":"","loadWeeksBeforeUnload":9,"bikeDaysMask":255,"waveAnchorEpochDay":-5}"""
        val restored = SettingsBackup.importJson(json)
        assertEquals("VOLUME_FIRST", restored.periodization)
        assertEquals(4, restored.loadWeeksBeforeUnload)
        assertEquals(127, restored.bikeDaysMask)
        assertEquals(0L, restored.waveAnchorEpochDay)
        val low = SettingsBackup.importJson("""{"version":1,"loadWeeksBeforeUnload":0}""")
        assertEquals(1, low.loadWeeksBeforeUnload)
    }
}
