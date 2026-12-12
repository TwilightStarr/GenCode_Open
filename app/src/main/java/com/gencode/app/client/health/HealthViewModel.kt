package com.gencode.app.client.health

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.gencode.app.GenCodeApplication
import com.gencode.app.client.chat.data.ApiException
import com.gencode.app.client.chat.data.ChatApi
import com.gencode.app.client.chat.data.ChatEndpoint
import com.gencode.app.client.connection.ConnectionFailure
import com.gencode.app.client.connection.ConnectionManager
import com.gencode.app.client.connection.ConnectionState
import com.gencode.app.client.github.data.GitHubApi
import com.gencode.app.client.github.data.GitHubTokenStore
import com.gencode.app.client.health.data.HealthApi
import com.gencode.app.client.health.data.HealthLogic
import com.gencode.app.core.api.HealthActionResponse
import com.gencode.app.core.api.HealthCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

data class HealthUi(
    val checks: List<HealthCheck> = emptyList(),
    val loading: Boolean = false,
    /** Sürmekte olan düzeltme ([com.gencode.app.core.api.HealthFix] kimliği). */
    val fixing: String? = null,
    /** Son düzeltmenin teknik çıktısı (hata ayrıntısı). */
    val lastOutput: String? = null,
)

/** Sağlık ekranı ve kurulum sihirbazı: kumanda + sunucu kontrolleri ve tek dokunuşla düzeltmeler. */
class HealthViewModel(
    private val manager: ConnectionManager,
    private val api: HealthApi,
    /** Kayıtlı GitHub erişimi (yoksa null). */
    private val githubToken: suspend () -> String?,
    private val githubAccount: suspend (String) -> Pair<String, Long?>,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val _ui = MutableStateFlow(HealthUi())
    val ui: StateFlow<HealthUi> = _ui

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    init { refresh() }

    private fun endpoint(): ChatEndpoint? =
        (manager.state.value as? ConnectionState.Connected)?.let { ChatEndpoint(it.baseUrl, it.token) }

    fun refresh() {
        if (_ui.value.loading) return
        _ui.update { it.copy(loading = true) }
        viewModelScope.launch {
            val checks = coroutineScope {
                val github = async { githubCheck() }
                val server = async { serverChecks() }
                HealthLogic.merge(listOf(connectionCheck()), server.await(), listOf(github.await()))
            }
            _ui.update { it.copy(checks = checks, loading = false) }
        }
    }

    private fun connectionCheck(): HealthCheck = when (val s = manager.state.value) {
        is ConnectionState.Connected -> HealthLogic.connection(true, s.server.name, null)
        is ConnectionState.Failed -> HealthLogic.connection(false, null, failureText(s.reason))
        is ConnectionState.Connecting -> HealthLogic.connection(false, null, "Bağlanılıyor…")
        ConnectionState.Idle -> HealthLogic.connection(false, null, null)
    }

    private fun failureText(f: ConnectionFailure): String = when (f) {
        ConnectionFailure.NO_NETWORK -> "Telefonun internet bağlantısı yok."
        ConnectionFailure.PHONE_TAILSCALE_OFF -> "Telefonda Tailscale kapalı."
        ConnectionFailure.TABLET_UNREACHABLE -> "Sunucuya ulaşılamıyor: tablet uykuda ya da Tailscale kopmuş olabilir."
        ConnectionFailure.SERVER_DOWN -> "Tabletteki GenCode sunucusu yanıt vermiyor."
        ConnectionFailure.TOKEN_REJECTED -> "Sunucu token'ı reddetti; yeniden eşleştir."
        ConnectionFailure.LAN_BLOCKED -> "Sunucuya yalnızca yerel ağdan ulaşılabiliyor; token şifresiz gideceği için bağlanılmadı. Tailscale'i aç."
    }

    private suspend fun serverChecks(): List<HealthCheck> {
        val ep = endpoint() ?: return HealthLogic.serverUnknown("Sunucuya bağlı olmadığın için kontrol edilemedi.")
        return try {
            api.checks(ep).checks
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.code == 404) HealthLogic.serverUnknown("Sunucudaki GenCode eski; sunucuyu güncelle.")
            else HealthLogic.serverUnknown(e.userMessage)
        }
    }

    private suspend fun githubCheck(): HealthCheck {
        val token = try {
            githubToken()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return HealthLogic.githubMissing()
        return try {
            val (login, expires) = githubAccount(token)
            HealthLogic.githubOk(login, expires, clock())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            HealthLogic.githubInvalid(e.message)
        }
    }

    fun setGitIdentity(name: String, email: String) = serverFix("git_identity") { api.gitIdentity(it, name, email) }

    fun installGit() = serverFix("install_git") { api.installGit(it) }

    private fun serverFix(id: String, call: suspend (ChatEndpoint) -> HealthActionResponse) {
        val ep = endpoint() ?: return
        if (_ui.value.fixing != null) return
        _ui.update { it.copy(fixing = id, lastOutput = null) }
        viewModelScope.launch {
            try {
                val r = call(ep)
                _ui.update { it.copy(lastOutput = if (r.ok) null else r.output) }
                _messages.trySend(r.message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _messages.trySend(e.userMessage)
            } finally {
                _ui.update { it.copy(fixing = null) }
                refresh()
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as GenCodeApplication
                val http = OkHttpClient()
                val tokens = GitHubTokenStore.create(app)
                val github = GitHubApi()
                HealthViewModel(
                    manager = app.connectionManager,
                    api = HealthApi(ChatApi(http), ChatApi(http, callTimeoutSeconds = 660)),
                    githubToken = { tokens.read() },
                    githubAccount = { token -> github.account(token).let { it.user.login to it.expiresAtMillis } },
                )
            }
        }
    }
}
