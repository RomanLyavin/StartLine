package com.startline.app.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.startline.app.BuildConfig
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.time.Instant

/**
 * Поддерживаемые производители часов. Для каждого сервиса задаётся
 * конфигурация OAuth 2.0 Authorization Code flow.
 *
 * Учётные данные OAuth-приложения (client_id/client_secret) НЕ хранятся в исходниках:
 * они читаются из локального файла watch.properties (не коммитится) через BuildConfig
 * и должны быть выданы производителем после регистрации приложения.
 * Пока ключей нет, провайдер считается не настроенным и кнопка подключения недоступна.
 * Подробный план реальных интеграций — в spec.md (раздел про часы и сервисы).
 */
enum class WatchProvider(
    val key: String,
    val label: String,
    val authorizeUrl: String,
    val tokenUrl: String,
    val scope: String,
    /** Список активностей сервиса; {user} — идентификатор пользователя в сервисе. */
    val activitiesUrl: String,
    /** Эндпоинт профиля пользователя (для получения {user} в activitiesUrl). */
    val userUrl: String,
) {
    AMAZFIT(
        "amazfit",
        "Amazfit / Zepp",
        "https://api.amazfit.com/oauth/authorize",
        "https://api.amazfit.com/oauth/token",
        "user:read activity:read",
        "https://api.amazfit.com/v1/{user}/activities",
        "https://api.amazfit.com/v1/users/me",
    ),
    GARMIN(
        "garmin",
        "Garmin Connect",
        "https://connect.garmin.com/oauthConfirm",
        "https://connectapi.garmin.com/oauth-service/oauth/token",
        "",
        "https://connectapi.garmin.com/activity-service/activity/{user}",
        "https://connectapi.garmin.com/userprofile-service/socialprofile",
    ),
    HUAWEI(
        "huawei",
        "Huawei Health",
        "https://oauth.login.vmall.com/oauth2/authorize",
        "https://oauth.login.vmall.com/oauth2/token",
        "https://schemas.health.cloud.huawei.com/healthkit",
        "https://health-api.cloud.huawei.com/healthkit/v2/activityRecord/{user}",
        "https://health-api.cloud.huawei.com/healthkit/v1/userProfile",
    ),
    POLAR(
        "polar",
        "Polar Flow",
        "https://flow.polar.com/oauth2/authorization",
        "https://polarremote.com/v2/oauth2/token",
        "accesslink.read_all",
        "https://v2.polar.com/api/v3/users/{user}/activities",
        "https://v2.polar.com/oauth2/user",
    );

    val clientId: String
        get() = when (this) {
            AMAZFIT -> BuildConfig.WATCH_AMAZFIT_CLIENT_ID
            GARMIN -> BuildConfig.WATCH_GARMIN_CLIENT_ID
            HUAWEI -> BuildConfig.WATCH_HUAWEI_CLIENT_ID
            POLAR -> BuildConfig.WATCH_POLAR_CLIENT_ID
        }

    val clientSecret: String
        get() = when (this) {
            AMAZFIT -> BuildConfig.WATCH_AMAZFIT_CLIENT_SECRET
            GARMIN -> BuildConfig.WATCH_GARMIN_CLIENT_SECRET
            HUAWEI -> BuildConfig.WATCH_HUAWEI_CLIENT_SECRET
            POLAR -> BuildConfig.WATCH_POLAR_CLIENT_SECRET
        }

    val isConfigured: Boolean
        get() = clientId.isNotBlank() && clientSecret.isNotBlank()

    companion object {
        const val REDIRECT_URI = "startline://oauth/watch"
        fun fromKey(key: String?): WatchProvider? = entries.firstOrNull { it.key == key }
    }
}

data class WatchConnection(
    val provider: WatchProvider,
    val connected: Boolean,
    val connectedAt: Long = 0L,
    val accessToken: String = "",
    val refreshToken: String = "",
) {
    val connectedDate: String
        get() = if (connectedAt > 0) Instant.ofEpochMilli(connectedAt).toString().take(10) else "—"
}

/**
 * Хранит OAuth-токены в SharedPreferences. Токены шифруются через
 * Already существующий SecretStore (Android Keystore / AES-GCM).
 */
