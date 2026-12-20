package com.startline.app.ai

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** Тариф модели: бесплатно, платно или пробный/платный уровень. */
enum class AiTier(val label: String) {
    FREE("Бесплатно"),
    TRIAL("Пробный / платно"),
    PAID("Платно"),
    UNKNOWN("Тариф не указан"),
}

/** Модель ИИ: идентификатор для API, человекочитаемое имя и тариф. */
data class AiModelPreset(
    val id: String,
    val label: String = id,
    val tier: AiTier = AiTier.UNKNOWN,
    val note: String = "",
)

/**
 * Провайдер OpenAI-совместимого Chat Completions API.
 * Все адреса — только HTTPS: ключи и данные тренировок не должны идти открытым текстом.
 */
data class AiProvider(
    val id: String,
    val label: String,
    val baseUrl: String,
    val keyUrl: String,
    val keyLabel: String,
    val keyHint: String,
    val description: String,
    val freeNote: String,
    val models: List<AiModelPreset>,
    val supportsModelList: Boolean = true,
    val keyRequired: Boolean = true,
    val customBaseUrl: Boolean = false,
)

/**
 * Каталог ИИ-провайдеров и моделей, актуальный на декабрь 2026.
 * Модели и лимиты у провайдеров меняются, поэтому список можно обновить
 * прямо из приложения (кнопка «Загрузить модели» → GET {baseUrl}/models),
 * а кастомный провайдер позволяет ввести любой OpenAI-совместимый HTTPS-endpoint.
 */
object AiCatalog {

