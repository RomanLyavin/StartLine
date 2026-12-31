package com.startline.app.data

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class IntervalsClientHttpTest {

    private lateinit var server: MockWebServer
    private lateinit var http: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        http = OkHttpClient.Builder().build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun baseUrl(): String = server.url("/").toString().trimEnd('/')

    @Test
    fun fetchActivitiesUsesBasicAuthAndMapsLoadAndRace() {
        val body = """
            [
              {"id":"i1","type":"Run","name":"Полумарафон Москва","start_date_local":"2026-12-10T09:00:00","start_date":"2026-12-10T06:00:00Z","moving_time":3600,"elapsed_time":3700,"distance":21097.5,"icu_training_load":150.0,"average_heartrate":165,"max_heartrate":180,"average_speed":3.5,"race":true},
              {"id":"i2","type":"Swim","name":"Бассейн","start_date_local":"2026-12-11T09:00:00","moving_time":1800},
              {"id":"i3","type":"Ride","name":"10k easy ride","start_date_local":"2026-12-12T09:00:00","moving_time":1800,"average_heartrate":120,"average_speed":8.0}
            ]
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))

        val client = IntervalsClient("secret-key", "0", baseUrl(), http)
        val profile = Profile(userId = 1, lthrRun = 160, lthrBike = 170)
        val activities = client.fetchActivities(1L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 17), profile)

        assertEquals(2, activities.size) // плавание отфильтровано
        val run = activities.first()
        assertEquals("i1", run.id)
        assertEquals(Sport.RUN, run.sport)
        assertEquals(150.0, run.load, 0.01)
        assertTrue(run.isRace)
        assertTrue(!run.isTrainer)
        val bike = activities[1]
        assertEquals(Sport.BIKE, bike.sport)
        // fallback-нагрузка: часы * (HR/LTHR)^2 * 100
        val expected = (1800 / 3600.0) * Math.pow(120.0 / 170.0, 2.0) * 100.0
        assertEquals(expected, bike.load, 0.01)
        assertTrue(!bike.isRace)

        val request = server.takeRequest()
        assertTrue(request.getHeader("Authorization")!!.startsWith("Basic "))
        assertTrue(request.path!!.contains("/api/v1/athlete/0/activities"))
    }

    @Test
    fun fetchActivitiesMapsRpeAndExplicitRaceFlag() {
        val body = """
            [
              {"id":"r1","type":"Run","name":"Утренний бег","start_date_local":"2026-12-20T08:00:00","moving_time":3600,"distance":10000,"average_heartrate":150,"icu_rpe":6,"race":true},
              {"id":"r2","type":"Run","name":"Спокойный бег","start_date_local":"2026-12-21T08:00:00","moving_time":2400,"distance":6000,"sub_type":"RACE","icu_rpe":0},
              {"id":"r3","type":"Run","name":"Обычная пробежка","start_date_local":"2026-12-22T08:00:00","moving_time":2400,"distance":6000,"icu_rpe":11,"race":false}
            ]
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))
        val client = IntervalsClient("key", "0", baseUrl(), http)
        val list = client.fetchActivities(1L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), Profile(userId = 1))
        assertEquals(3, list.size)
        assertEquals(6, list[0].rpe)
        assertTrue(list[0].isRace)
        assertEquals(null, list[1].rpe)
        assertTrue(list[1].isRace)
        assertEquals(null, list[2].rpe)
        assertTrue(!list[2].isRace)
    }

    @Test
    fun virtualRunTrainerIsNotRaceByNameButExplicitSubtypeWins() {
        val body = """
            [
              {"id":"t1","type":"VirtualRun","name":"Evening Вирт. забег","trainer":true,"race":false,"sub_type":null,"start_date_local":"2026-11-05T19:53:11","moving_time":2594,"distance":4860,"average_heartrate":122},
              {"id":"r1","type":"Run","name":"Полумарафон Москва","trainer":false,"race":false,"sub_type":null,"start_date_local":"2026-11-06T09:00:00","moving_time":3600,"distance":21097},
              {"id":"r2","type":"Run","name":"Обычная тренировка","trainer":false,"race":true,"sub_type":"RACE","start_date_local":"2026-11-07T09:00:00","moving_time":3600,"distance":10000},
              {"id":"r3","type":"Run","name":"Беговая дорожка","trainer":true,"race":false,"sub_type":null,"start_date_local":"2026-11-08T09:00:00","moving_time":1800,"distance":5000}
            ]
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))
        val list = IntervalsClient("key", "0", baseUrl(), http)
            .fetchActivities(1L, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), Profile(userId = 1))
        assertEquals(4, list.size)
        assertTrue(!list[0].isRace)
        assertTrue(list[0].isTrainer)
        // Название «Полумарафон Москва» без race/sub_type больше не делает гонку.
        assertTrue(!list[1].isRace)
        assertTrue(list[2].isRace)
        assertTrue(!list[2].isTrainer)
        // Тренажёр с обычным названием — не гонка.
        assertTrue(list[3].isTrainer)
        assertTrue(!list[3].isRace)
    }

    @Test
    fun fetchStreamsReadsLatLngFromDataAndData2() {
        val body = """
            [
              {"type":"time","data":[0,5,10]},
              {"type":"latlng","data":[45.009895,45.009766,null],"data2":[38.9701,38.9702,38.9703]}
            ]
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))
        val streams = IntervalsClient("key", "0", baseUrl(), http).fetchStreams("i1")
        assertEquals(2, streams.latlng.size)
        assertEquals(45.009895, streams.latlng[0].lat, 1e-9)
        assertEquals(38.9701, streams.latlng[0].lon, 1e-9)
        assertEquals(45.009766, streams.latlng[1].lat, 1e-9)
        assertEquals(38.9702, streams.latlng[1].lon, 1e-9)
    }

    @Test
    fun fetchActivityIntervalsReadsWorkRepeats() {
        val body = """
            {"icu_intervals":[
              {"type":"WORK","moving_time":600,"average_speed":2.8,"average_heartrate":150,"label":"warmup"},
              {"type":"WORK","moving_time":360,"average_speed":4.0,"average_heartrate":168,"label":"1"},
              {"type":"RECOVERY","moving_time":120,"average_speed":2.0,"average_heartrate":140},
              {"type":"WORK","moving_time":360,"average_speed":4.0,"average_heartrate":170,"label":"2"},
              {"type":"WORK","moving_time":600,"average_speed":2.8,"average_heartrate":148,"label":"cooldown"}
            ]}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))
        val summary = IntervalsClient("key", "0", baseUrl(), http).fetchActivityIntervals("i1")
        assertEquals(2, summary.reps)
        assertEquals(360, summary.repSec)
        assertEquals(250.0, summary.paceSec!!, 0.01) // 1000 / 4.0 м/с = 250 с/км
        assertEquals(169, summary.avgHr)
        assertTrue(summary.structured)
        assertEquals(600, summary.warmupSec)
        assertEquals(600, summary.cooldownSec)
        assertEquals(1, summary.restCount)
        assertEquals(120, summary.restSec)
        val request = server.takeRequest()
        assertTrue(request.path!!.endsWith("/api/v1/activity/i1/intervals"))
    }

    @Test
    fun unauthorizedKeyProducesClearMessage() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"bad key"}"""))
        val client = IntervalsClient("wrong", "0", baseUrl(), http)
        val error = runCatching { client.fetchAthlete() }.exceptionOrNull()
        assertTrue(error is IntervalsException)
        assertTrue(error!!.message!!.contains("отклонил API-ключ"))
    }

    @Test
    fun retries503ThenSucceeds() {
        server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0").setBody("busy"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"i1","name":"Атлет","icu_weight":70.5,"icu_resting_hr":48}"""))
        val athlete = IntervalsClient("key", "0", baseUrl(), http).fetchAthlete()
        assertEquals("Атлет", athlete.name)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun updateActivityRpeSendsPutWithIcuRpe() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"i1","icu_rpe":7}"""))
        IntervalsClient("key", "0", baseUrl(), http).updateActivityRpe("i1", 7)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertTrue(request.path!!.endsWith("/api/v1/activity/i1"))
        assertTrue(request.getHeader("Authorization")!!.startsWith("Basic "))
        val body = org.json.JSONObject(request.body.readUtf8())
        assertEquals(7, body.getInt("icu_rpe"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun updateActivityRpeMapsNotFoundAndRejectsInvalidRange() {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        val client = IntervalsClient("key", "0", baseUrl(), http)
        val error = runCatching { client.updateActivityRpe("gone", 8) }.exceptionOrNull()
        assertTrue(error is IntervalsException)
        assertTrue(error!!.message!!.contains("не найдена"))
        val invalid = runCatching { client.updateActivityRpe("i1", 11) }.exceptionOrNull()
        assertTrue(invalid is IllegalArgumentException)
        // PUT не повторяется автоматически (неидемпотентно по смыслу для счётчика запросов).
        assertEquals(1, server.requestCount)
    }
}
