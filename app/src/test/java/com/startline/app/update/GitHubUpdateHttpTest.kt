package com.startline.app.update

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class GitHubUpdateHttpTest {

    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        val certificate = HeldCertificate.Builder()
            .addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .build()
        val serverCerts = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        server = MockWebServer()
        server.useHttps(serverCerts.sslSocketFactory(), false)
        server.start()
        val clientCerts = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        client = OkHttpClient.Builder()
            .followRedirects(false)
            .sslSocketFactory(clientCerts.sslSocketFactory(), clientCerts.trustManager)
            .build()
        tempDir = Files.createTempDirectory("startline-update-test").toFile()
    }

    @After
    fun tearDown() {
        server.shutdown()
        tempDir.deleteRecursively()
    }

    @Test
    fun downloadRejectsPlainHttpUrl() {
        val error = runCatching {
            GitHubUpdate.downloadApk("http://example.com/app.apk", File(tempDir, "a.apk"), 10, "1.0.6", {}, client)
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error!!.message!!.contains("HTTPS"))
    }

    @Test
    fun downloadFollowsHttpsRedirectAndReportsProgress() {
        val apkBytes = ByteArray(4096) { it.toByte() }
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "$base/files/app.apk"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(apkBytes)))
        val target = File(tempDir, "app.apk")
        var lastProgress = -1
        GitHubUpdate.downloadApk(
            url = "$base/releases/download/v1.0.7/StartLine-1.0.7.apk",
            target = target,
            expectedSize = apkBytes.size.toLong(),
            currentVersion = "1.0.6",
            onProgress = { lastProgress = it },
            client = client,
        )
        assertArrayEquals(apkBytes, target.readBytes())
        assertEquals(100, lastProgress)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun downloadRejectsRedirectDowngradeToHttpAndDeletesPartialFile() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "http://example.com/app.apk"))
        val target = File(tempDir, "partial.apk")
        val error = runCatching {
            GitHubUpdate.downloadApk(server.url("/a.apk").toString(), target, 10, "1.0.6", {}, client)
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error!!.message!!.contains("небезопасный"))
        assertFalse(target.exists())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun fetchLatestParsesReleaseFromServer() {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"tag_name":"v1.0.7","draft":false,"prerelease":false,"assets":[{"name":"StartLine-1.0.7.apk","url":"https://api.github.com/assets/1","size":123}]}"""
            )
        )
        val release = GitHubUpdate.fetchLatest("1.0.6", client, server.url("/releases/latest").toString())
        assertEquals("1.0.7", release.version)
        assertEquals("StartLine-1.0.7.apk", release.apkName)
        assertEquals(123L, release.apkSize)
    }

    @Test
    fun fetchLatestRejectsHttpApiUrl() {
        val error = runCatching {
            GitHubUpdate.fetchLatest("1.0.6", client, "http://api.github.com/releases/latest")
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error!!.message!!.contains("HTTPS"))
    }
}
