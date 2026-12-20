package com.startline.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiCatalogTest {

    @Test
    fun validatesOnlyHttpsBaseUrls() {
        assertNull(AiCatalog.validateBaseUrl("https://openrouter.ai/api/v1"))
        assertNull(AiCatalog.validateBaseUrl("https://generativelanguage.googleapis.com/v1beta/openai/"))
        assertNotNull(AiCatalog.validateBaseUrl("http://openrouter.ai/api/v1"))
        assertNotNull(AiCatalog.validateBaseUrl(""))
        assertNotNull(AiCatalog.validateBaseUrl("https://"))
        assertNotNull(AiCatalog.validateBaseUrl("ftp://example.com/v1"))
        assertNotNull(AiCatalog.validateBaseUrl("https://user:pass@example.com/v1"))
    }

    @Test
    fun findsProviderByNormalizedBaseUrl() {
        assertEquals("gemini", AiCatalog.providerFor("https://generativelanguage.googleapis.com/v1beta/openai/").id)
        assertEquals("openrouter", AiCatalog.providerFor("https://openrouter.ai/api/v1").id)
        assertEquals("groq", AiCatalog.providerFor("https://api.groq.com/openai/v1").id)
        assertEquals("deepseek", AiCatalog.providerFor("https://api.deepseek.com/").id)
        assertEquals("custom", AiCatalog.providerFor("https://my-gateway.example.com/v1").id)
        assertEquals("custom", AiCatalog.providerFor("").id)
    }

    @Test
    fun everyProviderHasValidHttpsBaseUrl() {
        AiCatalog.providers.forEach { provider ->
            if (!provider.customBaseUrl) {
                assertNull("Провайдер ${provider.id}", AiCatalog.validateBaseUrl(provider.baseUrl))
            }
            assertTrue("Провайдер ${provider.id} без описания", provider.description.isNotBlank())
            assertTrue("Провайдер ${provider.id} без подсказки", provider.freeNote.isNotBlank())
        }
    }

    @Test
    fun catalogContainsFreeAndPaidModels() {
        val all = AiCatalog.providers.flatMap { it.models }
        assertTrue(all.any { it.tier == AiTier.FREE })
        assertTrue(all.any { it.tier == AiTier.PAID })
        val freeProviders = AiCatalog.providers.filter { p -> p.models.any { it.tier == AiTier.FREE } }
        assertTrue(freeProviders.any { it.id == "gemini" })
        assertTrue(freeProviders.any { it.id == "openrouter" })
        assertTrue(freeProviders.any { it.id == "groq" })
    }

    @Test
    fun validateConfigRequiresKeyForPaidProviders() {
        val gemini = AiCatalog.byId("gemini")!!
        assertNotNull(AiCatalog.validateConfig(gemini.baseUrl, gemini.models.first().id, ""))
        assertNull(AiCatalog.validateConfig(gemini.baseUrl, gemini.models.first().id, "AIza-test"))
        assertNotNull(AiCatalog.validateConfig(gemini.baseUrl, "", "AIza-test"))
        // Кастомному серверу ключ не обязателен.
        assertNull(AiCatalog.validateConfig("https://gateway.example.com/v1", "my-model", ""))
    }

    @Test
    fun parsesOpenRouterModelsWithPricingAndFreeFirst() {
        val json = """
            {
              "data": [
                {"id": "openai/gpt-6.1", "name": "OpenAI: GPT-6.1", "pricing": {"prompt": "0.000002", "completion": "0.00001"}},
                {"id": "google/gemma-4-31b-it:free", "name": "Google: Gemma 4 31B (free)", "pricing": {"prompt": "0", "completion": "0"}},
                {"id": "openai/text-embedding-4", "pricing": {"prompt": "0", "completion": "0"}},
                {"id": "acme/free-model", "pricing": {"prompt": "0", "completion": "0"}},
                {"id": "openai/gpt-6.1", "pricing": {"prompt": "0.000002", "completion": "0.00001"}}
              ]
            }
        """.trimIndent()
        val models = AiCatalog.parseModelList("openrouter", json)
        val ids = models.map { it.id }
        assertTrue(ids.contains("google/gemma-4-31b-it:free"))
        assertTrue(ids.contains("acme/free-model"))
        assertTrue(ids.contains("openai/gpt-6.1"))
        assertFalse(ids.any { it.contains("embedding") })
        assertEquals(3, models.size) // дубликат openai/gpt-6.1 схлопнут
        assertEquals(listOf("acme/free-model", "google/gemma-4-31b-it:free"), models.take(2).map { it.id })
        assertTrue(models.take(2).all { it.tier == AiTier.FREE })
        assertEquals(AiTier.UNKNOWN, models.first { it.id == "openai/gpt-6.1" }.tier)
    }

    @Test
    fun parsesPlainIdArrayAndUsesPresetTier() {
        val models = AiCatalog.parseModelList("gemini", """["gemini-4-hydrogen","gemini-4-carbon","gemini-tts-1"]""")
        assertEquals(listOf("gemini-4-hydrogen", "gemini-4-carbon"), models.map { it.id })
        assertEquals(AiTier.FREE, models[0].tier)
        assertEquals(AiTier.PAID, models[1].tier)
    }

    @Test
    fun invalidModelListJsonReturnsEmpty() {
        assertTrue(AiCatalog.parseModelList("groq", "not json").isEmpty())
        assertTrue(AiCatalog.parseModelList("groq", """{"error":"bad key"}""").isEmpty())
    }
}