    val providers: List<AiProvider> = listOf(
        AiProvider(
            id = "gemini",
            label = "Google Gemini (AI Studio)",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            keyUrl = "https://aistudio.google.com/apikey",
            keyLabel = "API-ключ Google AI Studio",
            keyHint = "AIza…",
            description = "OpenAI-совместимый endpoint Gemini. На бесплатном уровне доступны " +
                "Gemini 4 Hydrogen, Gemini 3.8 Flash и Flash-Lite; платные Gemini 4 Neon и Carbon — с оплатой по токенам.",
            freeNote = "Бесплатный уровень Google может использовать отправленные данные для улучшения продуктов " +
                "и имеет ограничения по числу запросов. Не отправляйте лишние персональные данные.",
            models = listOf(
                AiModelPreset("gemini-4-hydrogen", "Gemini 4 Hydrogen", AiTier.FREE, "Бесплатный уровень; платно $1.50 / $7.50 за 1M токенов"),
                AiModelPreset("gemini-3.8-flash", "Gemini 3.8 Flash", AiTier.FREE, "Бесплатный уровень; платно $0.75 / $3.75 до 31.12.2026"),
                AiModelPreset("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", AiTier.FREE, "Быстрая и экономичная; платно $0.30 / $2.50"),
                AiModelPreset("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite", AiTier.FREE, "Быстрая и экономичная; платно $0.25 / $1.50"),
                AiModelPreset("gemini-4-neon", "Gemini 4 Neon", AiTier.PAID, "$3.00 / $15.00 за 1M токенов"),
                AiModelPreset("gemini-4-carbon", "Gemini 4 Carbon", AiTier.PAID, "$4.00 / $20.00 за 1M токенов"),
            ),
        ),
        AiProvider(
            id = "openrouter",
            label = "OpenRouter (бесплатные и платные)",
            baseUrl = "https://openrouter.ai/api/v1",
            keyUrl = "https://openrouter.ai/settings/keys",
            keyLabel = "API-ключ OpenRouter",
            keyHint = "sk-or-v1-…",
            description = "Один ключ к сотням моделей разных лабораторий. Модели с суффиксом :free бесплатны " +
                "в пределах лимитов (20 запросов/мин, 50 запросов/день; 1000/день после покупки 10 кредитов). " +
                "Нажмите «Загрузить модели», чтобы получить актуальный список для своего ключа.",
            freeNote = "Бесплатные модели OpenRouter часто появляются и исчезают. Если :free-модель перестала " +
                "отвечать, загрузите список моделей заново или выберите openrouter/free.",
            models = listOf(
                AiModelPreset("openrouter/free", "OpenRouter Free (автовыбор)", AiTier.FREE, "Роутер сам выбирает доступную бесплатную модель"),
                AiModelPreset("nvidia/nemotron-3-ultra-550b-a55b:free", "Nemotron 3 Ultra 550B (:free)", AiTier.FREE),
                AiModelPreset("z-ai/glm-5.3:free", "GLM 5.3 (:free)", AiTier.FREE),
                AiModelPreset("google/gemma-4-31b-it:free", "Gemma 4 31B (:free)", AiTier.FREE),
                AiModelPreset("nvidia/nemotron-3.5-lightning:free", "Nemotron 3.5 Lightning (:free)", AiTier.FREE),
                AiModelPreset("recursive/flint-v1.1:free", "Flint 1.1 (:free)", AiTier.FREE),
            ),
        ),
        AiProvider(
            id = "groq",
            label = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            keyUrl = "https://console.groq.com/keys",
            keyLabel = "API-ключ Groq",
            keyHint = "gsk_…",
            description = "Очень быстрый инференс открытых моделей. На бесплатном уровне доступны " +
                "gpt-oss-120b, gpt-oss-20b и qwen3.8-27b (около 30 запросов/мин, 1000/день, 200K токенов/день на модель).",
            freeNote = "Лимиты и состав бесплатных моделей Groq могут меняться; платный тариф Developer снимает ограничения.",
            models = listOf(
                AiModelPreset("openai/gpt-oss-120b", "GPT-OSS 120B", AiTier.FREE, "Флагманская открытая модель; бесплатный уровень"),
                AiModelPreset("openai/gpt-oss-20b", "GPT-OSS 20B", AiTier.FREE, "Быстрая; бесплатный уровень"),
                AiModelPreset("qwen/qwen3.8-27b", "Qwen 3.8 27B", AiTier.FREE, "С reasoning; бесплатный уровень"),
            ),
        ),
        AiProvider(
            id = "deepseek",
            label = "DeepSeek (платно, дёшево)",
            baseUrl = "https://api.deepseek.com",
            keyUrl = "https://platform.deepseek.com/api_keys",
            keyLabel = "API-ключ DeepSeek",
            keyHint = "sk-…",
            description = "Платный API по токенам. deepseek-flash (V4.1 Flash): $0.15–0.30 за 1M входных и " +
                "$0.60–1.20 за 1M выходных токенов (вне пиковых часов вдвое дешевле).",
            freeNote = "Бесплатного API-тарифа нет; для разовой проверки хватит минимального пополнения.",
            models = listOf(
                AiModelPreset("deepseek-flash", "DeepSeek V4.1 Flash", AiTier.PAID, "$0.15–0.30 / $0.60–1.20 за 1M токенов"),
                AiModelPreset("deepseek-v4-pro", "DeepSeek V4 Pro", AiTier.PAID, "$0.66–1.32 / $1.98–3.96 за 1M токенов"),
            ),
        ),
        AiProvider(
            id = "cerebras",
            label = "Cerebras",
            baseUrl = "https://api.cerebras.ai/v1",
            keyUrl = "https://cloud.cerebras.ai",
            keyLabel = "API-ключ Cerebras",
            keyHint = "csk-…",
            description = "Очень быстрый инференс (qwen-3.8-27b, gpt-oss-120b, inkling-2-small). " +
                "Доступны пробный бесплатный уровень и оплата по мере использования.",
            freeNote = "Пробный уровень Cerebras ограничен по времени и требует подтверждённого способа оплаты; условия смотрите в консоли.",
            models = listOf(
                AiModelPreset("qwen-3.8-27b", "Qwen 3.8 27B", AiTier.TRIAL, "Пробный уровень / Pay-as-you-go"),
                AiModelPreset("gpt-oss-120b", "GPT-OSS 120B", AiTier.TRIAL, "Пробный уровень / Pay-as-you-go"),
                AiModelPreset("inkling-2-small", "Inkling 2 Small (preview)", AiTier.TRIAL, "Preview-модель"),
            ),
        ),
        AiProvider(
            id = "openai",
            label = "OpenAI (платно)",
            baseUrl = "https://api.openai.com/v1",
            keyUrl = "https://platform.openai.com/api-keys",
            keyLabel = "API-ключ OpenAI",
            keyHint = "sk-…",
            description = "Платные модели OpenAI. Нажмите «Загрузить модели», чтобы получить актуальный список, " +
                "доступный вашему ключу, и выберите модель вручную.",
            freeNote = "Бесплатного API-тарифа нет: оплата по токенам с баланса.",
            models = emptyList(),
        ),
        AiProvider(
            id = "custom",
            label = "Свой OpenAI-совместимый API",
            baseUrl = "",
            keyUrl = "",
            keyLabel = "API-ключ (если требуется)",
            keyHint = "необязательно",
            description = "Любой OpenAI-совместимый endpoint по HTTPS: корпоративный шлюз, прокси, другой совместимый сервис " +
                "или собственный сервер. Ключ можно не указывать, если сервер его не требует.",
            freeNote = "Ответственность за сервер и обработку данных на нём — на владельце сервиса.",
            models = emptyList(),
            keyRequired = false,
            customBaseUrl = true,
        ),
    )

