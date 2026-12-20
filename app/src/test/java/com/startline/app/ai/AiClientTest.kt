package com.startline.app.ai

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Ошибочные сценарии клиента ИИ, которые проверяются без сети:
 * незашифрованный URL и пустые параметры отклоняются до открытия соединения.
 */
class AiClientTest {

    @Test
    fun chatRejectsPlainHttpBeforeConnecting() {
        val error = runCatching {
            AiClient().chat("http://example.com/v1", "m", "key", "system", "user")
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error!!.message!!.contains("HTTPS"))
    }

    @Test
    fun chatRejectsBlankModel() {
        val error = runCatching {
            AiClient().chat("https://example.com/v1", " ", "key", "system", "user")
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error!!.message!!.contains("модель"))
    }

    @Test
    fun listModelsRejectsPlainHttp() {
        val error = runCatching {
            AiClient().listModels("http://example.com/v1", "key", "custom")
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error!!.message!!.contains("HTTPS"))
    }

    @Test
    fun pingRejectsPlainHttp() {
        val error = runCatching {
            AiClient().ping("http://10.0.2.2:11434/v1", "llama", "")
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error!!.message!!.contains("HTTPS"))
    }
}