class WatchOAuthManager(private val context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("startline_watch_oauth", Context.MODE_PRIVATE)
    private val secrets = SecretStore()

    /**
     * Начинает авторизацию: генерирует случайный state (защита от CSRF/подмены
     * callback-ссылки сторонним приложением), запоминает его и возвращает URL.
     * Возвращает null, если OAuth-приложение провайдера не настроено.
     */
    fun startAuthorization(provider: WatchProvider): String? {
        if (!provider.isConfigured) return null
        val state = provider.key + "_" + randomState()
        val verifier = Pkce.newVerifier()
        prefs.edit()
            .putString(pendingStateKey(provider), state)
            .putString(pendingVerifierKey(provider), verifier)
            .apply()
        return authorizationUrl(provider, state, Pkce.challengeS256(verifier))
    }

    fun authorizationUrl(provider: WatchProvider, state: String, codeChallenge: String? = null): String {
        val params = mutableListOf(
            "client_id" to provider.clientId,
            "response_type" to "code",
            "redirect_uri" to WatchProvider.REDIRECT_URI,
            "state" to state,
        )
        if (codeChallenge != null) {
            params += "code_challenge" to codeChallenge
            params += "code_challenge_method" to "S256"
        }
        if (provider.scope.isNotBlank()) params += "scope" to provider.scope
        return provider.authorizeUrl + "?" + params.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
    }

    /**
     * Обменивает код авторизации на access/refresh токен.
     * Возвращает true, если токен получен и сохранён.
     */
    fun exchangeCode(provider: WatchProvider, code: String, codeVerifier: String? = null): Boolean {
        if (!provider.isConfigured) return false
        val body = buildString {
            append("grant_type=authorization_code")
            append("&code=").append(URLEncoder.encode(code, "UTF-8"))
            append("&client_id=").append(URLEncoder.encode(provider.clientId, "UTF-8"))
            append("&client_secret=").append(URLEncoder.encode(provider.clientSecret, "UTF-8"))
            append("&redirect_uri=").append(URLEncoder.encode(WatchProvider.REDIRECT_URI, "UTF-8"))
            if (!codeVerifier.isNullOrBlank()) {
                append("&code_verifier=").append(URLEncoder.encode(codeVerifier, "UTF-8"))
            }
        }
        val response = post(provider.tokenUrl, body)
        val json = runCatching { JSONObject(response) }.getOrNull() ?: return false
        val token = json.optString("access_token")
        if (token.isBlank()) return false
        save(
            WatchConnection(
                provider = provider,
                connected = true,
                connectedAt = System.currentTimeMillis(),
                accessToken = token,
                refreshToken = json.optString("refresh_token"),
            )
        )
        return true
    }

    /** Разбирает deep-link вида startline://oauth/watch?code=...&state=... */
    fun handleCallback(uri: Uri): WatchProvider? {
        if (uri.scheme != "startline" || uri.host != "oauth" || uri.path != "/watch") return null
        if (!uri.getQueryParameter("error").isNullOrBlank()) return null
        val code = uri.getQueryParameter("code") ?: return null
        val state = uri.getQueryParameter("state") ?: return null
        val provider = WatchProvider.entries.firstOrNull { state.startsWith(it.key + "_") } ?: return null
        val expected = prefs.getString(pendingStateKey(provider), "").orEmpty()
        val verifier = prefs.getString(pendingVerifierKey(provider), "").orEmpty()
        prefs.edit()
            .remove(pendingStateKey(provider))
            .remove(pendingVerifierKey(provider))
            .apply()
        if (expected.isBlank() || !constantTimeEquals(expected, state)) return null
        return if (exchangeCode(provider, code, verifier.ifBlank { null })) provider else null
    }

    private fun pendingStateKey(provider: WatchProvider): String = "pending_state_${provider.key}"

    private fun pendingVerifierKey(provider: WatchProvider): String = "pending_verifier_${provider.key}"

    private fun randomState(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        val x = a.toByteArray(Charsets.UTF_8)
        val y = b.toByteArray(Charsets.UTF_8)
        if (x.size != y.size) return false
        var diff = 0
        for (i in x.indices) diff = diff or (x[i].toInt() xor y[i].toInt())
        return diff == 0
    }

    fun connections(): List<WatchConnection> = WatchProvider.entries.map { connection(it) }

    /** Одна подписка по провайдеру (используется модулем синхронизации). */
    fun connection(provider: WatchProvider): WatchConnection {
        val token = prefs.getString("${provider.key}_token", "").orEmpty()
        val decrypted = if (token.isNotBlank()) secrets.decrypt(token) else ""
        return WatchConnection(
            provider = provider,
            connected = decrypted.isNotBlank(),
            connectedAt = prefs.getLong("${provider.key}_at", 0L),
            accessToken = decrypted,
            refreshToken = prefs.getString("${provider.key}_refresh", "").orEmpty().let {
                if (it.isBlank()) "" else secrets.decrypt(it)
            },
        )
    }

    /** Идентификатор пользователя в сервисе — нужен для URL списка активностей. */
    fun userId(provider: WatchProvider): String = prefs.getString("${provider.key}_user", "").orEmpty()

    fun saveUserId(provider: WatchProvider, value: String) {
        if (value.isNotBlank()) prefs.edit().putString("${provider.key}_user", value).apply()
    }

    fun disconnect(provider: WatchProvider) {
        prefs.edit()
            .remove("${provider.key}_token")
            .remove("${provider.key}_refresh")
            .remove("${provider.key}_at")
            .remove("${provider.key}_user")
            .remove(pendingStateKey(provider))
            .remove(pendingVerifierKey(provider))
            .apply()
    }

    private fun save(c: WatchConnection) {
        prefs.edit()
            .putString("${c.provider.key}_token", secrets.encrypt(c.accessToken))
            .putString("${c.provider.key}_refresh", secrets.encrypt(c.refreshToken))
            .putLong("${c.provider.key}_at", c.connectedAt)
            .apply()
    }

    private fun post(url: String, body: String): String {
        val form = FormBody.Builder().apply {
            body.split("&").forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    add(
                        URLDecoder.decode(pair.substring(0, idx), "UTF-8"),
                        URLDecoder.decode(pair.substring(idx + 1), "UTF-8"),
                    )
                }
            }
        }.build()
        val request = Request.Builder()
            .url(url)
            .post(form)
            .header("Accept", "application/json")
            .header("User-Agent", "StartLine/1.0.6")
            .build()
        try {
            Network.client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException(
                        "Сервис авторизации ответил кодом ${response.code}" +
                            if (text.isNotBlank()) ": ${text.take(160)}" else ""
                    )
                }
                return text
            }
        } catch (e: IOException) {
            val label = WatchProvider.entries.firstOrNull { it.tokenUrl == url }?.label ?: "сервисом"
            throw IOException("Нет связи с $label: ${e.message}", e)
        }
    }
}