    fun byId(id: String): AiProvider? = providers.firstOrNull { it.id == id }

    fun normalizeBaseUrl(url: String): String = url.trim().trimEnd('/')

    /** Находит провайдера по сохранённому базовому URL; неизвестный адрес считается кастомным. */
    fun providerFor(baseUrl: String, model: String = ""): AiProvider {
        val normalized = normalizeBaseUrl(baseUrl)
        if (normalized.isBlank()) return byId("custom")!!
        return providers.firstOrNull { it.baseUrl.isNotBlank() && normalizeBaseUrl(it.baseUrl) == normalized }
            ?: byId("custom")!!
    }

    /** Подбирает пресет модели у провайдера, если идентификатор совпадает. */
    fun presetFor(provider: AiProvider, model: String): AiModelPreset? =
        provider.models.firstOrNull { it.id == model.trim() }

    /** Проверяет базовый URL: разрешён только HTTPS с корректным доменом. */
    fun validateBaseUrl(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return "Укажите базовый URL API"
        if (trimmed.length > 300) return "Слишком длинный URL"
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return "Некорректный URL"
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return "Нужен HTTPS-адрес: передавать API-ключ по открытому HTTP небезопасно"
        }
        if (uri.host.isNullOrBlank()) return "В URL не указан домен"
        if (uri.userInfo != null) return "URL не должен содержать логин или пароль"
        return null
    }

    /** Проверяет, что для выбранного провайдера заполнены URL, модель и (если нужен) ключ. */
    fun validateConfig(baseUrl: String, model: String, apiKey: String): String? {
        validateBaseUrl(baseUrl)?.let { return it }
        if (model.trim().isEmpty()) return "Укажите модель ИИ"
        val provider = providerFor(baseUrl, model)
        if (provider.keyRequired && apiKey.trim().isEmpty()) {
            return "Укажите API-ключ для «${provider.label}»"
        }
        return null
    }

    private val nonChatModel = Regex(
        "(embed|whisper|tts|speech|transcribe|moderation|guard|rerank|dall-e|image|audio|realtime|live|veo|sora|lyria|nano-banana|music|video|omni)",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Разбирает ответ GET {baseUrl}/models (OpenAI-совместимый: {"data":[{"id":…}]})
     * или простой массив идентификаторов. Бесплатные модели ставятся первыми.
     */
    fun parseModelList(providerId: String, json: String): List<AiModelPreset> {
        val provider = byId(providerId)
        val presetsById = provider?.models?.associateBy { it.id }.orEmpty()
        val root = runCatching { JSONObject(json) }.getOrNull()
        val array = root?.optJSONArray("data")
            ?: root?.optJSONArray("models")
            ?: runCatching { JSONArray(json) }.getOrNull()
            ?: return emptyList()
        val result = LinkedHashMap<String, AiModelPreset>()
        for (i in 0 until array.length()) {
            val item = array.opt(i)
            val o = item as? JSONObject
            val id = (o?.optString("id") ?: item as? String ?: "").trim()
            if (id.isBlank() || result.containsKey(id)) continue
            if (nonChatModel.containsMatchIn(id)) continue
            val preset = presetsById[id]
            val pricing = o?.optJSONObject("pricing")
            val freeByPricing = pricing != null && isZero(pricing.opt("prompt")) && isZero(pricing.opt("completion"))
            val freeById = id == "openrouter/free" || id.endsWith(":free", ignoreCase = true)
            val tier = when {
                freeByPricing || freeById -> AiTier.FREE
                preset != null -> preset.tier
                else -> AiTier.UNKNOWN
            }
            val apiName = o?.optString("name").orEmpty().trim()
            val label = if (apiName.isNotBlank() && apiName != id) apiName else id
            result[id] = AiModelPreset(id = id, label = label, tier = tier, note = preset?.note.orEmpty())
        }
        return result.values.sortedWith(compareBy<AiModelPreset>({ tierOrder(it.tier) }, { it.id.lowercase() }))
    }

    private fun tierOrder(tier: AiTier): Int = when (tier) {
        AiTier.FREE -> 0
        AiTier.TRIAL -> 1
        AiTier.PAID -> 2
        AiTier.UNKNOWN -> 3
    }

    private fun isZero(value: Any?): Boolean {
        if (value == null || value == JSONObject.NULL) return false
        return value.toString().toDoubleOrNull()?.let { it == 0.0 } ?: false
    }
}
