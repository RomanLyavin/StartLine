package com.startline.app.ai

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** HTTP-тесты AiClient на локальном HTTPS MockWebServer. */
class AiClientHttpTest {

    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        val certificate = HeldCertificate.Builder()
            .addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .build()
        val serverCerts = HandshakeCertificates.Builder()
            .heldCertificate(certificate)
            .build()
        server = MockWebServer()
        server.useHttps(serverCerts.sslSocketFactory(), false)
        server.start()
        val clientCerts = HandshakeCertificates.Builder()
            .addTrustedCertificate(certificate.certificate)
            .build()
        client = OkHttpClient.Builder()
            .sslSocketFactory(clientCerts.sslSocketFactory(), clientCerts.trustManager)
            .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun baseUrl(): String = server.url("/v1").toString().trimEnd('/')

    @Test
    fun chatSendsBearerAndParsesContent() {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"choices":[{"message":{"content":" Готово "}}]}""")
        )
        val answer = AiClient(client).chat(baseUrl(), "test-model", "sk-secret", "sys", "usr")
        assertEquals("Готово", answer)
        val request = server.takeRequest()
        assertEquals("Bearer sk-secret", request.getHeader("Authorization"))
        assertTrue(request.body.readUtf8().contains("\"model\":\"test-model\""))
        assertEquals("/v1/chat/completions", request.path)
    }

    @Test
    fun listModelsParsesFreeAndPaidModelsWithoutAuth() {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"data":[{"id":"acme/paid","pricing":{"prompt":"0.001","completion":"0.002"}},{"id":"acme/free:free","pricing":{"prompt":"0","completion":"0"}}]}""")
        )
        val models = AiClient(client).listModels(baseUrl(), "", "openrouter")
        assertEquals(2, models.size)
        assertEquals("acme/free:free", models.first().id)
        assertEquals(AiTier.FREE, models.first().tier)
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun retries429AndHonorsRetryAfterZero() {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "0").setBody("""{"error":{"message":"rate limited"}}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"ок"}}]}"""))
        val answer = AiClient(client).chat(baseUrl(), "m", "key", "s", "u")
        assertEquals("ок", answer)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun httpErrorIncludesServerDetail() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"bad api key"}}"""))
        val error = runCatching { AiClient(client).chat(baseUrl(), "m", "key", "s", "u") }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error!!.message!!.contains("401"))
        assertTrue(error.message!!.contains("bad api key"))
    }

    @Test
    fun cancelledClientDoesNotSendRequest() {
        val ai = AiClient(client)
        ai.cancel()
        val error = runCatching { ai.chat(baseUrl(), "m", "key", "s", "u") }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error!!.message!!.contains("отменён"))
        assertEquals(0, server.requestCount)
    }
}
