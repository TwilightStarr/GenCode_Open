package com.gencode.app.client.jobs.data

import com.gencode.app.core.api.AgentJob
import com.gencode.app.core.api.JobDecision
import com.gencode.app.core.api.JobState

/** İş listesi ve özet kartı için saf yardımcılar (birim testli). */
object JobLogic {

    /** Kimliğe göre ekler ya da günceller; en yeni (başlama zamanı) önce. */
    fun upsert(list: List<AgentJob>, job: AgentJob): List<AgentJob> =
        (list.filterNot { it.id == job.id } + job).sortedByDescending { it.startedAt }

    /**
     * Sohbette gösterilecek özet kartının işi: oturumun en son işi çalışıyorsa ya da bitip karar bekliyorsa.
     * Onaylanan / geri alınan işin kartı kaybolur.
     */
    fun cardJob(jobs: List<AgentJob>): AgentJob? {
        val last = jobs.maxByOrNull { it.startedAt } ?: return null
        return when {
            last.state == JobState.RUNNING -> last
            last.decision == JobDecision.PENDING -> last
            else -> null
        }
    }

    /** "$0.012" (bilinmiyorsa ya da sıfırsa null). */
    fun formatCost(cost: Double?): String? = cost?.takeIf { it > 0 }?.let {
        "$" + if (it < 0.01) "%.4f".format(java.util.Locale.ROOT, it) else "%.3f".format(java.util.Locale.ROOT, it)
    }

    fun formatTokens(n: Long): String = when {
        n >= 1_000_000 -> "%.1fM".format(java.util.Locale.ROOT, n / 1_000_000.0)
        n >= 1_000 -> "%.1fk".format(java.util.Locale.ROOT, n / 1_000.0)
        else -> n.toString()
    }

    /** İşin süresi (saniye); çalışıyorsa şimdiye kadar. */
    fun durationSeconds(job: AgentJob, now: Long): Long = (((job.finishedAt ?: now) - job.startedAt) / 1000).coerceAtLeast(0)

    /** Aynı projede bu işten sonra başlayan ve geri alınmamış işler: geri alma onları da geri alır (uyarıda gösterilir). */
    fun laterJobs(all: List<AgentJob>, job: AgentJob): List<AgentJob> {
        val root = job.checkpoint?.repoRoot ?: return emptyList()
        return all.filter {
            it.id != job.id && it.startedAt >= job.startedAt && it.checkpoint?.repoRoot == root && it.decision != JobDecision.ROLLED_BACK
        }
    }
}
