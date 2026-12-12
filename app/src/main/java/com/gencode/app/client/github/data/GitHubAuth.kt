package com.gencode.app.client.github.data

import com.gencode.app.client.files.data.awaitUseResponse
import com.gencode.app.core.api.GenCodeJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * GitHub girişi ve erişimin kaldırılması:
 * - Cihaz kodu ile giriş (OAuth device flow): uygulama kısa bir kod alır, kullanıcı github.com/login/device
 *   sayfasında (uygulama içi tarayıcıda, istediği hesapla) kodu girer, uygulama token'ı kendisi alır.
 *   Bir OAuth uygulamasının Client ID'si gerekir; client secret gerekmez.
 * - Token'ı GitHub'da iptal etme: `POST /credentials/revoke` (kimlik doğrulamasız çağrılır).
 */
class GitHubAuth(
    private val client: OkHttpClient = GitHubApi.defaultClient(),
    webBaseUrl: String = "https://github.com",
    apiBaseUrl: String = "https://api.github.com",
    private val json: Json = GenCodeJson.instance,
) {
    private val web = webBaseUrl.trimEnd('/')
    private val apiBase = apiBaseUrl.trimEnd('/')

    /** Giriş kodunu ister. [scope] boşlukla ayrılmış OAuth kapsamlarıdır. */
    suspend fun startDeviceLogin(clientId: String, scope: String = DEFAULT_SCOPE): DeviceCode {
        val form = FormBody.Builder().add("client_id", clientId).add("scope", scope).build()
        val text = post("$web/login/device/code", form)
        val err = runCatching { json.decodeFromString(OAuthError.serializer(), text) }.getOrNull()
        if (err?.error != null) throw GitHubException(400, GitHubLogic.deviceErrorMessage(err.error))
        return try {
            json.decodeFromString(DeviceCode.serializer(), text)
        } catch (_: Exception) {
            throw GitHubException(-1, "GitHub'ın yanıtı okunamadı.")
        }
    }

    /** Kullanıcının kodu girip girmediğini bir kez sorar. */
    suspend fun pollDeviceLogin(clientId: String, deviceCode: String): DevicePoll {
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("device_code", deviceCode)
            .add("grant_type", DEVICE_GRANT)
            .build()
        val text = post("$web/login/oauth/access_token", form)
        val reply = try {
            json.decodeFromString(TokenReply.serializer(), text)
        } catch (_: Exception) {
            throw GitHubException(-1, "GitHub'ın yanıtı okunamadı.")
        }
        return GitHubLogic.devicePoll(reply.accessToken, reply.error, reply.interval)
    }

    /**
     * Token'ı GitHub'da kalıcı olarak iptal eder. GitHub 202 döndürür; token sahibine e-posta gider.
     * Saatte 60 istekle sınırlıdır.
     */
    suspend fun revoke(token: String) {
        val body = json.encodeToString(RevokeRequest.serializer(), RevokeRequest(listOf(token)))
        val request = Request.Builder()
            .url("$apiBase/credentials/revoke")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", GitHubApi.API_VERSION)
            .build()
        try {
            client.newCall(request).awaitUseResponse { response ->
                if (!response.isSuccessful) {
                    throw GitHubException(
                        response.code,
                        if (response.code == 422) {
                            "GitHub iptal isteğini kabul etmedi (çok fazla deneme olabilir). Token'ı GitHub ayarlarından sil."
                        } else {
                            GitHubLogic.errorMessage(response.code, null, response.header("x-ratelimit-remaining"), forRepo = false)
                        },
                    )
                }
            }
        } catch (e: IOException) {
            throw GitHubException(0, "GitHub'a ulaşılamadı. İnternet bağlantını kontrol et.")
        }
    }

    private suspend fun post(url: String, form: FormBody): String {
        val request = Request.Builder().url(url).post(form).header("Accept", "application/json").build()
        return try {
            client.newCall(request).awaitUseResponse { response ->
                val text = response.body.string()
                if (!response.isSuccessful && response.code != 400) {
                    throw GitHubException(response.code, GitHubLogic.errorMessage(response.code, null, null, forRepo = false))
                }
                text
            }
        } catch (e: IOException) {
            throw GitHubException(0, "GitHub'a ulaşılamadı. İnternet bağlantını kontrol et.")
        }
    }

    companion object {
        /** Talimat yorumu, Actions çalışmasını iptal etme, PR kapatma ve dal silme için yeterli. */
        const val DEFAULT_SCOPE = "repo"
        const val DEVICE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"
        const val DEVICE_PAGE = "https://github.com/login/device"

        /** OAuth uygulaması kayıt sayfası (bir kez yapılır; "Enable Device Flow" işaretlenmeli). */
        const val NEW_OAUTH_APP_URL = "https://github.com/settings/applications/new"

        /** Yetki verilmiş OAuth uygulamaları: erişimi buradan da kaldırılabilir. */
        const val AUTHORIZED_APPS_URL = "https://github.com/settings/applications"

        /** Kişisel token listesi. */
        const val TOKENS_URL = "https://github.com/settings/personal-access-tokens"
    }
}

@Serializable
data class DeviceCode(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_uri") val verificationUri: String = GitHubAuth.DEVICE_PAGE,
    @SerialName("expires_in") val expiresIn: Int = 900,
    val interval: Int = 5,
)

/** Cihaz kodu yoklamasının sonucu. */
sealed interface DevicePoll {
    data class Token(val token: String) : DevicePoll
    data object Pending : DevicePoll

    /** Çok sık soruldu: [intervalSeconds] saniyede bir sorulmalı. */
    data class SlowDown(val intervalSeconds: Int) : DevicePoll
    data object Expired : DevicePoll
    data object Denied : DevicePoll
    data class Failed(val message: String) : DevicePoll
}

@Serializable
private data class OAuthError(val error: String? = null)

@Serializable
private data class TokenReply(
    @SerialName("access_token") val accessToken: String? = null,
    val error: String? = null,
    val interval: Int? = null,
)

@Serializable
private data class RevokeRequest(val credentials: List<String>)
