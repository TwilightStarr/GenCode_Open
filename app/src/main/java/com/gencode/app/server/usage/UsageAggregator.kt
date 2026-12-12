package com.gencode.app.server.usage

import com.gencode.app.core.api.ModelUsage
import com.gencode.app.core.api.SessionInfo
import com.gencode.app.core.api.UsageSummary

/** Oturum listesinden dönem harcamasını çıkarır (saf mantık; testlerde doğrudan çağrılır). */
internal object UsageAggregator {
    const val UNKNOWN = "unknown"

    fun summarize(sessions: List<SessionInfo>, sinceMillis: Long, truncated: Boolean = false): UsageSummary {
        val inPeriod = sessions
            .distinctBy { it.id }
            .filter { maxOf(it.updatedAt, it.createdAt) >= sinceMillis }
            .filter { (it.cost ?: 0.0) > 0.0 || (it.tokens?.total ?: 0L) > 0L }
        val byModel = inPeriod
            .groupBy { (it.model?.providerId ?: UNKNOWN) to (it.model?.modelId ?: UNKNOWN) }
            .map { (key, list) ->
                ModelUsage(
                    providerId = key.first,
                    modelId = key.second,
                    cost = list.sumOf { it.cost ?: 0.0 },
                    tokens = list.sumOf { it.tokens?.total ?: 0L },
                    sessions = list.size,
                )
            }
            .sortedWith(compareByDescending<ModelUsage> { it.cost }.thenByDescending { it.tokens })
        return UsageSummary(
            sinceMillis = sinceMillis,
            totalCost = byModel.sumOf { it.cost },
            totalTokens = byModel.sumOf { it.tokens },
            sessionCount = inPeriod.size,
            byModel = byModel,
            truncated = truncated,
        )
    }
}
