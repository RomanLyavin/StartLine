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
              {"id":"i1","type":"Run","name":"Полумарафон Москва","start_date_local":"2026-12-10T09:00:00","start_date":"2026-12-10T06:00:00Z","moving_time":3600,"elapsed_time":3700,"distance":21097.5,"icu_training_load":150.0,"average_heartrate":165,"max_heartrate":180,"average_speed":3.5},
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
}
