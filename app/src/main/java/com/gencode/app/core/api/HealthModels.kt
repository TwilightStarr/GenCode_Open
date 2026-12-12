package com.gencode.app.core.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Sağlık ekranı ve kurulum sihirbazının ortak kontrol modeli. */
@Serializable
enum class CheckStatus {
    @SerialName("ok") OK,
    /** Çalışır ama eksik bir şey var (ör. git kimliği yok). */
    @SerialName("warn") WARN,
    @SerialName("fail") FAIL,
    /** Henüz kontrol edilmedi / ölçülemedi. */
    @SerialName("unknown") UNKNOWN,
}

/** Tek dokunuşla düzeltme eylemleri. Sunucudakiler `/api/health/...` uçlarıyla, kumandadakiler ekran geçişiyle yapılır. */
object HealthFix {
    /** Sunucu: OpenCode'u yeniden başlat (`POST /api/power/restart`). */
    const val RESTART_OPENCODE = "restart_opencode"
    /** Sunucu: Ubuntu'ya git kur (`POST /api/health/install-git`). */
    const val INSTALL_GIT = "install_git"
    /** Sunucu: git kullanıcı adı / e-postası (`POST /api/health/git-identity`). */
    const val GIT_IDENTITY = "git_identity"
    /** Kumanda: Modeller sekmesi (API anahtarı / sağlayıcı). */
    const val OPEN_MODELS = "open_models"
    /** Kumanda: Git sekmesi → GitHub görevleri (giriş / token). */
    const val OPEN_GITHUB = "open_github"
    /** Kumanda: Sunucular ekranı (eşleştirme / bağlantı). */
    const val OPEN_SERVERS = "open_servers"
}

@Serializable
data class HealthCheck(
    /** `connection`, `opencode`, `models`, `git`, `git_identity`, `git_auth`, `github`. */
    val id: String,
    val title: String,
    val status: CheckStatus,
    /** Ne bulundu (ör. "git 2.43.0", "3 model kullanılabilir"). */
    val detail: String? = null,
    /** Sorun varsa ne yapılmalı (Türkçe, kısa). */
    val fix: String? = null,
    /** Tek dokunuşla düzeltme ([HealthFix] sabitlerinden biri). */
    val fixAction: String? = null,
)

@Serializable
data class HealthReport(val checks: List<HealthCheck>, val checkedAt: Long = 0)

@Serializable
data class GitIdentityRequest(val name: String, val email: String)

@Serializable
data class HealthActionResponse(val ok: Boolean, val message: String, val output: String? = null)
