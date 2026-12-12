package com.gencode.app.core.api

import kotlinx.serialization.Serializable

/** Oturumda harcanan token'lar (OpenCode `TokenUsage.Info`). */
@Serializable
data class TokenUsage(
    val input: Long = 0,
    val output: Long = 0,
    val reasoning: Long = 0,
    val cacheRead: Long = 0,
    val cacheWrite: Long = 0,
) {
    val total: Long get() = input + output + reasoning + cacheRead + cacheWrite
}

/** `GET /api/sessions/{id}/usage`: bağlam penceresi doluluğu ve maliyet. */
@Serializable
data class SessionUsage(
    val sessionId: String,
    /** Modele bir sonraki istekte gidecek bağlamın token sayısı (ölçülen ya da tahmini). Bilinmiyorsa null. */
    val contextTokens: Long? = null,
    /** Modelin bağlam penceresi (token). Bilinmiyorsa null. */
    val contextLimit: Long? = null,
    /** Oturumun toplam maliyeti (USD). */
    val cost: Double? = null,
    /** Oturumun toplam token harcaması. */
    val tokens: TokenUsage? = null,
    /** Oturumun şu anki modeli. */
    val model: ModelRef? = null,
)

/** Bir modelin dönem içindeki harcaması (oturumlar son kullandıkları modele göre sayılır). */
@Serializable
data class ModelUsage(
    val providerId: String,
    val modelId: String,
    val cost: Double = 0.0,
    val tokens: Long = 0,
    val sessions: Int = 0,
)

/**
 * `GET /api/usage/summary?sinceMillis=`: dönem içinde güncellenen oturumların toplam maliyeti ve
 * model başına dağılımı. Yaklaşıktır: bir oturum dönemden önce başladıysa tüm harcaması sayılır ve
 * model değiştirdiyse harcama son modeline yazılır.
 */
@Serializable
data class UsageSummary(
    val sinceMillis: Long = 0,
    val totalCost: Double = 0.0,
    val totalTokens: Long = 0,
    val sessionCount: Int = 0,
    /** Maliyete göre azalan sırada. Modeli bilinmeyen oturumlar `unknown/unknown` altında toplanır. */
    val byModel: List<ModelUsage> = emptyList(),
    /** Liste sınıra takıldıysa true (eski oturumlar sayılmamış olabilir). */
    val truncated: Boolean = false,
)
