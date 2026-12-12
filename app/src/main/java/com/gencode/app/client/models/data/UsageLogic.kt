package com.gencode.app.client.models.data

import com.gencode.app.core.api.ModelEntryState
import com.gencode.app.core.api.ModelStatus
import com.gencode.app.core.api.ModelUsage
import com.gencode.app.core.api.UsageSummary
import java.time.Instant
import java.time.ZoneId

/** Harcama sayacının dönemleri. [QUOTA]: kotaların sıfırlandığı son saatten beri. */
enum class UsagePeriod { QUOTA, WEEK, ALL }

/** Sayaçta bir model satırı: harcama, çubuk oranı ve listedeki kota durumu. */
data class UsageRow(
    val usage: ModelUsage,
    /** 0..1: en çok harcayan modele göre çubuk uzunluğu. */
    val fraction: Float,
    /** Modeller listesinde varsa durumu (dolu / aktif / hazır); listede yoksa null. */
    val status: ModelStatus?,
    val reopensAtMillis: Long?,
)

object UsageLogic {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** Dönemin başlangıcı (epoch ms); [UsagePeriod.ALL] için 0. */
    fun periodStart(period: UsagePeriod, nowMillis: Long, resetHour: Int, zone: ZoneId = ZoneId.systemDefault()): Long = when (period) {
        UsagePeriod.ALL -> 0L
        UsagePeriod.WEEK -> (nowMillis - 7 * DAY_MS).coerceAtLeast(0)
        UsagePeriod.QUOTA -> {
            val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
            var start = now.toLocalDate().atStartOfDay(zone).withHour(resetHour.coerceIn(0, 23))
            if (start.isAfter(now)) start = start.minusDays(1)
            start.toInstant().toEpochMilli()
        }
    }

    /**
     * Özetin satırları: çubuklar maliyete göre (maliyet hiç yoksa token'a göre) ölçeklenir; kota durumu
     * Modeller listesindeki aynı sağlayıcı/model satırından gelir (varyantlardan biri doluysa dolu sayılır).
     */
    fun rows(summary: UsageSummary, entries: List<ModelEntryState>): List<UsageRow> {
        val byCost = summary.byModel.any { it.cost > 0.0 }
        val max = summary.byModel.maxOfOrNull { if (byCost) it.cost else it.tokens.toDouble() } ?: 0.0
        return summary.byModel.map { u ->
            val matches = entries.filter { it.entry.providerId == u.providerId && it.entry.modelId == u.modelId }
            val worst = matches.firstOrNull { it.status == ModelStatus.EXHAUSTED }
                ?: matches.firstOrNull { it.status == ModelStatus.ACTIVE }
                ?: matches.firstOrNull()
            val value = if (byCost) u.cost else u.tokens.toDouble()
            UsageRow(
                usage = u,
                fraction = if (max > 0) (value / max).toFloat().coerceIn(0f, 1f) else 0f,
                status = worst?.status,
                reopensAtMillis = worst?.reopensAtMillis,
            )
        }
    }

    /** "$0.42" gibi; sıfırsa "$0". */
    fun formatCost(cost: Double): String = when {
        cost <= 0.0 -> "$0"
        cost < 0.01 -> "$" + "%.4f".format(java.util.Locale.ROOT, cost)
        else -> "$" + "%.2f".format(java.util.Locale.ROOT, cost)
    }

    fun formatTokens(n: Long): String = when {
        n >= 1_000_000 -> "%.1fM".format(java.util.Locale.ROOT, n / 1_000_000.0)
        n >= 1_000 -> "%.1fk".format(java.util.Locale.ROOT, n / 1_000.0)
        else -> n.toString()
    }
}
